package dev.pocketcode.app.ui.mcp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.pocketcode.app.R
import dev.pocketcode.app.data.mcp.McpManager
import dev.pocketcode.app.data.mcp.McpRepository
import dev.pocketcode.app.data.mcp.McpServerStatus
import dev.pocketcode.app.data.mcp.McpServerUi
import dev.pocketcode.core.mcp.McpTransport
import dev.pocketcode.core.tools.ToolRisk
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class McpEditState(
    val id: String,
    val isNew: Boolean,
    val name: String = "",
    val url: String = "",
    val authHeader: String = "Authorization",
    val tokenInput: String? = "",
    val hasToken: Boolean = false,
    val enabled: Boolean = true,
    val timeoutSeconds: Int = 30,
    val risk: ToolRisk = ToolRisk.WRITE,
    val transport: McpTransport = McpTransport.HTTP_SSE,
    val command: String = "",
    val error: String? = null,
)

data class McpUiState(
    val servers: List<McpServerUi> = emptyList(),
    val statuses: Map<String, McpServerStatus> = emptyMap(),
    val editing: McpEditState? = null,
    val notice: String? = null,
    val error: String? = null,
)

class McpViewModel(
    private val repository: McpRepository,
    private val manager: McpManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(McpUiState())
    val uiState: StateFlow<McpUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeAll().collect { servers ->
                _uiState.update { it.copy(servers = servers) }
            }
        }
        viewModelScope.launch {
            manager.statuses.collect { statuses ->
                _uiState.update { it.copy(statuses = statuses) }
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            manager.refresh()
        }
    }

    fun startAdd() {
        _uiState.update {
            it.copy(
                editing = McpEditState(
                    id = UUID.randomUUID().toString(),
                    isNew = true,
                    tokenInput = "",
                ),
                error = null,
            )
        }
    }

    fun startEdit(server: McpServerUi) {
        _uiState.update {
            it.copy(
                editing = McpEditState(
                    id = server.id,
                    isNew = false,
                    name = server.name,
                    url = server.url,
                    authHeader = server.authHeader ?: "Authorization",
                    tokenInput = null,
                    hasToken = server.hasToken,
                    enabled = server.enabled,
                    timeoutSeconds = server.timeoutSeconds,
                    risk = server.risk,
                    transport = server.transport,
                    command = server.command.orEmpty(),
                ),
                error = null,
            )
        }
    }

    fun updateEditing(transform: (McpEditState) -> McpEditState) {
        _uiState.update { state -> state.copy(editing = state.editing?.let(transform)) }
    }

    fun cancelEdit() {
        _uiState.update { it.copy(editing = null) }
    }

    fun saveEditing() {
        val edit = _uiState.value.editing ?: return
        viewModelScope.launch {
            try {
                repository.save(
                    id = edit.id,
                    name = edit.name,
                    url = edit.url,
                    authHeader = edit.authHeader,
                    tokenInput = edit.tokenInput,
                    enabled = edit.enabled,
                    timeoutSeconds = edit.timeoutSeconds,
                    risk = edit.risk,
                    transport = edit.transport,
                    command = edit.command,
                )
                _uiState.update {
                    it.copy(editing = null, notice = "MCP-сервер сохранён", error = null)
                }
                manager.refresh()
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        editing = state.editing?.copy(error = e.message ?: "Не удалось сохранить сервер"),
                    )
                }
            }
        }
    }

    fun toggle(server: McpServerUi, enabled: Boolean) {
        viewModelScope.launch {
            repository.setEnabled(server.id, enabled)
            manager.refresh()
        }
    }

    fun test(server: McpServerUi) {
        viewModelScope.launch {
            _uiState.update { it.copy(notice = "Проверка подключения «${server.name}»…", error = null) }
            val result = manager.testConnection(server.id)
            _uiState.update {
                it.copy(
                    notice = result.error?.let { error -> "Ошибка: $error" }
                        ?: "Подключено, инструментов: ${result.tools.size}",
                )
            }
        }
    }

    fun delete(server: McpServerUi) {
        viewModelScope.launch {
            repository.delete(server.id)
            _uiState.update { it.copy(notice = "Сервер «${server.name}» удалён", error = null) }
            manager.refresh()
        }
    }

    fun clearNotice() {
        _uiState.update { it.copy(notice = null, error = null) }
    }
}
