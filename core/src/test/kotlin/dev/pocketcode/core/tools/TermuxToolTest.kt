package dev.pocketcode.core.tools

import dev.pocketcode.core.termux.TermuxExecutor
import dev.pocketcode.core.termux.TermuxProtocol
import dev.pocketcode.core.termux.TermuxResult
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class TermuxToolTest {
    private class FakeExecutor(
        var result: TermuxResult = TermuxResult(stdout = "ok", exitCode = 0),
    ) : TermuxExecutor {
        var lastCommand: String? = null
        var lastWorkdir: String? = null
        var lastControlDir: File? = null
        var lastTimeout: Int? = null
        var checkResult: String? = null

        override suspend fun execute(
            command: String,
            workdir: String,
            controlDir: File,
            timeoutSeconds: Int,
        ): TermuxResult {
            lastCommand = command
            lastWorkdir = workdir
            lastControlDir = controlDir
            lastTimeout = timeoutSeconds
            return result
        }

        override suspend fun check(): String? = checkResult
    }

    private fun context(workspace: File) =
        ToolContext(workspace, MutableStateFlow(emptyList()))

    @Test
    fun runs_command_and_formats_output() = runTest {
        val temp = File("/tmp/ws-termux")
        val executor = FakeExecutor(TermuxResult(stdout = "out\n", stderr = "err\n", exitCode = 0))
        val tool = TermuxTool(executor)
        val result = tool.execute(
            JsonObject(mapOf("command" to JsonPrimitive("echo out"))),
            context(temp),
        )
        assertFalse(result.isError)
        assertTrue(result.output.contains("exit_code: 0"))
        assertTrue(result.output.contains("--- stdout ---\nout\n"))
        assertTrue(result.output.contains("--- stderr ---\nerr\n"))
        assertEquals("echo out", executor.lastCommand)
        assertEquals(temp.absolutePath, executor.lastWorkdir)
        assertEquals(TermuxProtocol.DEFAULT_TIMEOUT_SECONDS, executor.lastTimeout)
        assertTrue(executor.lastControlDir!!.path.startsWith(temp.absolutePath))
    }

    @Test
    fun nonzero_exit_is_error() = runTest {
        val tool = TermuxTool(FakeExecutor(TermuxResult(stderr = "boom", exitCode = 7)))
        val result = tool.execute(
            JsonObject(mapOf("command" to JsonPrimitive("exit 7"))),
            context(File("/tmp/ws")),
        )
        assertTrue(result.isError)
        assertTrue(result.output.contains("exit_code: 7"))
    }

    @Test
    fun timeout_is_error() = runTest {
        val executor = FakeExecutor(TermuxResult(stdout = "partial", timedOut = true))
        val tool = TermuxTool(executor)
        val result = tool.execute(
            JsonObject(mapOf("command" to JsonPrimitive("sleep 30"), "timeout_seconds" to JsonPrimitive(5))),
            context(File("/tmp/ws")),
        )
        assertTrue(result.isError)
        assertTrue(result.output.contains("exit_code: timeout after 5s"))
        assertEquals(5, executor.lastTimeout)
    }

    @Test
    fun timeout_is_clamped_to_maximum() = runTest {
        val executor = FakeExecutor()
        val tool = TermuxTool(executor)
        tool.execute(
            JsonObject(mapOf("command" to JsonPrimitive("true"), "timeout_seconds" to JsonPrimitive(99_999))),
            context(File("/tmp/ws")),
        )
        assertEquals(TermuxProtocol.MAX_TIMEOUT_SECONDS, executor.lastTimeout)
    }

    @Test
    fun non_positive_timeout_is_argument_error() = runTest {
        val tool = TermuxTool(FakeExecutor())
        val result = runCatching {
            tool.execute(
                JsonObject(mapOf("command" to JsonPrimitive("true"), "timeout_seconds" to JsonPrimitive(0))),
                context(File("/tmp/ws")),
            )
        }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is ToolArgumentException)
    }

    @Test
    fun executor_error_is_returned() = runTest {
        val tool = TermuxTool(FakeExecutor(TermuxResult(error = "Termux не установлен")))
        val result = tool.execute(
            JsonObject(mapOf("command" to JsonPrimitive("echo ok"))),
            context(File("/tmp/ws")),
        )
        assertTrue(result.isError)
        assertEquals("Termux не установлен", result.output)
    }

    @Test
    fun disabled_tool_does_not_execute() = runTest {
        val executor = FakeExecutor()
        val tool = TermuxTool(executor) { false }
        val result = tool.execute(
            JsonObject(mapOf("command" to JsonPrimitive("echo ok"))),
            context(File("/tmp/ws")),
        )
        assertTrue(result.isError)
        assertEquals(null, executor.lastCommand)
    }

    @Test
    fun absolute_workdir_is_passed_through() = runTest {
        val executor = FakeExecutor()
        val tool = TermuxTool(executor)
        tool.execute(
            JsonObject(
                mapOf(
                    "command" to JsonPrimitive("pwd"),
                    "workdir" to JsonPrimitive("/data/data/com.termux/files/home"),
                ),
            ),
            context(File("/tmp/ws")),
        )
        assertEquals("/data/data/com.termux/files/home", executor.lastWorkdir)
    }

    @Test
    fun relative_workdir_traversal_is_rejected() = runTest {
        val tool = TermuxTool(FakeExecutor())
        val result = runCatching {
            tool.execute(
                JsonObject(
                    mapOf(
                        "command" to JsonPrimitive("pwd"),
                        "workdir" to JsonPrimitive("../other"),
                    ),
                ),
                context(File("/tmp/ws")),
            )
        }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is ToolArgumentException)
    }

    @Test
    fun protocol_keeps_command_as_separate_argument_and_uses_setsid() {
        val controlDir = File("/tmp/control")
        val args = TermuxProtocol.arguments("echo 'a; b' \"c\" | cat", controlDir)
        assertEquals("-c", args[0])
        assertEquals("pocketcode", args[2])
        assertEquals("echo 'a; b' \"c\" | cat", args[3])
        assertEquals(controlDir.absolutePath, args[4])
        assertTrue(args[1].contains("setsid"))
        assertTrue(args[1].contains("code.tmp"))
        assertTrue(args[1].contains("exec bash -c \"${'$'}1\""))
    }
}
