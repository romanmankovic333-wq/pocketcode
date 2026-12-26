package dev.pocketcode.core.media

data class VideoMetadata(
    val durationMs: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val mime: String? = null,
    val size: Long = 0,
    val bitrate: Int? = null,
    val hasAudio: Boolean? = null,
)

object VideoFormat {
    const val MAX_FRAMES = 6

    fun formatInfo(name: String, meta: VideoMetadata): String {
        if (meta.width == null && meta.height == null && meta.durationMs == null) {
            return "Не удалось прочитать метаданные видео: $name (файл повреждён или формат не поддерживается)"
        }
        val lines = mutableListOf<String>()
        lines.add("Видео: ${name.ifBlank { "без имени" }}")
        if (meta.width != null && meta.height != null) lines.add("Размер кадра: ${meta.width}x${meta.height}")
        if (meta.durationMs != null) lines.add("Длительность: ${formatDuration(meta.durationMs)}")
        if (meta.mime != null) lines.add("MIME: ${meta.mime}")
        if (meta.bitrate != null && meta.bitrate > 0) lines.add("Битрейт: ${meta.bitrate / 1000} кбит/с")
        if (meta.hasAudio != null) lines.add("Аудио: ${if (meta.hasAudio) "есть" else "нет"}")
        lines.add("Размер файла: ${formatSize(meta.size)}")
        return lines.joinToString("\n")
    }

    fun frameTimesUs(durationMs: Long?, count: Int): List<Long> {
        val n = count.coerceIn(1, MAX_FRAMES)
        val duration = durationMs ?: return listOf(0L)
        if (duration <= 0) return listOf(0L)
        if (n == 1) return listOf(duration * 500L)
        val durationUs = duration * 1000L
        return (0 until n).map { index ->
            (durationUs * index) / (n - 1)
        }
    }

    fun formatDuration(ms: Long): String {
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        val millis = ms % 1000
        return if (hours > 0) {
            String.format("%d:%02d:%02d.%03d", hours, minutes, seconds, millis)
        } else {
            String.format("%d:%02d.%03d", minutes, seconds, millis)
        }
    }

    fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format("%.1f МБ", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format("%.1f КБ", bytes / 1024.0)
        else -> "$bytes байт"
    }
}
