package dev.pocketcode.core.termux

import java.io.File

data class TermuxResult(
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int? = null,
    val timedOut: Boolean = false,
    val error: String? = null,
)

interface TermuxExecutor {
    /**
     * Запускает [command] через Termux в рабочей папке [workdir].
     * Управляющие файлы (pid, out, err, code) пишутся в [controlDir], доступную и приложению, и Termux.
     */
    suspend fun execute(
        command: String,
        workdir: String,
        controlDir: File,
        timeoutSeconds: Int,
    ): TermuxResult

    /** Проверка моста: null — всё работает, иначе текст ошибки. */
    suspend fun check(): String?

    /** Запуск долгоживущего процесса в Termux (например, stdio-MCP через Python-мост). */
    suspend fun startDetached(command: String, workdir: String, controlDir: File): String? =
        "Фоновый запуск через Termux недоступен"

    /** Остановка процесса, запущенного [startDetached]. */
    suspend fun stopProcessGroup(controlDir: File) {}
}

object TermuxProtocol {
    const val TERMUX_PACKAGE = "com.termux"
    const val PERMISSION_RUN_COMMAND = "com.termux.permission.RUN_COMMAND"
    const val SERVICE_CLASS = "com.termux.app.RunCommandService"
    const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    const val BASH_PATH = "/data/data/com.termux/files/usr/bin/bash"

    const val EXTRA_PATH = "com.termux.RUN_COMMAND_PATH"
    const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"

    const val DEFAULT_TIMEOUT_SECONDS = 60
    const val MAX_TIMEOUT_SECONDS = 1800
    const val BUILD_TIMEOUT_SECONDS = 3600

    /**
     * $0 = pocketcode, $1 = команда, $2 = папка управляющих файлов.
     * Команда передаётся отдельным аргументом и не вставляется в текст обёртки.
     */
    val WRAPPER: String = """
        d="${'$'}2"
        mkdir -p "${'$'}d" || exit 1
        setsid bash -c 'echo ${'$'}${'$'} > "${'$'}2/pid"; exec bash -c "${'$'}1"' _ "${'$'}1" "${'$'}d" >"${'$'}d/out" 2>"${'$'}d/err" </dev/null &
        wait ${'$'}!
        echo ${'$'}? > "${'$'}d/code.tmp"
        mv "${'$'}d/code.tmp" "${'$'}d/code"
    """.trimIndent()

    /** Запускает команду в фоне (setsid), не дожидаясь её завершения; pid пишется в controlDir. */
    val DETACHED_WRAPPER: String = """
        d="${'$'}2"
        mkdir -p "${'$'}d" || exit 1
        setsid bash -c "${'$'}1" >"${'$'}d/out" 2>"${'$'}d/err" </dev/null &
        echo ${'$'}! > "${'$'}d/pid"
        echo 0 > "${'$'}d/code.tmp"
        mv "${'$'}d/code.tmp" "${'$'}d/code"
    """.trimIndent()

    fun arguments(command: String, controlDir: File): Array<String> =
        arrayOf("-c", WRAPPER, "pocketcode", command, controlDir.absolutePath)

    fun detachedArguments(command: String, controlDir: File): Array<String> =
        arrayOf("-c", DETACHED_WRAPPER, "pocketcode", command, controlDir.absolutePath)

    fun limitOutput(text: String, head: Int = 8000, tail: Int = 22000): String {
        val limit = head + tail
        if (text.length <= limit) return text
        val omitted = text.length - limit
        return text.take(head) + "\n[... вырезано $omitted символов ...]\n" + text.takeLast(tail)
    }
}
