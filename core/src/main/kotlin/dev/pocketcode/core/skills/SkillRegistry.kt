package dev.pocketcode.core.skills

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SkillRegistry(
    private val roots: List<File>,
    private val maxSkills: Int = 50,
    private val maxSkillFileBytes: Long = 100_000L,
    private val maxFiles: Int = 200,
    private val maxTotalBytes: Long = 5 * 1024 * 1024L,
    private val maxExtraFileBytes: Long = 2 * 1024 * 1024L,
) {
    suspend fun scan(): List<Skill> = withContext(Dispatchers.IO) {
        val result = LinkedHashMap<String, Skill>()
        for (root in roots) {
            if (result.size >= maxSkills) break
            val dirs = try {
                root.listFiles { file -> file.isDirectory }?.sortedBy { it.name }.orEmpty()
            } catch (e: SecurityException) {
                emptyList()
            }
            for (dir in dirs) {
                if (result.size >= maxSkills) break
                val skillFile = File(dir, "SKILL.md")
                if (!skillFile.isFile || skillFile.length() > maxSkillFileBytes) continue
                val text = try {
                    skillFile.readText(Charsets.UTF_8)
                } catch (e: IOException) {
                    continue
                }
                val parsed = SkillParser.parse(dir.name, text, skillFile.absolutePath)
                val skill = withDirectorySnapshot(dir, parsed)
                val key = if (skill.isValid) "name:${skill.name}" else "path:${skill.sourcePath}"
                if (key !in result) result[key] = skill
            }
        }
        result.values.toList()
    }

    private fun withDirectorySnapshot(dir: File, parsed: Skill): Skill {
        val root = try {
            dir.canonicalFile
        } catch (e: IOException) {
            return tooBig(parsed, "Не удалось прочитать папку скилла")
        }
        val files = mutableListOf<File>()
        val queue = ArrayDeque<File>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val children = try {
                current.listFiles().orEmpty()
            } catch (e: SecurityException) {
                emptyArray()
            }
            for (child in children) {
                val name = child.name
                if (name in SKIP_NAMES) continue
                val canonical = try {
                    child.canonicalFile
                } catch (e: IOException) {
                    continue
                }
                if (!canonical.path.startsWith(root.path + File.separator)) continue
                if (child.isDirectory) queue.add(canonical) else if (child.isFile) files.add(canonical)
            }
        }
        if (files.size > maxFiles) return tooBig(parsed, "Слишком много файлов в скилле (максимум $maxFiles)")
        val allFiles = files.map { file ->
            val relative = file.relativeTo(root).path.replace(File.separatorChar, '/')
            relative to file
        }.sortedBy { it.first }
        if (allFiles.none { it.first == "SKILL.md" }) return tooBig(parsed, "В папке скилла нет SKILL.md")
        var total = 0L
        val digest = MessageDigest.getInstance("SHA-256")
        for ((relative, file) in allFiles) {
            val length = file.length()
            if (relative != "SKILL.md" && length > maxExtraFileBytes) {
                return tooBig(parsed, "Файл скилла слишком большой: $relative")
            }
            total += length
            if (total > maxTotalBytes) {
                return tooBig(parsed, "Скилл слишком большой (максимум ${maxTotalBytes / (1024 * 1024)} МБ)")
            }
            val bytes = try {
                file.readBytes()
            } catch (e: IOException) {
                return tooBig(parsed, "Не удалось прочитать файл: $relative")
            }
            digest.update(relative.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(SkillParser.hex(MessageDigest.getInstance("SHA-256").digest(bytes)).toByteArray(Charsets.UTF_8))
            digest.update('\n'.code.toByte())
        }
        return parsed.copy(
            sha256 = SkillParser.hex(digest.digest()),
            files = allFiles.map { it.first },
        )
    }

    private fun tooBig(parsed: Skill, error: String): Skill = parsed.copy(
        isValid = false,
        error = error,
    )

    private companion object {
        val SKIP_NAMES = setOf(".git", "__MACOSX", ".DS_Store", "node_modules", "build", ".gradle")
    }
}
