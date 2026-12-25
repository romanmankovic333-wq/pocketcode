package dev.pocketcode.core.skills

import java.security.MessageDigest

object SkillParser {
    fun parse(folderName: String, content: String, sourcePath: String): Skill {
        val sha = sha256(content)
        val normalized = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')
        if (lines.firstOrNull()?.trim() != "---") {
            return invalid(folderName, sourcePath, sha, "Нет frontmatter")
        }
        val endIndex = (1 until lines.size).firstOrNull { lines[it].trim() == "---" }
            ?: return invalid(folderName, sourcePath, sha, "Не закрыт frontmatter")
        val header = lines.subList(1, endIndex)
        val body = lines.drop(endIndex + 1).joinToString("\n").trim()
        val name = field(header, "name")?.takeIf { it.isNotBlank() }
            ?: return invalid(folderName, sourcePath, sha, "Не указан name")
        val description = field(header, "description")?.takeIf { it.isNotBlank() }
            ?: return invalid(name, sourcePath, sha, "Не указан description")
        if (body.isBlank()) return invalid(name, sourcePath, sha, "Пустое тело скилла")
        return Skill(
            name = name,
            description = description,
            body = body,
            sourcePath = sourcePath,
            sha256 = sha,
            isValid = true,
            error = null,
        )
    }

    fun sha256(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun field(header: List<String>, key: String): String? {
        val line = header.firstOrNull { it.trimStart().startsWith("$key:") } ?: return null
        return line.substringAfter(':').trim().trim('"', '\'')
    }

    private fun invalid(name: String, sourcePath: String, sha: String, error: String) = Skill(
        name = name,
        description = "",
        body = "",
        sourcePath = sourcePath,
        sha256 = sha,
        isValid = false,
        error = error,
    )
}
