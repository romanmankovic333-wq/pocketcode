package dev.pocketcode.core.llm

import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.model.TokenUsage
import dev.pocketcode.core.model.ToolCall
import dev.pocketcode.core.tools.ToolSpec
import java.io.IOException
import kotlinx.coroutines.flow.Flow

data class LlmRequest(
    val provider: ProviderConfig,
    val apiKey: String,
    val messages: List<ChatMessage>,
    val tools: List<ToolSpec>,
)

sealed interface StreamEvent {
    data class Text(val delta: String) : StreamEvent
    data class Reasoning(val delta: String) : StreamEvent

    /** Всегда последнее событие успешного потока, ровно одно. */
    data class Done(
        val text: String,
        val reasoning: String?,
        val toolCalls: List<ToolCall>,
        val usage: TokenUsage?,
        val finishReason: String?,
    ) : StreamEvent
}

/** [httpCode] = null при сетевой ошибке. [retryable] = сеть, 408, 409, 429, 5xx. */
class LlmException(
    message: String,
    val httpCode: Int? = null,
    val retryable: Boolean = false,
    cause: Throwable? = null,
) : IOException(message, cause)

interface LlmClient {
    /** Холодный поток. Отмена сбора разрывает HTTP-соединение. Ошибки — только [LlmException]. */
    fun stream(request: LlmRequest): Flow<StreamEvent>
}
