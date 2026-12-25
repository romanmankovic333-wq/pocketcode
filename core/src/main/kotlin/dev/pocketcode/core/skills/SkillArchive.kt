package dev.pocketcode.core.skills

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

class SkillArchiveException(message: String) : Exception(message)

data class ImportedSkill(
    val folderName: String,
    val files: Map<String, ByteArray>,
)

object SkillArchive {
    const val MAX_TOTAL_BYTES = 5 * 1024 * 1024
    const val MAX_FILES = 200
    const val MAX_FILE_BYTES = 2 * 1024 * 1024
    const val MAX_SKILL_FILE_BYTES = 100 * 1024

    fun readZip(
        input: InputStream,
        fallbackName: String,
        maxTotalBytes: Int = MAX_TOTAL_BYTES,
        maxFiles: Int = MAX_FILES,
        maxFileBytes: Int = MAX_FILE_BYTES,
    ): List<ImportedSkill> {
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0
        var fileCount = 0
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            while (true) {
                val entry = try {
                    zip.nextEntry
                } catch (e: IOException) {
                    throw SkillArchiveException("Повреждённый ZIP-архив")
                } ?: break
                if (entry.isDirectory) continue
                val normalized = normalizeEntry(entry.name) ?: continue
                if (normalized.startsWith("__MACOSX/") || normalized == ".DS_Store") continue
                fileCount++
                if (fileCount > maxFiles) {
                    throw SkillArchiveException("Слишком много файлов в архиве (максимум $maxFiles)")
                }
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val read = zip.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxTotalBytes) {
                        throw SkillArchiveException(
                            "Архив слишком большой (максимум ${maxTotalBytes / (1024 * 1024)} МБ)",
                        )
                    }
                    if (out.size() + read > maxFileBytes) {
                        throw SkillArchiveException("Файл слишком большой: $normalized")
                    }
                    out.write(buffer, 0, read)
                }
                entries[normalized] = out.toByteArray()
            }
        }

        val skillPaths = entries.keys.filter { it == "SKILL.md" || it.endsWith("/SKILL.md") }
        if (skillPaths.isEmpty()) throw SkillArchiveException("В архиве нет SKILL.md")

        val result = mutableListOf<ImportedSkill>()
        for (skillPath in skillPaths) {
            val root = skillPath.removeSuffix("SKILL.md").trimEnd('/')
            val prefix = if (root.isEmpty()) "" else "$root/"
            val files = LinkedHashMap<String, ByteArray>()
            for ((path, bytes) in entries) {
                if (root.isEmpty()) {
                    files[path] = bytes
                } else if (path.startsWith(prefix)) {
                    files[path.removePrefix(prefix)] = bytes
                }
            }
            val skillMd = files["SKILL.md"] ?: continue
            if (skillMd.size > MAX_SKILL_FILE_BYTES) {
                throw SkillArchiveException("SKILL.md слишком большой (максимум 100 КБ)")
            }
            val folder = root.substringAfterLast('/').ifBlank { sanitizeFolder(fallbackName) }
            result.add(ImportedSkill(folder, files))
        }
        if (result.isEmpty()) throw SkillArchiveException("Не удалось найти скиллы в архиве")
        return result
    }

    private fun normalizeEntry(name: String): String? {
        val normalized = name.replace('\\', '/')
        if (normalized.startsWith("/") || normalized.contains('\u0000')) return null
        val parts = normalized.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }

    private fun sanitizeFolder(name: String): String {
        val base = name.replace(Regex("(?i)\\.zip$"), "")
        val safe = base.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim('.', '_', ' ')
        return safe.ifBlank { "skill" }
    }
}
