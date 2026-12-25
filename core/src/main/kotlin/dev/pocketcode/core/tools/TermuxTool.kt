package dev.pocketcode.core.tools

import dev.pocketcode.core.skills.SkillFiles
import dev.pocketcode.core.termux.TermuxExecutor
import dev.pocketcode.core.termux.TermuxProtocol
import java.io.File
import java.util.UUID
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull

class TermuxTool(
    private val executor: TermuxExecutor,
    private val enabled: suspend () -> Boolean = { true },
) : Tool {
    override val spec = ToolSpec(
        name = "termux_run",
        description = "Run a command in the Termux environment (bash, git, python, node, ffmpeg, gradle, etc.). Requires Termux bridge and approval. Output is limited to 30000 characters per stream.",
        parameters = objectSchema(
            listOf(
                "command" to stringSchema("Shell command to execute in Termux."),
                "workdir" to stringSchema("Working directory: absolute path Termux can access, or relative to workspace (default: workspace)."),
                "timeout_seconds" to intSchema(
                    "Timeout in seconds (default 60, maximum 1800).",
                ),
            ),
            required = listOf("command"),
        ),
    )

    override val readOnly = false

    override val risk = ToolRisk.SHELL

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        if (!enabled()) {
            return ToolResult("Инструмент Termux отключён в настройках (Настройки → Termux).", isError = true)
        }
        val command = args.requiredString("command")
        val requestedTimeout = args.optionalInt("timeout_seconds") ?: TermuxProtocol.DEFAULT_TIMEOUT_SECONDS
        if (requestedTimeout <= 0) throw ToolArgumentException("timeout_seconds должен быть больше 0")
        val timeout = requestedTimeout.coerceAtMost(TermuxProtocol.MAX_TIMEOUT_SECONDS)

        val workdirArg = args.optionalString("workdir")
        val workdirPath = if (workdirArg.isNullOrBlank()) {
            context.workspace.absolutePath
        } else if (workdirArg.startsWith("/")) {
            workdirArg
        } else {
            val safe = SkillFiles.safeRelativePath(workdirArg)
                ?: throw ToolArgumentException("Некорректный workdir: $workdirArg")
            val candidate = File(context.workspace, safe).canonicalFile
            val root = context.workspace.canonicalFile
            if (!candidate.path.startsWith(root.path + File.separator) && candidate.path != root.path) {
                throw ToolArgumentException("workdir вне рабочей папки: $workdirArg")
            }
            candidate.absolutePath
        }

        val controlDir = File(context.workspace, ".pocketcode/termux-run/${UUID.randomUUID()}")
        val result = executor.execute(
            command = command,
            workdir = workdirPath,
            controlDir = controlDir,
            timeoutSeconds = timeout,
        )
        result.error?.let { return ToolResult(it, isError = true) }
        val firstLine = if (result.timedOut) {
            "exit_code: timeout after ${timeout}s"
        } else {
            "exit_code: ${result.exitCode ?: "?"}"
        }
        val output = buildString {
            append(firstLine)
            append("\n--- stdout ---\n")
            append(TermuxProtocol.limitOutput(result.stdout))
            append("\n--- stderr ---\n")
            append(TermuxProtocol.limitOutput(result.stderr))
        }
        return ToolResult(
            output = output,
            isError = result.timedOut || result.exitCode != 0,
        )
    }
}
