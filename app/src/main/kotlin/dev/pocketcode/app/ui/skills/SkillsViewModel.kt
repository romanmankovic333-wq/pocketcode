package dev.pocketcode.app.ui.skills

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.pocketcode.app.data.settings.SettingsStore
import dev.pocketcode.app.data.skills.SkillRepository
import dev.pocketcode.app.data.skills.SkillRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SkillsUiState(
    val rows: List<SkillRow> = emptyList(),
    val loading: Boolean = true,
    val notice: String? = null,
    val error: String? = null,
)

class SkillsViewModel(
    private val settingsStore: SettingsStore,
    private val skillRepository: SkillRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SkillsUiState())
    val uiState: StateFlow<SkillsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    private suspend fun workspacePath(): String = settingsStore.settings.first().lastWorkspace

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            try {
                val rows = skillRepository.listSkills(workspacePath())
                _uiState.update { it.copy(rows = rows, loading = false) }
            } catch (e: Exception) {
                _uiState.update { it.copy(loading = false, error = e.message ?: "Не удалось загрузить скиллы") }
            }
        }
    }

    fun setEnabled(row: SkillRow, enabled: Boolean) {
        viewModelScope.launch {
            skillRepository.setEnabled(row.skill, enabled)
            reload()
        }
    }

    fun trust(row: SkillRow) {
        viewModelScope.launch {
            skillRepository.trust(row.skill)
            reload(notice = "Скилл «${row.skill.name}» доверен и включён")
        }
    }

    fun delete(row: SkillRow) {
        viewModelScope.launch {
            skillRepository.delete(row.skill)
            reload(notice = "Скилл «${row.skill.name}» удалён")
        }
    }

    fun importFromWorkspace() {
        viewModelScope.launch {
            val imported = skillRepository.importFromWorkspace(workspacePath())
            val notice = if (imported > 0) {
                "Импортировано скиллов: $imported. Новые скиллы требуют доверия."
            } else {
                "В рабочей папке нет скиллов (.pocketcode/skills/<имя>/SKILL.md)"
            }
            reload(notice = notice)
        }
    }

    fun clearNotice() {
        _uiState.update { it.copy(notice = null, error = null) }
    }

    private suspend fun reload(notice: String? = null) {
        try {
            val rows = skillRepository.listSkills(workspacePath())
            _uiState.update { it.copy(rows = rows, loading = false, notice = notice, error = null) }
        } catch (e: Exception) {
            _uiState.update { it.copy(loading = false, error = e.message ?: "Ошибка чтения скиллов") }
        }
    }
}
