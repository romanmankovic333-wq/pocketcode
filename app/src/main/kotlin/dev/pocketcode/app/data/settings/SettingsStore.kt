package dev.pocketcode.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.pocketcode.core.model.ApprovalMode
import dev.pocketcode.core.tools.ToolRisk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class AppSettings(
    val activeProviderId: String? = null,
    val approvalMode: ApprovalMode = ApprovalMode.ASK,
    val maxSteps: Int = 50,
    val lastWorkspace: String = "/storage/emulated/0/PocketCode",
    val maxAutoRisk: ToolRisk = ToolRisk.WRITE,
    val termuxEnabled: Boolean = false,
    val repoPath: String = DEFAULT_REPO_PATH,
    val chatTextScale: Float = CHAT_TEXT_SCALE_DEFAULT,
)

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsStore(context: Context) {
    private val appContext = context.applicationContext

    private object Keys {
        val activeProviderId = stringPreferencesKey("active_provider_id")
        val approvalMode = stringPreferencesKey("approval_mode")
        val maxSteps = intPreferencesKey("max_steps")
        val lastWorkspace = stringPreferencesKey("last_workspace")
        val maxAutoRisk = stringPreferencesKey("max_auto_risk")
        val termuxEnabled = booleanPreferencesKey("termux_enabled")
        val repoPath = stringPreferencesKey("repo_path")
        val chatTextScale = floatPreferencesKey("chat_text_scale")
    }

    val settings: Flow<AppSettings> = appContext.settingsDataStore.data.map { prefs -> read(prefs) }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        appContext.settingsDataStore.edit { prefs ->
            val updated = transform(read(prefs))
            val activeId = updated.activeProviderId
            if (activeId.isNullOrEmpty()) prefs.remove(Keys.activeProviderId) else prefs[Keys.activeProviderId] = activeId
            prefs[Keys.approvalMode] = updated.approvalMode.name
            prefs[Keys.maxSteps] = updated.maxSteps.coerceIn(1, 200)
            prefs[Keys.lastWorkspace] = updated.lastWorkspace
            prefs[Keys.maxAutoRisk] = sanitizeAutoRisk(updated.maxAutoRisk).name
            prefs[Keys.termuxEnabled] = updated.termuxEnabled
            prefs[Keys.repoPath] = resolveRepoPath(updated.repoPath)
            prefs[Keys.chatTextScale] = sanitizeChatTextScale(updated.chatTextScale)
        }
    }

    private fun sanitizeAutoRisk(risk: ToolRisk): ToolRisk =
        if (risk == ToolRisk.SHELL) ToolRisk.SHELL else ToolRisk.WRITE

    private fun read(prefs: Preferences): AppSettings {
        val defaults = AppSettings()
        val mode = prefs[Keys.approvalMode]?.let { stored ->
            runCatching { ApprovalMode.valueOf(stored) }.getOrNull()
        } ?: ApprovalMode.ASK
        val steps = (prefs[Keys.maxSteps] ?: defaults.maxSteps).coerceIn(1, 200)
        val autoRisk = prefs[Keys.maxAutoRisk]?.let { stored ->
            runCatching { ToolRisk.valueOf(stored) }.getOrNull()
        }?.let { sanitizeAutoRisk(it) } ?: ToolRisk.WRITE
        return AppSettings(
            activeProviderId = prefs[Keys.activeProviderId]?.takeIf { it.isNotEmpty() },
            approvalMode = mode,
            maxSteps = steps,
            lastWorkspace = prefs[Keys.lastWorkspace]?.takeIf { it.isNotBlank() } ?: defaults.lastWorkspace,
            maxAutoRisk = autoRisk,
            termuxEnabled = prefs[Keys.termuxEnabled] ?: defaults.termuxEnabled,
            repoPath = resolveRepoPath(prefs[Keys.repoPath]),
            chatTextScale = sanitizeChatTextScale(prefs[Keys.chatTextScale] ?: defaults.chatTextScale),
        )
    }
}
