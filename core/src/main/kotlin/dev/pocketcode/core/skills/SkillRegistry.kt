package dev.pocketcode.core.skills

import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SkillRegistry(
    private val roots: List<File>,
    private val maxSkills: Int = 50,
    private val maxFileBytes: Long = 100_000L,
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
                val file = File(dir, "SKILL.md")
                if (!file.isFile || file.length() > maxFileBytes) continue
                val text = try {
                    file.readText(Charsets.UTF_8)
                } catch (e: IOException) {
                    continue
                }
                val skill = SkillParser.parse(dir.name, text, file.absolutePath)
                val key = if (skill.isValid) "name:${skill.name}" else "path:${skill.sourcePath}"
                if (key !in result) result[key] = skill
            }
        }
        result.values.toList()
    }
}
