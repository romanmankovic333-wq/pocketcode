package dev.pocketcode.app.data

import dev.pocketcode.app.data.db.ProviderDao
import dev.pocketcode.app.data.db.ProviderEntity
import dev.pocketcode.app.data.db.toEntity
import dev.pocketcode.app.data.db.toModel
import dev.pocketcode.app.data.settings.KeyCipher
import dev.pocketcode.app.data.settings.SettingsStore
import dev.pocketcode.core.agent.RunConfig
import dev.pocketcode.core.agent.RunConfigSource
import dev.pocketcode.core.model.ProviderConfig
import java.net.URI
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

fun validateProvider(config: ProviderConfig): ProviderConfig {
    val baseUrl = config.baseUrl.trimEnd('/')
    val uri = try {
        URI(baseUrl)
    } catch (e: Exception) {
        throw IllegalArgumentException("Некорректный адрес сервера: ${config.baseUrl}")
    }
    val scheme = uri.scheme?.lowercase()
    if (scheme != "https" && scheme != "http") {
        throw IllegalArgumentException("Адрес сервера должен начинаться с https:// или http://")
    }
    if (uri.host.isNullOrBlank()) {
        throw IllegalArgumentException("В адресе сервера не указан домен")
    }
    if (scheme == "http") {
        val host = uri.host.lowercase()
        if (host != "localhost" && host != "127.0.0.1") {
            throw IllegalArgumentException("HTTP разрешён только для localhost и 127.0.0.1. Используйте https://")
        }
    }
    val extra = config.extraBodyJson?.trim()?.takeIf { it.isNotEmpty() }
    if (extra != null) {
        val element = try {
            Json.parseToJsonElement(extra)
        } catch (e: Exception) {
            throw IllegalArgumentException("Дополнительный JSON не является корректным JSON")
        }
        if (element !is JsonObject) {
            throw IllegalArgumentException("Дополнительный JSON должен быть JSON-объектом")
        }
    }
    return config.copy(baseUrl = baseUrl, extraBodyJson = extra)
}

class ProviderRepository(
    private val providerDao: ProviderDao,
    private val keyCipher: KeyCipher,
    private val settingsStore: SettingsStore,
) : RunConfigSource {

    fun observeAll(): Flow<List<ProviderConfig>> =
        providerDao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun get(id: String): ProviderConfig? = providerDao.get(id)?.toModel()

    suspend fun save(config: ProviderConfig, apiKey: String?) {
        val validated = validateProvider(config)
        val existing = providerDao.get(validated.id)
        val encrypted = when (apiKey) {
            null -> existing?.apiKeyEncrypted
            "" -> null
            else -> keyCipher.encrypt(apiKey)
        }
        providerDao.upsert(validated.toEntity(encrypted))
        val current = settingsStore.settings.first()
        if (current.activeProviderId == null) {
            settingsStore.update { it.copy(activeProviderId = validated.id) }
        }
    }

    suspend fun delete(id: String) {
        providerDao.delete(id)
    }

    suspend fun hasKey(id: String): Boolean {
        val entity = providerDao.get(id) ?: return false
        return !entity.apiKeyEncrypted.isNullOrEmpty()
    }

    override suspend fun load(providerId: String?): RunConfig {
        val settings = settingsStore.settings.first()
        val entity: ProviderEntity =
            providerId?.let { providerDao.get(it) }
                ?: settings.activeProviderId?.let { providerDao.get(it) }
                ?: providerDao.first()
                ?: throw IllegalStateException("Добавьте провайдера в настройках")

        val encrypted = entity.apiKeyEncrypted
        val apiKey = if (encrypted.isNullOrEmpty()) {
            ""
        } else {
            keyCipher.decrypt(encrypted)
                ?: throw IllegalStateException("Введите API-ключ заново в настройках провайдера")
        }
        return RunConfig(
            provider = entity.toModel(),
            apiKey = apiKey,
            approvalMode = settings.approvalMode,
            maxSteps = settings.maxSteps,
            maxAutoRisk = settings.maxAutoRisk,
        )
    }
}
