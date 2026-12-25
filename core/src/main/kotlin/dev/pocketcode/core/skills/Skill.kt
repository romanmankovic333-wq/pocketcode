package dev.pocketcode.core.skills

data class Skill(
    val name: String,
    val description: String,
    val body: String,
    val sourcePath: String,
    val sha256: String,
    val isValid: Boolean = true,
    val error: String? = null,
    /** Относительные пути всех файлов папки скилла, включая SKILL.md. */
    val files: List<String> = emptyList(),
)
