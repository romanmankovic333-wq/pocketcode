package dev.pocketcode.app.service

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Environment
import dev.pocketcode.core.termux.TermuxExecutor
import dev.pocketcode.core.termux.TermuxProtocol
import dev.pocketcode.core.termux.TermuxResult
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class TermuxBridge(context: Context) : TermuxExecutor {
    private val appContext = context.applicationContext

    override suspend fun execute(
        command: String,
        workdir: String,
        controlDir: File,
        timeoutSeconds: Int,
    ): TermuxResult = withContext(Dispatchers.IO) {
        if (!isTermuxInstalled()) {
            return@withContext TermuxResult(error = "Termux не установлен")
        }
        try {
            if (controlDir.exists()) controlDir.deleteRecursively()
            if (!controlDir.mkdirs()) {
                return@withContext TermuxResult(
                    error = "Не удалось создать папку управления Termux: ${controlDir.absolutePath}",
                )
            }
        } catch (e: Exception) {
            return@withContext TermuxResult(
                error = "Не удалось создать папку управления Termux: ${e.message ?: "ошибка"}",
            )
        }
        launchError(
            TermuxProtocol.BASH_PATH,
            TermuxProtocol.arguments(command, controlDir),
            workdir,
        )?.let { error ->
            return@withContext TermuxResult(error = error)
        }

        val codeFile = File(controlDir, "code")
        val deadline = System.currentTimeMillis() + timeoutSeconds * 1000L
        var timedOut = false
        try {
            while (!codeFile.exists()) {
                if (System.currentTimeMillis() >= deadline) {
                    timedOut = true
                    break
                }
                delay(100)
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                cancelGroup(controlDir)
            }
            throw e
        }
        if (timedOut) {
            cancelGroup(controlDir)
        }
        val exitCode = runCatching { codeFile.readText().trim().toIntOrNull() }.getOrNull()
        val stdout = readLimited(File(controlDir, "out"))
        val stderr = readLimited(File(controlDir, "err"))
        TermuxResult(
            stdout = stdout,
            stderr = stderr,
            exitCode = exitCode,
            timedOut = timedOut,
        )
    }

    override suspend fun check(): String? = withContext(Dispatchers.IO) {
        if (!isTermuxInstalled()) return@withContext "Termux не установлен"
        @Suppress("DEPRECATION")
        val shared = Environment.getExternalStorageDirectory()
        val checkDir = File(shared, "PocketCode/.termux-bridge/check-${UUID.randomUUID()}")
        val result = execute(
            command = "echo ok",
            workdir = "/data/data/com.termux/files/home",
            controlDir = checkDir,
            timeoutSeconds = 15,
        )
        runCatching { checkDir.deleteRecursively() }
        when {
            result.error != null -> result.error
            result.timedOut -> "Termux не ответил. Проверьте allow-external-apps = true в ~/.termux/termux.properties"
            result.exitCode == 0 && result.stdout.contains("ok") -> null
            else -> "Ответ Termux: exit ${result.exitCode}, ${result.stderr.take(200)}"
        }
    }

    override suspend fun startDetached(command: String, workdir: String, controlDir: File): String? =
        withContext(Dispatchers.IO) {
            if (!isTermuxInstalled()) return@withContext "Termux не установлен"
            try {
                if (controlDir.exists()) controlDir.deleteRecursively()
                if (!controlDir.mkdirs()) {
                    return@withContext "Не удалось создать папку управления Termux: ${controlDir.absolutePath}"
                }
            } catch (e: Exception) {
                return@withContext "Не удалось создать папку управления Termux: ${e.message ?: "ошибка"}"
            }
            launchError(
                TermuxProtocol.BASH_PATH,
                TermuxProtocol.detachedArguments(command, controlDir),
                workdir,
            )?.let { return@withContext it }
            val codeFile = File(controlDir, "code")
            var waited = 0
            while (!codeFile.exists() && waited < 5000) {
                delay(100)
                waited += 100
            }
            if (!codeFile.exists()) {
                return@withContext "Termux не запустил фоновый процесс (проверьте allow-external-apps)"
            }
            null
        }

    override suspend fun stopProcessGroup(controlDir: File) = withContext(Dispatchers.IO) {
        val pid = readPid(controlDir) ?: return@withContext
        if (pid <= 0) return@withContext
        sendSignal(pid, "TERM")
        delay(1000)
        sendSignal(pid, "KILL")
        delay(200)
    }

    private fun isTermuxInstalled(): Boolean = try {
        @Suppress("DEPRECATION")
        appContext.packageManager.getPackageInfo(TermuxProtocol.TERMUX_PACKAGE, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    private fun launchError(path: String, args: Array<String>, workdir: String): String? {
        val intent = Intent().apply {
            setClassName(TermuxProtocol.TERMUX_PACKAGE, TermuxProtocol.SERVICE_CLASS)
            action = TermuxProtocol.ACTION_RUN_COMMAND
            putExtra(TermuxProtocol.EXTRA_PATH, path)
            putExtra(TermuxProtocol.EXTRA_ARGUMENTS, args)
            putExtra(TermuxProtocol.EXTRA_WORKDIR, workdir)
            putExtra(TermuxProtocol.EXTRA_BACKGROUND, true)
            putExtra(TermuxProtocol.EXTRA_SESSION_ACTION, "0")
        }
        return try {
            appContext.startService(intent)
            null
        } catch (e: SecurityException) {
            "Нет разрешения на запуск команд Termux (com.termux.permission.RUN_COMMAND)"
        } catch (e: Exception) {
            "Не удалось запустить команду в Termux: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private suspend fun cancelGroup(controlDir: File) {
        val pid = readPid(controlDir) ?: return
        if (pid <= 0) return
        sendSignal(pid, "TERM")
        val codeFile = File(controlDir, "code")
        val deadline = System.currentTimeMillis() + 3000L
        while (!codeFile.exists() && System.currentTimeMillis() < deadline) {
            delay(100)
        }
        if (!codeFile.exists()) {
            sendSignal(pid, "KILL")
            delay(300)
        }
    }

    private fun sendSignal(pid: Long, signal: String) {
        launchError(
            TermuxProtocol.BASH_PATH,
            arrayOf("-c", "kill -$signal -$pid"),
            "/data/data/com.termux/files/home",
        )
    }

    private suspend fun readPid(controlDir: File): Long? {
        val pidFile = File(controlDir, "pid")
        repeat(30) {
            val text = runCatching { pidFile.readText().trim() }.getOrDefault("")
            val pid = text.toLongOrNull()
            if (pid != null && pid > 0) return pid
            delay(50)
        }
        return null
    }

    private fun readLimited(file: File): String {
        if (!file.exists()) return ""
        val length = file.length()
        if (length <= 0) return ""
        return try {
            if (length <= 30_000L) {
                file.readText(Charsets.UTF_8)
            } else {
                RandomAccessFile(file, "r").use { raf ->
                    val head = ByteArray(8000)
                    raf.readFully(head)
                    val tail = ByteArray(22000)
                    raf.seek(length - tail.size)
                    raf.readFully(tail)
                    val omitted = length - head.size - tail.size
                    String(head, Charsets.UTF_8) +
                        "\n[... вырезано $omitted байт ...]\n" +
                        String(tail, Charsets.UTF_8)
                }
            }
        } catch (e: Exception) {
            ""
        }
    }
}
