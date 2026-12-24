package dev.pocketcode.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.pocketcode.core.model.ApprovalMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class AppSettings(
    val activeProviderId: String? = null,
    val approvalMode: ApprovalMode = ApprovalMode.ASK,
    val maxSteps: Int = 50,
    val lastWorkspace: String = "/storage/emulated/0/PocketCode",
)

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsStore(context: Context) {
    private val appContext = context.applicationContext

    private object Keys {
        val activeProviderId = stringPreferencesKey("active_provider_id")
        val approvalMode = stringPreferencesKey("approval_mode")
        val maxSteps = intPreferencesKey("max_steps")
        val lastWorkspace = stringPreferencesKey("last_workspace")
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
        }
    }

    private fun read(prefs: Preferences): AppSettings {
        val defaults = AppSettings()
        val mode = prefs[Keys.approvalMode]?.let { stored ->
            runCatching { ApprovalMode.valueOf(stored) }.getOrNull()
        } ?: ApprovalMode.ASK
        val steps = (prefs[Keys.maxSteps] ?: defaults.maxSteps).coerceIn(1, 200)
        return AppSettings(
            activeProviderId = prefs[Keys.activeProviderId]?.takeIf { it.isNotEmpty() },
            approvalMode = mode,
            maxSteps = steps,
            lastWorkspace = prefs[Keys.lastWorkspace]?.takeIf { it.isNotBlank() } ?: defaults.lastWorkspace,
        )
    }
}
