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
            files = listOf("SKILL.md"),
        )
    }

    fun sha256(content: String): String = hex(MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8)))

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { byte -> "%02x".format(byte) }

    private fun field(header: List<String>, key: String): String? {
        val index = header.indexOfFirst { line ->
            line.isNotEmpty() && !line[0].isWhitespace() && line.startsWith("$key:")
        }
        if (index < 0) return null
        val raw = header[index].substringAfter(':').trim()
        val continuation = mutableListOf<String>()
        var i = index + 1
        while (i < header.size) {
            val line = header[i]
            if (line.isNotBlank() && !line[0].isWhitespace()) break
            continuation.add(line)
            i++
        }
        val marker = raw.takeIf { it in BLOCK_MARKERS }
        if (marker != null) {
            val lines = continuation.map { it.trim() }.dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() }
            return if (marker.startsWith("|")) {
                lines.joinToString("\n")
            } else {
                lines.filter { it.isNotEmpty() }.joinToString(" ")
            }
        }
        if (raw.isNotEmpty()) return raw.trim('"', '\'')
        val fromContinuation = continuation.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
        return fromContinuation.takeIf { it.isNotBlank() }?.trim('"', '\'')
    }

    private fun invalid(name: String, sourcePath: String, sha: String, error: String) = Skill(
        name = name,
        description = "",
        body = "",
        sourcePath = sourcePath,
        sha256 = sha,
        isValid = false,
        error = error,
        files = listOf("SKILL.md"),
    )

    private val BLOCK_MARKERS = setOf(">", ">-", ">+", "|", "|-", "|+")
}
