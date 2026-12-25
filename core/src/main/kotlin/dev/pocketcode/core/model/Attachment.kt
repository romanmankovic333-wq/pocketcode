package dev.pocketcode.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AttachmentKind { IMAGE, VIDEO, FILE }

@Serializable
data class Attachment(
    val id: String,
    val kind: AttachmentKind,
    /** Абсолютный путь к сохранённой копии файла в данных приложения. */
    val path: String,
    val name: String = "",
    val mime: String = "",
    val size: Long = 0,
    /** Уменьшенная JPEG-копия для превью и отправки vision-модели. */
    val thumbnailPath: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,
)
