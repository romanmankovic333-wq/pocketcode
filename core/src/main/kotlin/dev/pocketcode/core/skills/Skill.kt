package dev.pocketcode.core.skills

data class Skill(
    val name: String,
    val description: String,
    val body: String,
    val sourcePath: String,
    val sha256: String,
    val isValid: Boolean = true,
    val error: String? = null,
)
