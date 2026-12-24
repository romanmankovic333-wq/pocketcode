package dev.pocketcode.core.tools

import dev.pocketcode.core.model.ToolCall
import java.io.File
import kotlin.system.measureTimeMillis
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ShellToolTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val registry = ToolRegistry.default()

    private fun context(): ToolContext =
        ToolContext(temp.root, MutableStateFlow(emptyList()))

    private fun shell(command: String, timeoutSeconds: Int? = null): ToolResult = runBlocking {
        val args = buildJsonObject {
            put("command", command)
            if (timeoutSeconds != null) put("timeout_seconds", timeoutSeconds)
        }
        registry.execute(ToolCall("id", "shell", args.toString()), context())
    }

    @Test
    fun captures_stdout_stderr_exit_code() {
        val result = shell("echo out; echo err 1>&2; exit 7")
        assertTrue(result.isError)
        assertTrue(result.output.contains("exit_code: 7"), result.output)
        assertTrue(result.output.contains("--- stdout ---"))
        assertTrue(result.output.contains("out"))
        assertTrue(result.output.contains("--- stderr ---"))
        assertTrue(result.output.contains("err"))
    }

    @Test
    fun runs_in_workspace() {
        val result = shell("pwd")
        assertFalse(result.isError)
        assertTrue(result.output.contains(temp.root.canonicalPath), result.output)
    }

    @Test
    fun timeout_kills_children() {
        var result: ToolResult? = null
        val elapsed = measureTimeMillis {
            result = shell("sleep 30 & sleep 30", timeoutSeconds = 1)
        }
        assertTrue(elapsed < 5000, "timeout took ${elapsed}ms")
        assertTrue(result!!.isError)
        val firstLine = result!!.output.lines().first()
        assertTrue(firstLine.startsWith("exit_code: timeout after 1s"), firstLine)
    }

    @Test
    fun cancel_kills_process() {
        runBlocking {
            val ctx = context()
            val tool = ShellTool()
            val args = buildJsonObject {
                put("command", "echo \$\$ > pid.txt; sleep 30")
                put("timeout_seconds", 60)
            }
            val job = launch(Dispatchers.Default) { tool.execute(args, ctx) }

            var pid = 0L
            withTimeoutOrNull(5000) {
                val pidFile = File(ctx.workspace, "pid.txt")
                while (pid <= 0) {
                    pid = runCatching { pidFile.readText().trim().toLong() }.getOrDefault(0L)
                    if (pid <= 0) delay(50)
                }
            }
            assertTrue(pid > 0, "pid file was not written")
            job.cancel()
            job.join()

            var dead = false
            withTimeoutOrNull(3000) {
                while (!dead) {
                    val rc = ProcessBuilder("/system/bin/sh", "-c", "kill -0 -$pid").start().waitFor()
                    if (rc != 0) dead = true else delay(50)
                }
            }
            assertTrue(dead, "process group $pid still alive")
        }
    }

    @Test
    fun large_output_is_truncated_without_deadlock() {
        val result = runBlocking {
            val args = buildJsonObject {
                put("command", "yes x | head -n 200000")
                put("timeout_seconds", 30)
            }
            registry.execute(ToolCall("id", "shell", args.toString()), context())
        }
        assertFalse(result.isError)
        assertTrue(result.output.contains("вырезано"), result.output.take(500))
        assertTrue(result.output.length < 40_000, "output length ${result.output.length}")
    }

    @Test
    fun stdin_is_closed() {
        var result: ToolResult? = null
        val elapsed = measureTimeMillis {
            result = shell("cat", timeoutSeconds = 3)
        }
        assertTrue(elapsed < 3000, "cat took ${elapsed}ms")
        assertFalse(result!!.isError)
        assertTrue(result!!.output.contains("exit_code: 0"))
    }

    @Test
    fun quotes_and_unicode() {
        val result = shell("echo \"Привет, 'мир'!\" 'цена \$5' \"a\\\"b\"")
        assertFalse(result.isError)
        assertTrue(result.output.contains("Привет, 'мир'!"), result.output)
        assertTrue(result.output.contains("цена \$5"), result.output)
        assertTrue(result.output.contains("a\"b"), result.output)
    }
}
