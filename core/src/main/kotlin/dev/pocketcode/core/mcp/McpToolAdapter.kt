package dev.pocketcode.core.mcp

import dev.pocketcode.core.tools.Tool
import dev.pocketcode.core.tools.ToolContext
import dev.pocketcode.core.tools.ToolResult
import dev.pocketcode.core.tools.ToolRisk
import dev.pocketcode.core.tools.ToolSpec
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.JsonObject

class McpToolAdapter(
    serverName: String,
    private val info: McpToolInfo,
    private val client: McpClient,
    risk: ToolRisk = ToolRisk.WRITE,
) : Tool {
    val serverToolName: String = info.name

    override val spec = ToolSpec(
        name = toolName(serverName, info.name),
        description = info.description.ifBlank { "MCP tool ${info.name} ($serverName)" },
        parameters = info.inputSchema,
    )

    override val readOnly = false

    override val risk: ToolRisk = sanitizeRisk(risk)

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        return try {
            val result = client.callTool(info.name, args)
            ToolResult(limitOutput(result.output), isError = result.isError)
        } catch (e: CancellationException) {
            throw e
        } catch (e: McpException) {
            ToolResult("Ошибка MCP ${spec.name}: ${e.message ?: "ошибка"}", isError = true)
        } catch (e: Exception) {
            ToolResult("Ошибка MCP ${spec.name}: ${e.message ?: e.javaClass.simpleName}", isError = true)
        }
    }

    companion object {
        const val OUTPUT_LIMIT = 30_000

        fun toolName(serverName: String, toolName: String): String {
            val server = serverName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "server" }
            val tool = toolName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "tool" }
            return "mcp__${server}__${tool}"
        }

        fun sanitizeRisk(risk: ToolRisk): ToolRisk =
            if (risk == ToolRisk.READ_ONLY) ToolRisk.WRITE else risk

        fun limitOutput(output: String): String =
            if (output.length <= OUTPUT_LIMIT) {
                output
            } else {
                output.take(OUTPUT_LIMIT) + "\n[... вывод обрезан ...]"
            }
    }
}
