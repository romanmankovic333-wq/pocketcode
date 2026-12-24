package dev.pocketcode.app.ui.sessions

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.pocketcode.app.data.ChatRepository
import dev.pocketcode.app.data.ProviderRepository
import dev.pocketcode.app.data.db.SessionEntity
import dev.pocketcode.app.data.settings.AppSettings
import dev.pocketcode.app.data.settings.SettingsStore
import dev.pocketcode.app.ui.hasFileAccess
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SessionRow(
    val id: String,
    val title: String,
    val folderName: String,
    val updatedAt: Long,
)

data class SessionsUiState(
    val sessions: List<SessionRow> = emptyList(),
    val hasProvider: Boolean = false,
    val hasFileAccess: Boolean = false,
    val showAccessCard: Boolean = false,
    val navigateToFolder: Boolean = false,
    val navigateToNewProvider: Boolean = false,
    val createdSessionId: String? = null,
    val deleteCandidate: SessionRow? = null,
    val error: String? = null,
)

private data class SessionsBase(
    val sessions: List<SessionEntity>,
    val hasProvider: Boolean,
    val settings: AppSettings,
    val access: Boolean,
)

private data class SessionsTransient(
    val showAccessCard: Boolean = false,
    val navigateToFolder: Boolean = false,
    val navigateToNewProvider: Boolean = false,
    val createdSessionId: String? = null,
    val deleteCandidate: SessionRow? = null,
    val error: String? = null,
)

class SessionsViewModel(
    private val appContext: Context,
    private val chatRepository: ChatRepository,
    private val providerRepository: ProviderRepository,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    private val accessFlow = MutableStateFlow(hasFileAccess(appContext))
    private val transient = MutableStateFlow(SessionsTransient())

    private val baseFlow = combine(
        chatRepository.observeSessions(),
        providerRepository.observeAll(),
        settingsStore.settings,
        accessFlow,
    ) { sessions, providers, settings, access ->
        SessionsBase(sessions, providers.isNotEmpty(), settings, access)
    }

    val uiState: StateFlow<SessionsUiState> = combine(baseFlow, transient) { base, t ->
        SessionsUiState(
            sessions = base.sessions.map { it.toRow() },
            hasProvider = base.hasProvider,
            hasFileAccess = base.access,
            showAccessCard = t.showAccessCard && !base.access,
            navigateToFolder = t.navigateToFolder,
            navigateToNewProvider = t.navigateToNewProvider,
            createdSessionId = t.createdSessionId,
            deleteCandidate = t.deleteCandidate,
            error = t.error,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        SessionsUiState(hasFileAccess = accessFlow.value),
    )

    private fun SessionEntity.toRow() = SessionRow(
        id = id,
        title = title,
        folderName = File(workspacePath).name.ifBlank { workspacePath },
        updatedAt = updatedAt,
    )

    fun refreshAccess() {
        accessFlow.value = hasFileAccess(appContext)
    }

    fun onNewChat() {
        val current = uiState.value
        when {
            !current.hasProvider -> transient.update { it.copy(navigateToNewProvider = true) }
            !current.hasFileAccess -> transient.update { it.copy(showAccessCard = true) }
            else -> transient.update { it.copy(navigateToFolder = true, showAccessCard = false) }
        }
    }

    fun consumeNavigateToFolder() {
        transient.update { it.copy(navigateToFolder = false) }
    }

    fun consumeNavigateToNewProvider() {
        transient.update { it.copy(navigateToNewProvider = false) }
    }

    fun consumeCreatedSession() {
        transient.update { it.copy(createdSessionId = null) }
    }

    fun onFolderSelected(path: String) {
        viewModelScope.launch {
            try {
                val providerId = settingsStore.settings.first().activeProviderId
                val id = chatRepository.createSession(path, providerId)
                transient.update { it.copy(createdSessionId = id) }
            } catch (e: Exception) {
                transient.update { it.copy(error = e.message ?: "Не удалось создать чат") }
            }
        }
    }

    fun requestDelete(row: SessionRow) {
        transient.update { it.copy(deleteCandidate = row) }
    }

    fun cancelDelete() {
        transient.update { it.copy(deleteCandidate = null) }
    }

    fun confirmDelete() {
        val row = transient.value.deleteCandidate ?: return
        transient.update { it.copy(deleteCandidate = null) }
        viewModelScope.launch {
            chatRepository.deleteSession(row.id)
        }
    }

    fun clearError() {
        transient.update { it.copy(error = null) }
    }
}
