package dev.pocketcode.app.data.mcp

import dev.pocketcode.app.service.TermuxBridge
import dev.pocketcode.core.mcp.HttpMcpClient
import dev.pocketcode.core.mcp.McpClient
import dev.pocketcode.core.mcp.McpToolAdapter
import dev.pocketcode.core.mcp.McpToolInfo
import dev.pocketcode.core.mcp.McpTransport
import dev.pocketcode.core.tools.Tool
import dev.pocketcode.core.tools.ToolRegistry
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient

data class McpServerStatus(
    val loading: Boolean = false,
    val tools: List<McpToolInfo> = emptyList(),
    val error: String? = null,
)

class McpManager(
    private val repository: McpRepository,
    private val okHttpClient: OkHttpClient,
    private val registry: ToolRegistry,
    private val termuxBridge: TermuxBridge,
    private val bridgeDir: File,
) {
    private val mutex = Mutex()
    private val clients = ConcurrentHashMap<String, McpClient>()
    private val _statuses = MutableStateFlow<Map<String, McpServerStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, McpServerStatus>> = _statuses.asStateFlow()

    suspend fun refresh() {
        mutex.withLock {
            closeAll()
            val configs = repository.loadEnabledConfigs().filter { it.enabled }
            val enabledIds = configs.map { it.id }.toSet()
            _statuses.update { current -> current.filterKeys { it in enabledIds } }
            val adapters = mutableListOf<Tool>()
            for (config in configs) {
                _statuses.update { it + (config.id to McpServerStatus(loading = true)) }
                val client = createClient(config)
                try {
                    client.initialize()
                    val tools = client.listTools()
                    clients[config.id] = client
                    adapters += tools.map { info ->
                        McpToolAdapter(config.name, info, client, config.risk)
                    }
                    _statuses.update { it + (config.id to McpServerStatus(tools = tools)) }
                } catch (e: Exception) {
                    client.close()
                    _statuses.update {
                        it + (config.id to McpServerStatus(error = e.message ?: "Ошибка подключения"))
                    }
                }
            }
            registry.replaceDynamic(adapters)
        }
    }

    suspend fun testConnection(id: String): McpServerStatus {
        val config = repository.loadConfig(id)
            ?: return McpServerStatus(error = "Сервер не найден")
        val status = mutex.withLock {
            _statuses.update { it + (id to McpServerStatus(loading = true)) }
            val client = createClient(config)
            val result = try {
                client.initialize()
                val tools = client.listTools()
                McpServerStatus(tools = tools)
            } catch (e: Exception) {
                McpServerStatus(error = e.message ?: "Ошибка подключения")
            } finally {
                client.close()
            }
            _statuses.update { it + (id to result) }
            result
        }
        return status
    }

    private fun createClient(config: dev.pocketcode.core.mcp.McpServerConfig): McpClient =
        if (config.transport == McpTransport.STDIO) {
            StdioMcpClient(config, termuxBridge, bridgeDir)
        } else {
            HttpMcpClient(config, okHttpClient)
        }

    private suspend fun closeAll() {
        clients.values.forEach { client -> runCatching { client.close() } }
        clients.clear()
    }
}
