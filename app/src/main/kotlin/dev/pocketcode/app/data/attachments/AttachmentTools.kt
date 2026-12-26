package dev.pocketcode.app.data.attachments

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

class ReadImageTool(private val store: AttachmentStore) : Tool {
    override val spec = ToolSpec(
        name = "read_image",
        description = "Read an image from the workspace or from attachment://<id> of the current session, compress it and attach it to the next model request as a vision image. Requires a vision-capable provider.",
        parameters = objectSchema(
            listOf(
                "path" to stringSchema("Workspace-relative image path or attachment://<id>."),
            ),
            required = listOf("path"),
        ),
    )

    override val readOnly = true

    override val risk = ToolRisk.READ_ONLY

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val rawPath = args.requiredString("path")
        if (!context.visionEnabled) {
            return ToolResult(
                "Текущий провайдер не поддерживает vision. Включите «Поддержка изображений (vision)» в настройках провайдера.",
                isError = true,
            )
        }
        val source: File = if (rawPath.startsWith("attachment://")) {
            val id = rawPath.removePrefix("attachment://")
            val attachment = context.sessionAttachments.firstOrNull { it.id == id && it.kind == AttachmentKind.IMAGE }
                ?: return ToolResult("Вложение не найдено в текущей сессии: $id", isError = true)
            if (!store.verifySessionAttachment(context.sessionId, attachment)) {
                return ToolResult("Доступ к вложению запрещён: $id", isError = true)
            }
            val file = File(attachment.path)
            if (!file.isFile) return ToolResult("Файл вложения недоступен: $id", isError = true)
            file
        } else {
            val safe = SkillFiles.safeRelativePath(rawPath)
                ?: return ToolResult("Некорректный путь: $rawPath", isError = true)
            try {
                val root = context.workspace.canonicalFile
                val candidate = File(root, safe).canonicalFile
                if (!candidate.path.startsWith(root.path + File.separator)) {
                    return ToolResult("Путь вне рабочей папки: $rawPath", isError = true)
                }
                if (!candidate.isFile) return ToolResult("Файл не найден: $rawPath", isError = true)
                candidate
            } catch (e: Exception) {
                return ToolResult("Не удалось открыть файл: $rawPath", isError = true)
            }
        }
        val cacheDir = File(context.workspace, ".pocketcode/cache")
        val target = File(cacheDir, "vision-${UUID.randomUUID()}.jpg")
        val meta = store.compressForVision(source, target)
            ?: return ToolResult("Не удалось прочитать изображение: $rawPath", isError = true)
        val attachment = Attachment(
            id = UUID.randomUUID().toString(),
            kind = AttachmentKind.IMAGE,
            path = source.absolutePath,
            name = source.name,
            mime = "image/jpeg",
            size = meta.size,
            thumbnailPath = target.absolutePath,
            width = meta.width,
            height = meta.height,
        )
        context.pendingAttachments.add(attachment)
        return ToolResult(
            "Изображение ${source.name} (${meta.width}x${meta.height}) подготовлено и будет прикреплено к следующему запросу модели как vision-вложение.",
        )
    }
}

class ReadAttachmentTool(private val store: AttachmentStore) : Tool {
    override val spec = ToolSpec(
        name = "read_attachment",
        description = "Read an attachment of the current session by id (attachment://<id>). Text files are returned with a size limit; images and videos return metadata. Read-only and limited to the current session.",
        parameters = objectSchema(
            listOf(
                "id" to stringSchema("Attachment id or attachment://<id>."),
            ),
            required = listOf("id"),
        ),
    )

    override val readOnly = true

    override val risk = ToolRisk.READ_ONLY

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val raw = args.requiredString("id")
        val id = raw.removePrefix("attachment://")
        val attachment = context.sessionAttachments.firstOrNull { it.id == id }
            ?: return ToolResult("Вложение не найдено в текущей сессии: $id", isError = true)
        if (!store.verifySessionAttachment(context.sessionId, attachment)) {
            return ToolResult("Доступ к вложению запрещён: $id", isError = true)
        }
        return when (attachment.kind) {
            AttachmentKind.IMAGE -> ToolResult(
                buildString {
                    append("Вложение ${attachment.name.ifBlank { id }}: изображение")
                    if (attachment.width != null && attachment.height != null) {
                        append(" ${attachment.width}x${attachment.height}")
                    }
                    append(", ${attachment.mime}, ${attachment.size} байт.")
                    if (context.visionEnabled) {
                        append(" Чтобы модель увидела картинку, вызови read_image с path=attachment://${attachment.id}.")
                    } else {
                        append(" Провайдер не поддерживает vision.")
                    }
                },
            )
            AttachmentKind.VIDEO -> ToolResult(
                "Вложение ${attachment.name.ifBlank { id }}: видео, ${attachment.mime}, ${attachment.size} байт. " +
                    "Метаданные: video_info (path=attachment://${attachment.id}); кадры для vision-модели: video_frames (path=attachment://${attachment.id}).",
            )
            AttachmentKind.FILE -> {
                val text = store.readTextAttachment(context.sessionId, attachment)
                    ?: return ToolResult(
                        "Вложение ${attachment.name.ifBlank { id }}: бинарный или слишком большой файл (${attachment.mime}, ${attachment.size} байт)",
                        isError = true,
                    )
                ToolResult(text)
            }
        }
    }
}
