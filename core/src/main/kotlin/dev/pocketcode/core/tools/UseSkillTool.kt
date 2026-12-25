package dev.pocketcode.core.tools

import dev.pocketcode.core.skills.Skill
import java.io.File
import kotlinx.serialization.json.JsonObject

class UseSkillTool(private val available: suspend (File) -> List<Skill>) : Tool {
    override val spec = ToolSpec(
        name = "use_skill",
        description = "Load the full instructions of an available skill by name. Call it before applying a skill listed in the system prompt.",
        parameters = objectSchema(
            listOf("name" to stringSchema("Skill name from the Available skills list.")),
            required = listOf("name"),
        ),
    )

    override val readOnly = true

    override val risk = ToolRisk.READ_ONLY

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val name = args.requiredString("name")
        val skills = available(context.workspace).filter { it.isValid }
        val skill = skills.firstOrNull { it.name == name }
            ?: return ToolResult(
                output = "Скилл недоступен: $name. Доступные: ${skills.joinToString(", ") { it.name }}",
                isError = true,
            )
        val body = skill.body.take(MAX_CHARS)
        val extras = skill.files.filter { it != "SKILL.md" }
        val output = if (extras.isEmpty()) {
            body
        } else {
            body + "\n\nФайлы скилла (читать через read_skill_file, запускать через run_skill_script): " +
                extras.joinToString(", ")
        }
        return ToolResult(output)
    }

    companion object {
        const val MAX_CHARS = 20_000
    }
}
