package dev.pocketcode.core.model

data class ProviderConfig(
    val id: String,
    val name: String,
    /** Без завершающего слэша, вместе с /v1. Запрос идёт на "$baseUrl/chat/completions". */
    val baseUrl: String,
    val model: String,
    val contextWindow: Int = 128_000,
    val maxOutputTokens: Int? = null,
    val temperature: Double? = null,
    val parallelToolCalls: Boolean = true,
    /** true для DeepSeek: возвращать reasoning_content во всех сообщениях ассистента. */
    val echoReasoning: Boolean = false,
    /** JSON-объект, ключи которого добавляются в корень запроса, например {"provider":{"only":["x"]}}. */
    val extraBodyJson: String? = null,
    /** Модель принимает изображения в content parts. */
    val vision: Boolean = false,
)

enum class ApprovalMode { ASK, AUTO }
