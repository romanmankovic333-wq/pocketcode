package dev.pocketcode.app.data.updates

import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

object SharedUpdates {
    @Suppress("DEPRECATION")
    fun dir(): File = File(Environment.getExternalStorageDirectory(), "PocketCode/.pocketcode/updates")

    fun candidate(): File = File(dir(), "candidate-dev.apk")

    fun lastGood(): File = File(dir(), "last-good-dev.apk")
}

object ApkInstaller {
    /** Копирует APK в filesDir/updates и открывает системный установщик Android (без тихой установки). */
    fun installSharedApk(context: Context, source: File, targetName: String): String? {
        if (!source.isFile || source.length() <= 0L) {
            return "APK не найден: ${source.absolutePath}"
        }
        val updatesDir = File(context.applicationContext.filesDir, "updates")
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            return "Не удалось создать папку updates"
        }
        val target = File(updatesDir, targetName)
        val tmp = File(updatesDir, "$targetName.tmp")
        try {
            source.copyTo(tmp, overwrite = true)
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw IOException("Не удалось заменить $targetName")
            }
        } catch (e: Exception) {
            tmp.delete()
            return "Не удалось подготовить APK: ${e.message ?: "ошибка"}"
        }
        return try {
            val uri = FileProvider.getUriForFile(
                context.applicationContext,
                "${context.packageName}.fileprovider",
                target,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.applicationContext.startActivity(intent)
            null
        } catch (e: Exception) {
            "Не удалось открыть установщик: ${e.message ?: "ошибка"}"
        }
    }
}
