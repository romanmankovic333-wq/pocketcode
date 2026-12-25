package dev.pocketcode.app.ui.plugins

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.pocketcode.app.data.ChatRepository
import dev.pocketcode.app.data.mcp.McpManager
import dev.pocketcode.app.data.plugins.PluginPreview
import dev.pocketcode.app.data.plugins.PluginRecord
import dev.pocketcode.app.data.plugins.PluginRepository
import dev.pocketcode.app.data.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PluginsUiState(
    val installed: List<PluginRecord> = emptyList(),
    val pending: List<PluginPreview> = emptyList(),
    val deleting: PluginRecord? = null,
    val notice: String? = null,
    val error: String? = null,
    val loading: Boolean = true,
)

class PluginsViewModel(
    private val settingsStore: SettingsStore,
    private val chatRepository: ChatRepository,
    private val repository: PluginRepository,
    private val mcpManager: McpManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PluginsUiState())
    val uiState: StateFlow<PluginsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeInstalled().collect { installed ->
                _uiState.update { it.copy(installed = installed, loading = false) }
            }
        }
    }

    fun importFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(error = null, notice = "Чтение плагина…") }
            try {
                val preview = repository.parseUri(uri)
                _uiState.update { it.copy(pending = listOf(preview), notice = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message ?: "Не удалось прочитать плагин", notice = null) }
            }
        }
    }

    fun importFromWorkspace() {
        viewModelScope.launch {
            _uiState.update { it.copy(error = null, notice = "Поиск плагинов в рабочей папке…") }
            try {
                val last = settingsStore.settings.first().lastWorkspace
                val paths = (chatRepository.workspacePaths() + last).distinct().filter { it.isNotBlank() }
                val previews = mutableListOf<PluginPreview>()
                for (path in paths) {
                    previews.addAll(runCatching { repository.loadFromWorkspace(path) }.getOrDefault(emptyList()))
                }
                if (previews.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            pending = emptyList(),
                            notice = "В рабочей папке нет плагинов (.pocketcode/plugins/<имя>/plugin.json)",
                            error = null,
                        )
                    }
                } else {
                    _uiState.update { it.copy(pending = previews, notice = null, error = null) }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message ?: "Ошибка поиска плагинов", notice = null) }
            }
        }
    }

    fun confirmInstall() {
        val pending = _uiState.value.pending
        if (pending.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(notice = "Установка плагинов…", error = null) }
            val installedNames = mutableListOf<String>()
            try {
                for (preview in pending) {
                    val record = repository.install(preview)
                    installedNames.add(record.name)
                }
                _uiState.update {
                    it.copy(
                        pending = emptyList(),
                        notice = "Установлено плагинов: ${installedNames.size} (${installedNames.joinToString(", ")})",
                        error = null,
                    )
                }
                runCatching { mcpManager.refresh() }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        pending = emptyList(),
                        error = e.message ?: "Не удалось установить плагин",
                        notice = if (installedNames.isEmpty()) null else "Установлено: ${installedNames.joinToString(", ")}",
                    )
                }
                if (installedNames.isNotEmpty()) runCatching { mcpManager.refresh() }
            }
        }
    }

    fun cancelPending() {
        _uiState.update { it.copy(pending = emptyList(), notice = null) }
    }

    fun requestDelete(record: PluginRecord) {
        _uiState.update { it.copy(deleting = record) }
    }

    fun cancelDelete() {
        _uiState.update { it.copy(deleting = null) }
    }

    fun confirmDelete() {
        val record = _uiState.value.deleting ?: return
        viewModelScope.launch {
            try {
                repository.delete(record)
                _uiState.update {
                    it.copy(deleting = null, notice = "Плагин «${record.name}» удалён вместе со скиллами и MCP-серверами")
                }
                runCatching { mcpManager.refresh() }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(deleting = null, error = e.message ?: "Не удалось удалить плагин")
                }
            }
        }
    }

    fun clearStatus() {
        _uiState.update { it.copy(notice = null, error = null) }
    }
}
