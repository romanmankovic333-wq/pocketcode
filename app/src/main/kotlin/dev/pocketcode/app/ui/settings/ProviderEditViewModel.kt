package dev.pocketcode.app.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.pocketcode.app.R
import dev.pocketcode.app.data.ProviderRepository
import dev.pocketcode.app.data.settings.SettingsStore
import dev.pocketcode.app.data.validateProvider
import dev.pocketcode.core.llm.LlmClient
import dev.pocketcode.core.llm.LlmRequest
import dev.pocketcode.core.llm.StreamEvent
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.model.Role
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ProviderTemplate { DEEPSEEK, OPENAI, LOCAL }

data class ProviderEditUiState(
    val isNew: Boolean = true,
    val name: String = "",
    val baseUrl: String = "",
    val model: String = "",
    val apiKeyInput: String = "",
    val hasStoredKey: Boolean = false,
    val contextWindow: String = "128000",
    val maxOutputTokens: String = "",
    val temperature: String = "",
    val parallelToolCalls: Boolean = true,
    val echoReasoning: Boolean = false,
    val vision: Boolean = false,
    val extraBodyJson: String = "",
    val baseUrlError: String? = null,
    val extraBodyError: String? = null,
    val formError: String? = null,
    val testing: Boolean = false,
    val testResult: String? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
)

class ProviderEditViewModel(
    private val appContext: Context,
    private val providerId: String,
    private val providerRepository: ProviderRepository,
    private val llmClient: LlmClient,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProviderEditUiState())
    val uiState: StateFlow<ProviderEditUiState> = _uiState.asStateFlow()

    init {
        if (providerId != NEW_ID) {
            viewModelScope.launch {
                val config = providerRepository.get(providerId)
                val hasKey = providerRepository.hasKey(providerId)
                if (config != null) {
                    _uiState.update {
                        it.copy(
                            isNew = false,
                            name = config.name,
                            baseUrl = config.baseUrl,
                            model = config.model,
                            hasStoredKey = hasKey,
                            contextWindow = config.contextWindow.toString(),
                            maxOutputTokens = config.maxOutputTokens?.toString().orEmpty(),
                            temperature = config.temperature?.toString().orEmpty(),
                            parallelToolCalls = config.parallelToolCalls,
                            echoReasoning = config.echoReasoning,
                            vision = config.vision,
                            extraBodyJson = config.extraBodyJson.orEmpty(),
                        )
                    }
                }
            }
        }
    }

    fun updateName(value: String) = _uiState.update { it.copy(name = value) }
    fun updateBaseUrl(value: String) = _uiState.update { it.copy(baseUrl = value, baseUrlError = null) }
    fun updateModel(value: String) = _uiState.update { it.copy(model = value) }
    fun updateApiKey(value: String) = _uiState.update { it.copy(apiKeyInput = value) }
    fun updateContextWindow(value: String) = _uiState.update { it.copy(contextWindow = value, formError = null) }
    fun updateMaxOutput(value: String) = _uiState.update { it.copy(maxOutputTokens = value, formError = null) }
    fun updateTemperature(value: String) = _uiState.update { it.copy(temperature = value, formError = null) }
    fun updateParallelToolCalls(value: Boolean) = _uiState.update { it.copy(parallelToolCalls = value) }
    fun updateEchoReasoning(value: Boolean) = _uiState.update { it.copy(echoReasoning = value) }
    fun updateVision(value: Boolean) = _uiState.update { it.copy(vision = value) }
    fun updateExtraBodyJson(value: String) = _uiState.update { it.copy(extraBodyJson = value, extraBodyError = null) }

    fun applyTemplate(template: ProviderTemplate) {
        when (template) {
            ProviderTemplate.DEEPSEEK -> _uiState.update {
                it.copy(
                    name = "DeepSeek",
                    baseUrl = "https://api.deepseek.com/v1",
                    echoReasoning = true,
                    baseUrlError = null,
                )
            }
            ProviderTemplate.OPENAI -> _uiState.update {
                it.copy(
                    name = "OpenAI",
                    baseUrl = "https://api.openai.com/v1",
                    baseUrlError = null,
                )
            }
            ProviderTemplate.LOCAL -> _uiState.update {
                it.copy(
                    name = "Локальный llama.cpp",
                    baseUrl = "http://127.0.0.1:8080/v1",
                    contextWindow = "4096",
                    parallelToolCalls = false,
                    baseUrlError = null,
                )
            }
        }
    }

    private fun buildConfig(): ProviderConfig? {
        val state = _uiState.value
        val contextWindow = state.contextWindow.trim().toIntOrNull()
        if (contextWindow == null || contextWindow <= 0) {
            _uiState.update { it.copy(formError = appContext.getString(R.string.error_number)) }
            return null
        }
        val maxOutput = state.maxOutputTokens.trim().takeIf { it.isNotEmpty() }?.let { text ->
            val value = text.toIntOrNull()
            if (value == null || value <= 0) {
                _uiState.update { it.copy(formError = appContext.getString(R.string.error_number)) }
                return null
            }
            value
        }
        val temperature = state.temperature.trim().takeIf { it.isNotEmpty() }?.let { text ->
            val value = text.toDoubleOrNull()
            if (value == null) {
                _uiState.update { it.copy(formError = appContext.getString(R.string.error_number)) }
                return null
            }
            value
        }
        val raw = ProviderConfig(
            id = if (state.isNew) UUID.randomUUID().toString() else providerId,
            name = state.name.trim(),
            baseUrl = state.baseUrl.trim(),
            model = state.model.trim(),
            contextWindow = contextWindow,
            maxOutputTokens = maxOutput,
            temperature = temperature,
            parallelToolCalls = state.parallelToolCalls,
            echoReasoning = state.echoReasoning,
            vision = state.vision,
            extraBodyJson = state.extraBodyJson.trim().takeIf { it.isNotEmpty() },
        )
        return try {
            _uiState.update { it.copy(baseUrlError = null, extraBodyError = null, formError = null) }
            validateProvider(raw)
        } catch (e: IllegalArgumentException) {
            val message = e.message ?: "Некорректные данные провайдера"
            if (message.contains("JSON")) {
                _uiState.update { it.copy(extraBodyError = message) }
            } else {
                _uiState.update { it.copy(baseUrlError = message) }
            }
            null
        }
    }

    fun save() {
        val state = _uiState.value
        if (state.saving || state.testing) return
        val config = buildConfig() ?: return
        val apiKeyParam: String? = when {
            state.apiKeyInput.isNotEmpty() -> state.apiKeyInput
            !state.isNew -> null
            else -> ""
        }
        _uiState.update { it.copy(saving = true, formError = null) }
        viewModelScope.launch {
            try {
                providerRepository.save(config, apiKeyParam)
                val newHasKey = when {
                    !apiKeyParam.isNullOrEmpty() -> true
                    apiKeyParam == "" -> false
                    else -> state.hasStoredKey
                }
                _uiState.update {
                    it.copy(
                        saving = false,
                        saved = true,
                        apiKeyInput = "",
                        hasStoredKey = newHasKey,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(saving = false, formError = e.message ?: "Не удалось сохранить")
                }
            }
        }
    }

    fun deleteKey() {
        val state = _uiState.value
        if (state.saving || state.testing) return
        if (state.isNew && !state.hasStoredKey) {
            _uiState.update { it.copy(apiKeyInput = "") }
            return
        }
        if (!state.hasStoredKey) {
            _uiState.update { it.copy(apiKeyInput = "") }
            return
        }
        val config = buildConfig() ?: return
        _uiState.update { it.copy(saving = true, formError = null) }
        viewModelScope.launch {
            try {
                providerRepository.save(config, "")
                _uiState.update { it.copy(saving = false, hasStoredKey = false, apiKeyInput = "") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(saving = false, formError = e.message ?: "Не удалось удалить ключ") }
            }
        }
    }

    fun testConnection() {
        val state = _uiState.value
        if (state.testing || state.saving) return
        val config = buildConfig() ?: return
        _uiState.update { it.copy(testing = true, testResult = null) }
        viewModelScope.launch {
            try {
                val apiKey = when {
                    state.apiKeyInput.isNotEmpty() -> state.apiKeyInput
                    !state.isNew && state.hasStoredKey -> providerRepository.load(providerId).apiKey
                    else -> ""
                }
                val request = LlmRequest(
                    provider = config,
                    apiKey = apiKey,
                    messages = listOf(
                        ChatMessage(
                            id = UUID.randomUUID().toString(),
                            role = Role.USER,
                            content = "Reply with OK",
                            createdAt = System.currentTimeMillis(),
                        ),
                    ),
                    tools = emptyList(),
                )
                var text = ""
                llmClient.stream(request).collect { event ->
                    when (event) {
                        is StreamEvent.Text -> text += event.delta
                        is StreamEvent.Done -> if (text.isEmpty()) text = event.text
                        is StreamEvent.Reasoning -> Unit
                    }
                }
                val result = if (text.isBlank()) {
                    appContext.getString(R.string.provider_test_empty_answer)
                } else {
                    appContext.getString(R.string.provider_test_ok, text.take(200))
                }
                _uiState.update { it.copy(testing = false, testResult = result) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        testing = false,
                        testResult = appContext.getString(
                            R.string.provider_test_error,
                            e.message ?: e.javaClass.simpleName,
                        ),
                    )
                }
            }
        }
    }

    fun consumeSaved() {
        _uiState.update { it.copy(saved = false) }
    }

    companion object {
        const val NEW_ID = "new"
    }
}
