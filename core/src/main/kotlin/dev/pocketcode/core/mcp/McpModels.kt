package dev.pocketcode.core.mcp

import dev.pocketcode.core.tools.ToolRisk
import kotlinx.serialization.json.JsonObject

enum class McpTransport { HTTP_SSE, STDIO }

data class McpServerConfig(
    val id: String,
    val name: String,
    val url: String,
    val transport: McpTransport = McpTransport.HTTP_SSE,
    val authHeader: String? = null,
    /** Расшифрованный токен только в памяти; в БД хранится зашифрованным. */
    val authToken: String? = null,
    val enabled: Boolean = true,
    val timeoutSeconds: Int = 30,
    val risk: ToolRisk = ToolRisk.WRITE,
    /** Для STDIO: команда запуска сервера в Termux. */
    val command: String? = null,
)

data class McpToolInfo(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
)

data class McpCallResult(
    val output: String,
    val isError: Boolean = false,
)

class McpException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface McpClient {
    suspend fun initialize()
    suspend fun listTools(): List<McpToolInfo>
    suspend fun callTool(name: String, arguments: JsonObject): McpCallResult
    suspend fun close() {
        // Соединения HTTP-клиента освобождаются сборщиком мусора; явный close не обязателен.
    }
}
