package dev.pocketcode.core.agent

import dev.pocketcode.core.model.ApprovalMode
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig

data class SessionInfo(val id: String, val title: String, val workspacePath: String, val providerId: String?)

data class RunConfig(
    val provider: ProviderConfig,
    val apiKey: String,
    val approvalMode: ApprovalMode,
    val maxSteps: Int,
)

interface ChatStore {
    suspend fun session(id: String): SessionInfo?
    suspend fun messages(sessionId: String): List<ChatMessage>
    suspend fun append(sessionId: String, message: ChatMessage)
    suspend fun rename(sessionId: String, title: String)
}

fun interface RunConfigSource {
    /** Бросает IllegalStateException с понятным русским текстом, если провайдер не настроен. */
    suspend fun load(providerId: String?): RunConfig
}
