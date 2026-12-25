package dev.pocketcode.app.ui.skills

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.pocketcode.app.data.ChatRepository
import dev.pocketcode.app.data.settings.SettingsStore
import dev.pocketcode.app.data.skills.ImportOutcome
import dev.pocketcode.app.data.skills.SkillRepository
import dev.pocketcode.app.data.skills.SkillRow
import dev.pocketcode.core.skills.ImportedSkill
import dev.pocketcode.core.skills.Skill
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SkillsUiState(
    val rows: List<SkillRow> = emptyList(),
    val found: List<Skill> = emptyList(),
    val scanning: Boolean = false,
    val loading: Boolean = true,
    val bundled: List<String> = emptyList(),
    val pendingArchive: List<ImportedSkill>? = null,
    val notice: String? = null,
    val error: String? = null,
)

class SkillsViewModel(
    private val settingsStore: SettingsStore,
    private val skillRepository: SkillRepository,
    private val chatRepository: ChatRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SkillsUiState())
    val uiState: StateFlow<SkillsUiState> = _uiState.asStateFlow()

    init {
        refresh()
        loadBundled()
    }

    private suspend fun workspacePaths(): List<String> {
        val last = settingsStore.settings.first().lastWorkspace
        return (chatRepository.workspacePaths() + last).distinct()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            try {
                val rows = skillRepository.listSkills(workspacePaths())
                _uiState.update { it.copy(rows = rows, loading = false) }
            } catch (e: Exception) {
                _uiState.update { it.copy(loading = false, error = e.message ?: "Не удалось загрузить скиллы") }
            }
        }
    }

    private fun loadBundled() {
        viewModelScope.launch {
            val names = skillRepository.bundledNames()
            _uiState.update { it.copy(bundled = names) }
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
            val imported = runCatching {
                val last = settingsStore.settings.first().lastWorkspace
                skillRepository.importFromWorkspace(last)
            }.getOrDefault(0)
            val notice = if (imported > 0) {
                "Импортировано скиллов: $imported. Новые скиллы требуют доверия."
            } else {
                "В рабочей папке нет скиллов (.pocketcode/skills/<имя>/SKILL.md)"
            }
            reload(notice = notice)
        }
    }

    fun importText(content: String) {
        viewModelScope.launch {
            try {
                val result = skillRepository.importText(content)
                reload(notice = "Скилл «${result.name}» сохранён. Проверьте файлы и нажмите «Доверять».")
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message ?: "Не удалось импортировать скилл", notice = null) }
            }
        }
    }

    fun importFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(error = null, notice = "Чтение файла…") }
            try {
                when (val outcome = skillRepository.parseUri(uri)) {
                    is ImportOutcome.Text -> reload(
                        notice = "Скилл «${outcome.name}» сохранён. Проверьте файлы и нажмите «Доверять».",
                    )
                    is ImportOutcome.Archive -> _uiState.update {
                        it.copy(pendingArchive = outcome.skills, notice = null)
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message ?: "Не удалось прочитать файл", notice = null) }
            }
        }
    }

    fun scanDevice() {
        viewModelScope.launch {
            _uiState.update { it.copy(scanning = true, error = null, notice = "Поиск скиллов на устройстве…") }
            try {
                val found = skillRepository.findOnDevice()
                _uiState.update {
                    it.copy(
                        found = found,
                        scanning = false,
                        notice = if (found.isEmpty()) "Скиллы на устройстве не найдены" else "Найдено файлов SKILL.md: ${found.size}",
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(scanning = false, notice = null, error = e.message ?: "Ошибка поиска") }
            }
        }
    }

    fun importFound(skill: Skill) {
        viewModelScope.launch {
            val ok = skillRepository.importFound(skill)
            if (ok) {
                _uiState.update { state -> state.copy(found = state.found - skill) }
                reload(notice = "Скилл «${skill.name}» импортирован. Проверьте файлы и нажмите «Доверять».")
            } else {
                _uiState.update { it.copy(error = "Не удалось импортировать «${skill.name}»", notice = null) }
            }
        }
    }

    fun importAllFound() {
        viewModelScope.launch {
            var imported = 0
            for (skill in _uiState.value.found) {
                if (skillRepository.importFound(skill)) imported++
            }
            _uiState.update { it.copy(found = emptyList()) }
            reload(notice = "Импортировано скиллов: $imported. Нажмите «Доверять» после проверки файлов.")
        }
    }

    fun confirmArchive() {
        val pending = _uiState.value.pendingArchive ?: return
        viewModelScope.launch {
            val saved = skillRepository.saveImportedSkills(pending)
            _uiState.update { it.copy(pendingArchive = null) }
            reload(notice = "Сохранено скиллов: $saved. Проверьте файлы и нажмите «Доверять».")
        }
    }

    fun cancelArchive() {
        _uiState.update { it.copy(pendingArchive = null) }
    }

    fun installBundled(name: String) {
        viewModelScope.launch {
            val ok = skillRepository.installBundled(name)
            if (ok) {
                reload(notice = "Скилл «$name» установлен из библиотеки и доверен")
            } else {
                _uiState.update { it.copy(error = "Не удалось установить «$name»", notice = null) }
            }
        }
    }

    fun clearNotice() {
        _uiState.update { it.copy(notice = null, error = null) }
    }

    private suspend fun reload(notice: String? = null) {
        try {
            val rows = skillRepository.listSkills(workspacePaths())
            _uiState.update { it.copy(rows = rows, loading = false, notice = notice, error = null) }
        } catch (e: Exception) {
            _uiState.update { it.copy(loading = false, error = e.message ?: "Ошибка чтения скиллов") }
        }
    }
}
