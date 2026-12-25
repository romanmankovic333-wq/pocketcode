package dev.pocketcode.app.data.attachments

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import dev.pocketcode.core.model.Attachment
import dev.pocketcode.core.model.AttachmentKind
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ImageMeta(val width: Int, val height: Int, val size: Long)

class AttachmentStore(
    context: Context,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val appContext = context.applicationContext
    private val rootDir = File(appContext.filesDir, "attachments")

    private fun sessionDir(sessionId: String): File = File(rootDir, sessionId.replace(Regex("[^A-Za-z0-9._-]"), "_"))

    suspend fun importUri(sessionId: String, uri: Uri): Attachment = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver
        val displayName = queryDisplayName(uri) ?: "file"
        val mime = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: guessMime(displayName)
        val kind = when {
            mime.startsWith("image/") -> AttachmentKind.IMAGE
            mime.startsWith("video/") -> AttachmentKind.VIDEO
            else -> AttachmentKind.FILE
        }
        val id = newId()
        val dir = sessionDir(sessionId)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Не удалось создать папку вложений")
        val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "file" }
        val target = File(dir, "${id}_$safeName")
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("Не удалось открыть файл")
            input.use { source ->
                target.outputStream().use { out -> source.copyTo(out) }
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        var width: Int? = null
        var height: Int? = null
        var thumbnail: String? = null
        if (kind == AttachmentKind.IMAGE) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(target.absolutePath, bounds)
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                width = bounds.outWidth
                height = bounds.outHeight
                val sample = ImageSizes.sampleSizeFor(width, height, VISION_MAX_SIDE)
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val bitmap = BitmapFactory.decodeFile(target.absolutePath, options)
                if (bitmap != null) {
                    val out = File(dir, "${id}_vision.jpg")
                    try {
                        FileOutputStream(out).use { stream ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
                        }
                        thumbnail = out.absolutePath
                    } catch (e: IOException) {
                        out.delete()
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
        Attachment(
            id = id,
            kind = kind,
            path = target.absolutePath,
            name = displayName,
            mime = mime,
            size = target.length(),
            thumbnailPath = thumbnail,
            width = width,
            height = height,
        )
    }

    fun delete(attachment: Attachment) {
        File(attachment.path).delete()
        attachment.thumbnailPath?.let { File(it).delete() }
    }

    /** Проверяет, что вложение принадлежит папке данной сессии (защита от выхода за пределы сессии). */
    fun verifySessionAttachment(sessionId: String, attachment: Attachment): Boolean {
        val dir = try {
            sessionDir(sessionId).canonicalFile
        } catch (e: IOException) {
            return false
        }
        val file = try {
            File(attachment.path).canonicalFile
        } catch (e: IOException) {
            return false
        }
        return file.path.startsWith(dir.path + File.separator) && file.isFile
    }

    suspend fun compressForVision(source: File, target: File): ImageMeta? = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
        val sample = ImageSizes.sampleSizeFor(bounds.outWidth, bounds.outHeight, VISION_MAX_SIDE)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(source.absolutePath, options) ?: return@withContext null
        return@withContext try {
            target.parentFile?.mkdirs()
            FileOutputStream(target).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
            }
            ImageMeta(
                width = bitmap.width,
                height = bitmap.height,
                size = target.length(),
            )
        } catch (e: IOException) {
            target.delete()
            null
        } finally {
            bitmap.recycle()
        }
    }

    fun decodePreview(path: String, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = ImageSizes.sampleSizeFor(bounds.outWidth, bounds.outHeight, maxSide)
        }
        return BitmapFactory.decodeFile(path, options)
    }

    fun readTextAttachment(sessionId: String, attachment: Attachment): String? {
        if (!verifySessionAttachment(sessionId, attachment)) return null
        val file = File(attachment.path)
        if (file.length() > MAX_TEXT_BYTES) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.take(8000).any { it == 0.toByte() }) return null
        return String(bytes, Charsets.UTF_8).take(MAX_TEXT_CHARS)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "txt", "md", "kt", "json", "xml", "csv" -> "text/plain"
        "pdf" -> "application/pdf"
        else -> "application/octet-stream"
    }

    companion object {
        const val VISION_MAX_SIDE = 1568
        const val PREVIEW_MAX_SIDE = 512
        private const val MAX_TEXT_BYTES = 2L * 1024 * 1024
        private const val MAX_TEXT_CHARS = 50_000
    }
}
