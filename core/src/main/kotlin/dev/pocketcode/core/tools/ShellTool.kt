package dev.pocketcode.core.tools

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

private class StreamCapture {
    private val head = StringBuilder()
    private val tail = StringBuilder()
    private var total = 0L

    @Synchronized
    private fun append(text: String) {
        var offset = 0
        while (offset < text.length) {
            if (head.length < HEAD_LIMIT) {
                val take = minOf(HEAD_LIMIT - head.length, text.length - offset)
                head.append(text, offset, offset + take)
                offset += take
            } else {
                tail.append(text, offset, text.length)
                if (tail.length > TAIL_LIMIT) tail.delete(0, tail.length - TAIL_LIMIT)
                offset = text.length
            }
        }
        total += text.length
    }

    fun readFrom(stream: InputStream) {
        try {
            InputStreamReader(stream, Charsets.UTF_8).use { reader ->
                val buffer = CharArray(4096)
                while (true) {
                    val read = try {
                        reader.read(buffer)
                    } catch (e: IOException) {
                        break
                    }
                    if (read < 0) break
                    append(String(buffer, 0, read))
                }
            }
        } catch (e: IOException) {
            // Stream closed: keep what was already captured.
        }
    }

    @Synchronized
    fun render(): String {
        if (total <= LIMIT) return head.toString() + tail.toString()
        val omitted = total - LIMIT
        return head.toString() + "[... вырезано $omitted символов ...]" + tail.toString()
    }

    private companion object {
        const val HEAD_LIMIT = 8000
        const val TAIL_LIMIT = 22000
        const val LIMIT = HEAD_LIMIT + TAIL_LIMIT
    }
}

internal class ShellTool : Tool {
    override val spec = ToolSpec(
        name = "shell",
        description = "Run a shell command with Android /system/bin/sh (toybox) in the workspace. Requires approval; use for commands that file tools cannot do. Output is limited to 30000 characters per stream.",
        parameters = objectSchema(
            listOf(
                "command" to stringSchema("Shell command to execute."),
                "timeout_seconds" to intSchema("Timeout in seconds (default 60, maximum 600)."),
            ),
            required = listOf("command"),
        ),
    )

    override val readOnly = false

    override val risk = ToolRisk.SHELL

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val command = args.requiredString("command")
        val requestedTimeout = args.optionalInt("timeout_seconds") ?: 60
        if (requestedTimeout <= 0) throw ToolArgumentException("timeout_seconds должен быть больше 0")
        val timeoutSeconds = requestedTimeout.coerceAtMost(600)

        return withContext(Dispatchers.IO) {
            val sh = firstExisting("/system/bin/sh", "/bin/sh")
            val setsid = firstExisting("/system/bin/setsid", "/usr/bin/setsid")
            val pidFile = File.createTempFile("pocketcode-pid-", ".txt")

            val builder = ProcessBuilder(
                setsid,
                sh,
                "-c",
                "echo \$\$ > \"\$PC_PIDFILE\"; eval \"\$PC_CMD\"",
            )
            builder.directory(context.workspace)
            builder.redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
            builder.environment().remove("LD_PRELOAD")
            builder.environment().remove("LD_LIBRARY_PATH")
            builder.environment()["PC_PIDFILE"] = pidFile.absolutePath
            builder.environment()["PC_CMD"] = command

            val process = try {
                builder.start()
            } catch (e: IOException) {
                pidFile.delete()
                throw e
            }

            var timedOut = false
            val outCapture = StreamCapture()
            val errCapture = StreamCapture()

            try {
                val outDeferred = async { outCapture.readFrom(process.inputStream) }
                val errDeferred = async { errCapture.readFrom(process.errorStream) }

                val exitCode = withTimeoutOrNull(timeoutSeconds * 1000L) {
                    runInterruptible { process.waitFor() }
                }
                if (exitCode == null) {
                    timedOut = true
                    killProcessGroup(sh, pidFile, process)
                }

                val outText = withTimeoutOrNull(3000L) { outDeferred.await() }.let { outCapture.render() }
                val errText = withTimeoutOrNull(3000L) { errDeferred.await() }.let { errCapture.render() }

                val firstLine = if (timedOut) {
                    "exit_code: timeout after ${timeoutSeconds}s"
                } else {
                    "exit_code: $exitCode"
                }
                val output = buildString {
                    append(firstLine)
                    append("\n--- stdout ---\n")
                    append(outText)
                    append("\n--- stderr ---\n")
                    append(errText)
                }
                ToolResult(
                    output = output,
                    isError = timedOut || exitCode != 0,
                )
            } finally {
                withContext(NonCancellable) {
                    if (process.isAlive) killProcessGroup(sh, pidFile, process)
                    else process.destroyForcibly()
                    pidFile.delete()
                }
            }
        }
    }

    private fun firstExisting(vararg candidates: String): String =
        candidates.firstOrNull { File(it).exists() } ?: candidates.first()

    private suspend fun killProcessGroup(sh: String, pidFile: File, process: Process) {
        val pid = readPid(pidFile)
        if (pid != null && pid > 0) {
            try {
                val killer = ProcessBuilder(sh, "-c", "kill -9 -$pid")
                    .redirectErrorStream(true)
                    .start()
                killer.inputStream.close()
                killer.waitFor(2, TimeUnit.SECONDS)
                if (killer.isAlive) killer.destroyForcibly()
            } catch (e: IOException) {
                // Fall back to destroying the direct process below.
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        process.destroyForcibly()
    }

    private suspend fun readPid(pidFile: File): Long? {
        repeat(15) {
            val text = try {
                pidFile.readText().trim()
            } catch (e: IOException) {
                ""
            }
            val pid = text.toLongOrNull()
            if (pid != null && pid > 0) return pid
            delay(20)
        }
        return null
    }
}
