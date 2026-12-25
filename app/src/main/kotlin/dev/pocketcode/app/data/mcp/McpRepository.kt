package dev.pocketcode.app.data.mcp

import dev.pocketcode.app.data.db.McpDao
import dev.pocketcode.app.data.db.McpServerEntity
import dev.pocketcode.app.data.settings.KeyCipher
import dev.pocketcode.core.mcp.McpServerConfig
import dev.pocketcode.core.mcp.McpTransport
import dev.pocketcode.core.tools.ToolRisk
import java.net.URI
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class McpServerUi(
    val id: String,
    val name: String,
    val url: String,
    val authHeader: String?,
    val hasToken: Boolean,
    val enabled: Boolean,
    val timeoutSeconds: Int,
    val risk: ToolRisk,
    val transport: McpTransport = McpTransport.HTTP_SSE,
    val command: String? = null,
)

class McpRepository(
    private val dao: McpDao,
    private val keyCipher: KeyCipher,
) {
    fun observeAll(): Flow<List<McpServerUi>> =
        dao.observeAll().map { list -> list.map { it.toUi() } }

    suspend fun loadEnabledConfigs(): List<McpServerConfig> =
        dao.getAll().filter { it.enabled }.map { it.toConfig() }

    suspend fun loadConfig(id: String): McpServerConfig? {
        val entity = dao.get(id) ?: return null
        return entity.toConfig()
    }

    suspend fun save(
        id: String,
        name: String,
        url: String,
        authHeader: String?,
        tokenInput: String?,
        enabled: Boolean,
        timeoutSeconds: Int,
        risk: ToolRisk,
        transport: McpTransport = McpTransport.HTTP_SSE,
        command: String? = null,
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) throw IllegalArgumentException("Укажите название сервера")
        val cleanCommand = if (transport == McpTransport.STDIO) {
            command?.replace(Regex("\\s*\\r?\\n\\s*"), " ")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: throw IllegalArgumentException("Укажите команду запуска сервера в Termux")
        } else {
            null
        }
        val cleanUrl = if (transport == McpTransport.STDIO) "" else validateUrl(url)
        val existing = dao.get(id)
        val encrypted = when (tokenInput) {
            null -> existing?.tokenEncrypted
            "" -> null
            else -> keyCipher.encrypt(tokenInput.trim())
        }
        val safeRisk = if (risk == ToolRisk.SHELL) ToolRisk.SHELL else ToolRisk.WRITE
        dao.upsert(
            McpServerEntity(
                id = id,
                name = cleanName,
                url = cleanUrl,
                transport = transport.name,
                authHeader = if (transport == McpTransport.STDIO) {
                    null
                } else {
                    authHeader?.trim()?.takeIf { it.isNotEmpty() }
                },
                tokenEncrypted = if (transport == McpTransport.STDIO) null else encrypted,
                enabled = enabled,
                timeoutSeconds = timeoutSeconds.coerceIn(5, 300),
                risk = safeRisk.name,
                command = cleanCommand,
            ),
        )
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        dao.setEnabled(id, enabled)
    }

    suspend fun delete(id: String) {
        dao.delete(id)
    }

    private fun McpServerEntity.toUi(): McpServerUi = McpServerUi(
        id = id,
        name = name,
        url = url,
        authHeader = authHeader,
        hasToken = !tokenEncrypted.isNullOrEmpty(),
        enabled = enabled,
        timeoutSeconds = timeoutSeconds,
        risk = runCatching { ToolRisk.valueOf(risk) }.getOrDefault(ToolRisk.WRITE).let {
            if (it == ToolRisk.SHELL) ToolRisk.SHELL else ToolRisk.WRITE
        },
        transport = runCatching { McpTransport.valueOf(transport) }.getOrDefault(McpTransport.HTTP_SSE),
        command = command,
    )

    private fun McpServerEntity.toConfig(): McpServerConfig = McpServerConfig(
        id = id,
        name = name,
        url = url,
        transport = runCatching { McpTransport.valueOf(transport) }.getOrDefault(McpTransport.HTTP_SSE),
        authHeader = authHeader,
        authToken = tokenEncrypted?.takeIf { it.isNotEmpty() }?.let { keyCipher.decrypt(it) },
        enabled = enabled,
        timeoutSeconds = timeoutSeconds,
        risk = runCatching { ToolRisk.valueOf(risk) }.getOrDefault(ToolRisk.WRITE).let {
            if (it == ToolRisk.SHELL) ToolRisk.SHELL else ToolRisk.WRITE
        },
        command = command,
    )

    private fun validateUrl(raw: String): String {
        val url = raw.trim().trimEnd('/')
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            throw IllegalArgumentException("Некорректный URL MCP-сервера")
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") {
            throw IllegalArgumentException("URL должен начинаться с https:// или http://")
        }
        if (uri.host.isNullOrBlank()) throw IllegalArgumentException("В URL не указан домен")
        if (scheme == "http") {
            val host = uri.host.lowercase()
            if (host != "localhost" && host != "127.0.0.1") {
                throw IllegalArgumentException("HTTP разрешён только для localhost и 127.0.0.1. Используйте https://")
            }
        }
        return url
    }
}
