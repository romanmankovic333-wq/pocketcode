package dev.pocketcode.core.agent

import dev.pocketcode.core.skills.Skill
import java.io.File
import java.io.IOException

fun buildSystemPrompt(workspace: File, date: String, skills: List<Skill> = emptyList()): String {
    val base = """
        You are PocketCode, an autonomous coding agent running inside an Android app on the user's phone.
        Workspace: ${workspace.absolutePath}. All file tools are limited to it. Paths are relative to it.
        Work until the task is solved. Read a file before editing it. Prefer edit_file over write_file for existing files.
        For tasks with three or more steps keep a plan with todo_write; exactly one item in progress.
        Call several read-only tools in one turn when they do not depend on each other.
        The shell is Android /system/bin/sh with toybox. git, python, node, gradle and package managers are NOT available, and binaries
        from the workspace cannot be executed. Never claim that you built or ran something you could not run.
        If a tool returns an error, read it and change your approach; do not repeat the same call.
        Reply in the user's language. Be brief: say what changed and what the user should check.
        Today: $date.
    """.trimIndent()

    val withSkills = base + skillsBlock(skills)

    val agentsFile = File(workspace, "AGENTS.md")
    if (!agentsFile.isFile) return withSkills
    val instructions = try {
        agentsFile.readText(Charsets.UTF_8)
    } catch (e: IOException) {
        return withSkills
    }
    return withSkills + "\n\nProject instructions (AGENTS.md):\n" + instructions.take(20000)
}

private fun skillsBlock(skills: List<Skill>): String {
    val valid = skills.filter { it.isValid }
    if (valid.isEmpty()) return ""
    val builder = StringBuilder()
    builder.append("\n\nAvailable skills (call use_skill with the skill name to load full instructions before using it):")
    var used = 0
    for (skill in valid) {
        val description = skill.description.replace(Regex("\\s+"), " ").trim().take(200)
        val line = "\n- ${skill.name}: $description"
        if (used + line.length > SKILLS_LIMIT) break
        builder.append(line)
        used += line.length
    }
    return builder.toString()
}

private const val SKILLS_LIMIT = 4000
