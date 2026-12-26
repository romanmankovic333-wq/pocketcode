package dev.pocketcode.app.data.attachments

import dev.pocketcode.core.media.VideoFormat
import dev.pocketcode.core.model.Attachment
import dev.pocketcode.core.model.AttachmentKind
import dev.pocketcode.core.skills.SkillFiles
import dev.pocketcode.core.tools.Tool
import dev.pocketcode.core.tools.ToolContext
import dev.pocketcode.core.tools.ToolResult
import dev.pocketcode.core.tools.ToolRisk
import dev.pocketcode.core.tools.ToolSpec
import dev.pocketcode.core.tools.objectSchema
import dev.pocketcode.core.tools.requiredString
import dev.pocketcode.core.tools.stringSchema
import java.io.File
import java.util.UUID
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

private sealed interface VideoSource {
    data class Ok(val file: File, val name: String) : VideoSource
    data class Error(val message: String) : VideoSource
}

private fun resolveVideoSource(
    rawPath: String,
    context: ToolContext,
    store: AttachmentStore,
    requireVideoAttachment: Boolean,
): VideoSource {
    if (rawPath.startsWith("attachment://")) {
        val id = rawPath.removePrefix("attachment://")
        val attachment = context.sessionAttachments.firstOrNull { it.id == id }
            ?: return VideoSource.Error("Вложение не найдено в текущей сессии: $id")
        if (requireVideoAttachment && attachment.kind != AttachmentKind.VIDEO) {
            return VideoSource.Error("Вложение не является видео: $id")
        }
        if (!store.verifySessionAttachment(context.sessionId, attachment)) {
            return VideoSource.Error("Доступ к вложению запрещён: $id")
        }
        val file = File(attachment.path)
        if (!file.isFile) return VideoSource.Error("Файл вложения недоступен: $id")
        return VideoSource.Ok(file, attachment.name.ifBlank { file.name })
    }
    val safe = SkillFiles.safeRelativePath(rawPath)
        ?: return VideoSource.Error("Некорректный путь: $rawPath")
    return try {
        val root = context.workspace.canonicalFile
        val candidate = File(root, safe).canonicalFile
        if (!candidate.path.startsWith(root.path + File.separator)) {
            VideoSource.Error("Путь вне рабочей папки: $rawPath")
        } else if (!candidate.isFile) {
            VideoSource.Error("Файл не найден: $rawPath")
        } else {
            VideoSource.Ok(candidate, candidate.name)
        }
    } catch (e: Exception) {
        VideoSource.Error("Не удалось открыть файл: $rawPath")
    }
}

class VideoInfoTool(private val store: AttachmentStore) : Tool {
    override val spec = ToolSpec(
        name = "video_info",
        description = "Read video metadata (duration, frame size, MIME, bitrate, audio) from a workspace path or attachment://<id> of the current session. Read-only.",
        parameters = objectSchema(
            listOf("path" to stringSchema("Workspace-relative video path or attachment://<id>.")),
            required = listOf("path"),
        ),
    )

    override val readOnly = true
    override val risk = ToolRisk.READ_ONLY

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val rawPath = args.requiredString("path")
        val source = when (val resolved = resolveVideoSource(rawPath, context, store, requireVideoAttachment = false)) {
            is VideoSource.Error -> return ToolResult(resolved.message, isError = true)
            is VideoSource.Ok -> resolved
        }
        val meta = store.readVideoMetadata(source.file)
        val text = VideoFormat.formatInfo(source.name, meta)
        val broken = meta.width == null && meta.height == null && meta.durationMs == null
        return ToolResult(text, isError = broken)
    }
}

class VideoFramesTool(private val store: AttachmentStore) : Tool {
    override val spec = ToolSpec(
        name = "video_frames",
        description = "Extract up to 6 frames (JPEG) from a video and attach them to the next model request as mandatory vision images. Requires a vision-capable provider and a workspace path or attachment://<id>.",
        parameters = objectSchema(
            listOf(
                "path" to stringSchema("Workspace-relative video path or attachment://<id>."),
                "count" to stringSchema("Number of frames, 1..6 (default 3)."),
            ),
            required = listOf("path"),
        ),
    )

    override val readOnly = true
    override val risk = ToolRisk.READ_ONLY

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        if (!context.visionEnabled) {
            return ToolResult(
                "Текущий провайдер не поддерживает vision. Кадры видео передаются модели только как изображения; включите «Поддержка изображений (vision)» в настройках провайдера (например, DeepSeek не поддерживает изображения).",
                isError = true,
            )
        }
        val rawPath = args.requiredString("path")
        val count = (args["count"] as? JsonPrimitive)?.intOrNull ?: 3
        val source = when (val resolved = resolveVideoSource(rawPath, context, store, requireVideoAttachment = true)) {
            is VideoSource.Error -> return ToolResult(resolved.message, isError = true)
            is VideoSource.Ok -> resolved
        }
        val meta = store.readVideoMetadata(source.file)
        if (meta.width == null && meta.height == null && meta.durationMs == null) {
            return ToolResult("Не удалось прочитать видео: ${source.name} (файл повреждён или формат не поддерживается)", isError = true)
        }
        val times = VideoFormat.frameTimesUs(meta.durationMs, count)
        val cacheDir = File(context.workspace, ".pocketcode/cache")
        if (!cacheDir.exists() && !cacheDir.mkdirs()) {
            return ToolResult("Не удалось создать папку кэша: ${cacheDir.absolutePath}", isError = true)
        }
        val prepared = mutableListOf<String>()
        var firstError: String? = null
        for ((index, timeUs) in times.withIndex()) {
            val target = File(cacheDir, "video-${UUID.randomUUID()}-${index + 1}.jpg")
            val frameMeta = store.extractVideoFrame(source.file, timeUs, target, AttachmentStore.VISION_MAX_SIDE)
            if (frameMeta == null) {
                target.delete()
                if (firstError == null) firstError = "не удалось извлечь кадр на ${VideoFormat.formatDuration(timeUs / 1000)}"
                continue
            }
            val attachment = Attachment(
                id = UUID.randomUUID().toString(),
                kind = AttachmentKind.IMAGE,
                path = source.file.absolutePath,
                name = "${source.name} — кадр ${index + 1}",
                mime = "image/jpeg",
                size = frameMeta.size,
                thumbnailPath = target.absolutePath,
                width = frameMeta.width,
                height = frameMeta.height,
            )
            context.pendingAttachments.add(attachment)
            prepared.add("${index + 1}: ${VideoFormat.formatDuration(timeUs / 1000)} (${frameMeta.width}x${frameMeta.height})")
        }
        if (prepared.isEmpty()) {
            return ToolResult(
                "Не удалось извлечь кадры из видео ${source.name}: ${firstError ?: "неизвестная ошибка"}",
                isError = true,
            )
        }
        val summary = buildString {
            append("Извлечено кадров: ${prepared.size} из ${source.name}. ")
            append("Кадры обязательно прикреплены к следующему запросу модели как vision-изображения.\n")
            append(prepared.joinToString("\n"))
        }
        return ToolResult(summary)
    }
}
