package dev.pocketcode.core.tools

import dev.pocketcode.core.termux.TermuxExecutor
import dev.pocketcode.core.termux.TermuxResult
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BuildSelfToolTest {
    private class FakeExecutor(
        var buildResult: TermuxResult = TermuxResult(stdout = "CHECK OK", exitCode = 0),
        var stageContent: ByteArray = byteArrayOf(1, 2, 3),
    ) : TermuxExecutor {
        val commands = mutableListOf<String>()
        override suspend fun execute(command: String, workdir: String, controlDir: File, timeoutSeconds: Int): TermuxResult {
            commands.add(command)
            return when {
                command.contains("POCKETCODE_REPO_OK") -> TermuxResult(stdout = "POCKETCODE_REPO_OK", exitCode = 0)
                command.contains("git status") -> TermuxResult(
                    stdout = " M app/src/main/kotlin/Foo.kt\n---BRANCH---\nv0.4\nabc1234\n",
                    exitCode = 0,
                )
                command.contains("git tag -f") -> TermuxResult(exitCode = 0)
                command.contains("assembleDev") -> buildResult
                command.contains("STAGED") -> {
                    val dir = Regex("mkdir -p '([^']+)'").find(command)!!.groupValues[1]
                    File(dir).mkdirs()
                    File(dir, "candidate-dev.apk").writeBytes(stageContent)
                    TermuxResult(stdout = "STAGED", exitCode = 0)
                }
                else -> TermuxResult(exitCode = 0)
            }
        }
        override suspend fun check(): String? = null
    }

    private fun context(): ToolContext {
        val dir = Files.createTempDirectory("build-self-ws").toFile()
        return ToolContext(workspace = dir, todos = MutableStateFlow(emptyList()))
    }

    private fun updatesDir(): File = Files.createTempDirectory("build-self-updates").toFile()

    private suspend fun runTool(
        tool: BuildSelfTool,
        ctx: ToolContext,
    ): ToolResult = tool.execute(JsonObject(emptyMap()), ctx)

    @Test
    fun successBuildsAndSavesApks() = runTest {
        val fake = FakeExecutor()
        val updates = updatesDir()
        val ctx = context()
        val tool = BuildSelfTool(
            executor = fake,
            repoPath = { "/data/data/com.termux/files/home/projects/pocketcode" },
            sharedUpdatesDir = updates,
            isDevBuild = true,
            now = { 1700000000000L },
        )
        val result = runTool(tool, ctx)
        assertFalse(result.isError, result.output)
        assertTrue(result.output.contains("autobuild-1700000000000"))
        assertTrue(result.output.contains("незакоммиченные"))
        assertEquals(3, File(updates, "candidate-dev.apk").length())
        assertEquals(3, File(updates, "last-good-dev.apk").length())
        assertTrue(fake.commands.any { it.contains("bash scripts/check.sh :core:test :app:testDebugUnitTest :app:assembleDev") })
    }

    @Test
    fun failedBuildDoesNotOfferInstall() = runTest {
        val fake = FakeExecutor(buildResult = TermuxResult(stdout = "tests failed", stderr = "AssertionError", exitCode = 1))
        val updates = updatesDir()
        val result = runTool(
            BuildSelfTool(fake, { "/repo" }, updates, true, now = { 1L }),
            context(),
        )
        assertTrue(result.isError)
        assertTrue(result.output.contains("Установка не предлагается"))
        assertTrue(result.output.contains("AssertionError"))
        assertFalse(File(updates, "candidate-dev.apk").exists())
    }

    @Test
    fun noRepoAndBadPathRejected() = runTest {
        val updates = updatesDir()
        val empty = runTool(BuildSelfTool(FakeExecutor(), { "" }, updates, true), context())
        assertTrue(empty.isError)
        val bad = runTool(BuildSelfTool(FakeExecutor(), { "/repo/../../../etc" }, updates, true), context())
        assertTrue(bad.isError)
        assertTrue(bad.output.contains("Некорректный путь"))
    }

    @Test
    fun stableAppCannotBuildSelf() = runTest {
        val fake = FakeExecutor()
        val result = runTool(BuildSelfTool(fake, { "/repo" }, updatesDir(), false), context())
        assertTrue(result.isError)
        assertTrue(fake.commands.isEmpty())
        assertEquals(ToolRisk.SELF_MODIFY, BuildSelfTool(fake, { "/repo" }, updatesDir(), true).risk)
    }

    @Test
    fun timeoutReturnsError() = runTest {
        val fake = FakeExecutor(buildResult = TermuxResult(timedOut = true))
        val result = runTool(BuildSelfTool(fake, { "/repo" }, updatesDir(), true), context())
        assertTrue(result.isError)
        assertTrue(result.output.contains("Сборка .dev не выполнена"))
    }
}
