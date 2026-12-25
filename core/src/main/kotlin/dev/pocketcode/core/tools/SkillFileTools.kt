package dev.pocketcode.core.tools

import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

fun interface SkillFileReadAccess {
    suspend fun read(workspace: File, skillName: String, relativePath: String): ToolResult
}

fun interface SkillScriptRunAccess {
    suspend fun run(workspace: File, skillName: String, relativePath: String, args: List<String>): ToolResult
}

class ReadSkillFileTool(private val access: SkillFileReadAccess) : Tool {
    override val spec = ToolSpec(
        name = "read_skill_file",
        description = "Read a text file bundled with an available skill (references, scripts, templates). Path is relative to the skill folder.",
        parameters = objectSchema(
            listOf(
                "skill" to stringSchema("Skill name."),
                "path" to stringSchema("File path inside the skill folder, for example references/guide.md."),
            ),
            required = listOf("skill", "path"),
        ),
    )

    override val readOnly = true

    override val risk = ToolRisk.READ_ONLY

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val skill = args.requiredString("skill")
        val path = args.requiredString("path")
        return access.read(context.workspace, skill, path)
    }
}

class RunSkillScriptTool(private val access: SkillScriptRunAccess) : Tool {
    override val spec = ToolSpec(
        name = "run_skill_script",
        description = "Run a shell script bundled with an available skill (.sh). Python/JS scripts require the Termux bridge. Always requires manual approval.",
        parameters = objectSchema(
            listOf(
                "skill" to stringSchema("Skill name."),
                "path" to stringSchema("Script path inside the skill folder, for example scripts/run.sh."),
                "args" to buildJsonObject {
                    put("type", "array")
                    put("description", "Arguments passed to the script.")
                    putJsonObject("items") { put("type", "string") }
                },
            ),
            required = listOf("skill", "path"),
        ),
    )

    override val readOnly = false

    override val risk = ToolRisk.TERMUX_ADMIN

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val skill = args.requiredString("skill")
        val path = args.requiredString("path")
        val rawArgs = args["args"]
        val scriptArgs = when {
            rawArgs == null || rawArgs is JsonNull -> emptyList()
            rawArgs is JsonArray -> rawArgs.map { element ->
                val primitive = element as? JsonPrimitive
                if (primitive == null || !primitive.isString) {
                    throw ToolArgumentException("Параметр args должен быть массивом строк")
                }
                primitive.content
            }
            else -> throw ToolArgumentException("Параметр args должен быть массивом строк")
        }
        return access.run(context.workspace, skill, path, scriptArgs)
    }
}
