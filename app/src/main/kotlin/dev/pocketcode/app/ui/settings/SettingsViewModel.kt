package dev.pocketcode.app.ui.settings

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.pocketcode.app.data.ProviderRepository
import dev.pocketcode.app.data.settings.CHAT_TEXT_SCALE_DEFAULT
import dev.pocketcode.app.data.settings.SettingsStore
import dev.pocketcode.app.data.settings.sanitizeChatTextScale
import dev.pocketcode.app.data.updates.ApkInstaller
import dev.pocketcode.app.data.updates.SharedUpdates
import dev.pocketcode.app.service.TermuxBridge
import dev.pocketcode.app.ui.hasFileAccess
import dev.pocketcode.core.model.ApprovalMode
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.tools.ToolRisk
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val providers: List<ProviderConfig> = emptyList(),
    val activeProviderId: String? = null,
    val approvalMode: ApprovalMode = ApprovalMode.ASK,
    val maxAutoRisk: ToolRisk = ToolRisk.WRITE,
    val maxSteps: Int = 50,
    val hasFileAccess: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val batteryOptimizationIgnored: Boolean = false,
    val appVersion: String = "",
    val termuxEnabled: Boolean = false,
    val termuxStatus: String? = null,
    val repoPath: String = "",
    val repoStatus: String? = null,
    val chatTextScale: Float = CHAT_TEXT_SCALE_DEFAULT,
)

private data class SystemStatus(
    val hasFileAccess: Boolean,
    val notificationsEnabled: Boolean,
    val batteryOptimizationIgnored: Boolean,
)

class SettingsViewModel(
    private val appContext: Context,
    private val settingsStore: SettingsStore,
    private val providerRepository: ProviderRepository,
    private val termuxBridge: TermuxBridge,
) : ViewModel() {

    private val systemStatus = MutableStateFlow(readSystemStatus())
    private val termuxStatus = MutableStateFlow<String?>(null)
    private val repoStatus = MutableStateFlow<String?>(null)
    private val chatScaleDraft = MutableStateFlow<Float?>(null)
    private var chatScaleSaveJob: Job? = null
    private val appVersion: String = readVersion()

    private val chatScaleFlow = combine(settingsStore.settings, chatScaleDraft) { settings, draft ->
        sanitizeChatTextScale(draft ?: settings.chatTextScale)
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsStore.settings,
        providerRepository.observeAll(),
        combine(systemStatus, termuxStatus, repoStatus) { system, termuxState, repoState ->
            Triple(system, termuxState, repoState)
        },
        chatScaleFlow,
    ) { settings, providers, status, chatTextScale ->
        val (system, termuxState, repoState) = status
        SettingsUiState(
            providers = providers,
            activeProviderId = settings.activeProviderId,
            approvalMode = settings.approvalMode,
            maxAutoRisk = settings.maxAutoRisk,
            maxSteps = settings.maxSteps,
            hasFileAccess = system.hasFileAccess,
            notificationsEnabled = system.notificationsEnabled,
            batteryOptimizationIgnored = system.batteryOptimizationIgnored,
            appVersion = appVersion,
            termuxEnabled = settings.termuxEnabled,
            termuxStatus = termuxState,
            repoPath = settings.repoPath,
            repoStatus = repoState,
            chatTextScale = chatTextScale,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        SettingsUiState(
            hasFileAccess = systemStatus.value.hasFileAccess,
            notificationsEnabled = systemStatus.value.notificationsEnabled,
            batteryOptimizationIgnored = systemStatus.value.batteryOptimizationIgnored,
            appVersion = appVersion,
        ),
    )

    private fun readSystemStatus(): SystemStatus = SystemStatus(
        hasFileAccess = hasFileAccess(appContext),
        notificationsEnabled = NotificationManagerCompat.from(appContext).areNotificationsEnabled(),
        batteryOptimizationIgnored = isIgnoringBatteryOptimizations(),
    )

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(appContext.packageName)
    }

    @Suppress("DEPRECATION")
    private fun readVersion(): String = try {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName.orEmpty()
    } catch (e: Exception) {
        ""
    }

    fun refreshSystemStatus() {
        systemStatus.value = readSystemStatus()
    }

    fun selectProvider(id: String) {
        viewModelScope.launch {
            settingsStore.update { it.copy(activeProviderId = id) }
        }
    }

    fun setApprovalMode(mode: ApprovalMode) {
        viewModelScope.launch {
            settingsStore.update { it.copy(approvalMode = mode) }
        }
    }

    fun setMaxAutoRisk(risk: ToolRisk) {
        val safe = if (risk == ToolRisk.SHELL) ToolRisk.SHELL else ToolRisk.WRITE
        viewModelScope.launch {
            settingsStore.update { it.copy(maxAutoRisk = safe) }
        }
    }

    fun setTermuxEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.update { it.copy(termuxEnabled = enabled) }
        }
    }

    fun checkTermux() {
        viewModelScope.launch {
            termuxStatus.value = "Проверка Termux…"
            val error = runCatching { termuxBridge.check() }.getOrElse { it.message ?: "Ошибка проверки" }
            termuxStatus.value = if (error == null) "Termux доступен (echo ok)" else "Ошибка: $error"
        }
    }

    fun installRecommendedPackages() {
        viewModelScope.launch {
            termuxStatus.value = "Установка пакетов Termux (git, python, nodejs, ffmpeg, librsvg, imagemagick)…"
            @Suppress("DEPRECATION")
            val controlDir = File(
                Environment.getExternalStorageDirectory(),
                "PocketCode/.termux-bridge/pkg-${UUID.randomUUID()}",
            )
            val result = runCatching {
                termuxBridge.execute(
                    command = "pkg install -y git python nodejs ffmpeg librsvg imagemagick",
                    workdir = "/data/data/com.termux/files/home",
                    controlDir = controlDir,
                    timeoutSeconds = 1800,
                )
            }.getOrElse { error ->
                termuxStatus.value = "Ошибка: ${error.message ?: "не удалось запустить установку"}"
                return@launch
            }
            runCatching { controlDir.deleteRecursively() }
            termuxStatus.value = when {
                result.error != null -> "Ошибка: ${result.error}"
                result.timedOut -> "Ошибка: установка пакетов заняла слишком долго"
                result.exitCode == 0 -> "Пакеты Termux установлены: git, python, nodejs, ffmpeg, librsvg, imagemagick"
                else -> "Ошибка установки пакетов: exit ${result.exitCode}, ${result.stderr.take(200)}"
            }
        }
    }

    fun setChatTextScale(scale: Float) {
        val safe = sanitizeChatTextScale(scale)
        chatScaleDraft.value = safe
        chatScaleSaveJob?.cancel()
        chatScaleSaveJob = viewModelScope.launch {
            delay(200)
            settingsStore.update { it.copy(chatTextScale = safe) }
            if (chatScaleDraft.value == safe) chatScaleDraft.value = null
        }
    }

    fun setMaxSteps(steps: Int) {
        val clamped = steps.coerceIn(1, 200)
        viewModelScope.launch {
            settingsStore.update { it.copy(maxSteps = clamped) }
        }
    }

    fun saveRepoPath(path: String) {
        viewModelScope.launch {
            val clean = path.trim()
            settingsStore.update { it.copy(repoPath = clean) }
            repoStatus.value = if (clean.isBlank()) {
                "Путь к репозиторию не задан"
            } else {
                "Путь к репозиторию сохранён: $clean"
            }
        }
    }

    fun installLastGoodDev() {
        viewModelScope.launch {
            val error = ApkInstaller.installSharedApk(
                appContext,
                SharedUpdates.lastGood(),
                "rollback-dev.apk",
            )
            repoStatus.value = if (error == null) {
                "Открыт установщик последнего удачного dev-APK. Подтвердите установку."
            } else {
                "Ошибка: $error"
            }
        }
    }

    fun notificationsSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
}
