package dev.pocketcode.core.tools

import dev.pocketcode.core.termux.TermuxExecutor
import dev.pocketcode.core.termux.TermuxProtocol
import java.io.File
import java.io.IOException
import kotlinx.serialization.json.JsonObject

class BuildSelfTool(
    private val executor: TermuxExecutor,
    private val repoPath: suspend () -> String,
    private val sharedUpdatesDir: File,
    private val isDevBuild: Boolean,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val newId: () -> String = { java.util.UUID.randomUUID().toString() },
) : Tool {
    override val spec = ToolSpec(
        name = "build_self",
        description = "Build PocketCode .dev APK from the configured repository via Termux, run tests, create an autobuild git tag and save candidate-dev.apk + last-good-dev.apk. Always requires manual approval; never installs anything. Available only in the .dev app.",
        parameters = objectSchema(emptyList(), required = emptyList()),
    )

    override val readOnly = false
    override val risk = ToolRisk.SELF_MODIFY

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        if (!isDevBuild) {
            return ToolResult(
                "build_self доступен только в .dev-приложении PocketCode Dev, чтобы не пересобрать и не установить dev-сборку поверх стабильной версии.",
                isError = true,
            )
        }
        val rawRepo = runCatching { repoPath() }.getOrDefault("").trim()
        if (rawRepo.isEmpty()) {
            return ToolResult(
                "Не задан путь к репозиторию PocketCode. Укажите его в «Настройки → Самосборка».",
                isError = true,
            )
        }
        val repo = rawRepo.trimEnd('/')
        if (!repo.startsWith("/") || repo.split('/').any { it == ".." }) {
            return ToolResult("Некорректный путь к репозиторию PocketCode: $rawRepo", isError = true)
        }
        val repoQ = shellQuote(repo)

        val preflight = run("cd $repoQ && test -f settings.gradle.kts && test -f scripts/check.sh && test -f app/build.gradle.kts && grep -q 'applicationIdSuffix' app/build.gradle.kts && echo POCKETCODE_REPO_OK", context, 30)
        preflight.problem?.let { return ToolResult("Репозиторий PocketCode не готов: $it", isError = true) }
        if (!preflight.stdout.contains("POCKETCODE_REPO_OK") || preflight.exitCode != 0) {
            return ToolResult(
                "Репозиторий PocketCode не найден или не настроен .dev-вариант ($repo). Проверьте settings.gradle.kts, scripts/check.sh и applicationIdSuffix в app/build.gradle.kts.",
                isError = true,
            )
        }

        val status = run("cd $repoQ && git status --short && echo ---BRANCH--- && git rev-parse --abbrev-ref HEAD && git describe --tags --always 2>/dev/null || true", context, 30)
        status.problem?.let { return ToolResult("Не удалось проверить git-статус: $it", isError = true) }
        val rawStatus = status.stdout
        val beforeBranch = rawStatus.substringBefore("---BRANCH---").trim()
        val afterBranch = rawStatus.substringAfter("---BRANCH---", "").trim().lines().filter { it.isNotBlank() }
        val dirty = beforeBranch.isNotEmpty()
        val branch = afterBranch.getOrNull(0) ?: "?"
        val commit = afterBranch.getOrNull(1) ?: "?"

        val timestamp = now()
        val tag = "autobuild-$timestamp"
        val tagResult = run("cd $repoQ && git tag -f ${shellQuote(tag)}", context, 30)
        tagResult.problem?.let { return ToolResult("Не удалось создать снимок git ($tag): $it", isError = true) }

        val build = run(
            "cd $repoQ && bash scripts/check.sh :core:test :app:testDebugUnitTest :app:assembleDev",
            context,
            TermuxProtocol.BUILD_TIMEOUT_SECONDS,
        )
        build.problem?.let { return ToolResult("Сборка .dev не выполнена: $it", isError = true) }
        if (build.exitCode != 0) {
            val log = (build.stdout + "\n" + build.stderr).trim().takeLast(LOG_TAIL_CHARS)
            return ToolResult(
                "Сборка .dev не удалась (exit ${build.exitCode ?: "?"}). Установка не предлагается.\nТег снимка: $tag\n--- лог ---\n$log",
                isError = true,
            )
        }

        val sharedQ = shellQuote(sharedUpdatesDir.absolutePath)
        val stage = run(
            "cd $repoQ && APK=\$(ls -1 app/build/outputs/apk/dev/*.apk 2>/dev/null | head -n 1) && test -n \"\$APK\" && test -f \"\$APK\" && " +
                "mkdir -p $sharedQ && cp \"\$APK\" $sharedQ/candidate-dev.apk.tmp && mv $sharedQ/candidate-dev.apk.tmp $sharedQ/candidate-dev.apk && echo STAGED",
            context,
            60,
        )
        stage.problem?.let { return ToolResult("Не удалось забрать dev-APK: $it", isError = true) }
        if (stage.exitCode != 0 || !stage.stdout.contains("STAGED")) {
            return ToolResult(
                "Сборка прошла, но dev-APK не найден в app/build/outputs/apk/dev/. Тег снимка: $tag",
                isError = true,
            )
        }

        val candidate = File(sharedUpdatesDir, "candidate-dev.apk")
        val lastGood = File(sharedUpdatesDir, "last-good-dev.apk")
        val copied = runCatching {
            if (!candidate.isFile || candidate.length() <= 0L) throw IOException("candidate-dev.apk пуст")
            copyAtomic(candidate, lastGood)
            candidate.length()
        }.getOrElse { error ->
            return ToolResult("Не удалось сохранить dev-APK: ${error.message ?: "ошибка"}", isError = true)
        }

        val summary = buildString {
            append("Dev-сборка PocketCode успешно собрана и проверена тестами.\n")
            append("Ветка: $branch · коммит: $commit\n")
            append("Снимок git: тег $tag\n")
            if (dirty) append("Внимание: в репозитории есть незакоммиченные изменения — они вошли в APK, но не в тег.\n")
            append("Файлы: ${candidate.absolutePath} и ${lastGood.absolutePath} (${copied} байт)\n")
            append("Установка только вручную через установщик Android. Откат доступен в стабильном PocketCode кнопкой «Установить последний удачный dev».")
        }
        return ToolResult(summary)
    }

    private fun copyAtomic(source: File, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        source.copyTo(tmp, overwrite = true)
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IOException("Не удалось сохранить ${target.name}")
        }
    }

    private data class RunResult(
        val stdout: String,
        val stderr: String,
        val exitCode: Int?,
        val problem: String?,
    )

    private suspend fun run(command: String, context: ToolContext, timeout: Int): RunResult {
        val controlDir = File(context.workspace, ".pocketcode/termux-run/build-${newId()}")
        val result = executor.execute(
            command = command,
            workdir = "/data/data/com.termux/files/home",
            controlDir = controlDir,
            timeoutSeconds = timeout,
        )
        runCatching { controlDir.deleteRecursively() }
        val problem = when {
            result.error != null -> result.error
            result.timedOut -> "таймаут ${timeout} с"
            else -> null
        }
        return RunResult(result.stdout, result.stderr, result.exitCode, problem)
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private companion object {
        const val LOG_TAIL_CHARS = 4000
    }
}
