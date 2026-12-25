package dev.pocketcode.app.data.db

import dev.pocketcode.core.model.Attachment
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.model.Role
import dev.pocketcode.core.model.TokenUsage
import dev.pocketcode.core.model.ToolCall
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val mapperJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private val toolCallListSerializer = ListSerializer(ToolCall.serializer())
private val attachmentListSerializer = ListSerializer(Attachment.serializer())

fun MessageEntity.toModel(): ChatMessage {
    val roleModel = runCatching { Role.valueOf(role) }.getOrDefault(Role.USER)
    val toolCalls = try {
        mapperJson.decodeFromString(toolCallListSerializer, toolCallsJson)
    } catch (e: Exception) {
        emptyList()
    }
    val attachments = try {
        mapperJson.decodeFromString(attachmentListSerializer, attachmentsJson)
    } catch (e: Exception) {
        emptyList()
    }
    val usageModel = if (promptTokens == null && completionTokens == null && cachedTokens == null) {
        null
    } else {
        TokenUsage(
            promptTokens = promptTokens ?: 0,
            completionTokens = completionTokens ?: 0,
            cachedTokens = cachedTokens ?: 0,
        )
    }
    return ChatMessage(
        id = id,
        role = roleModel,
        content = content,
        createdAt = createdAt,
        reasoning = reasoning,
        toolCalls = toolCalls,
        toolCallId = toolCallId,
        toolName = toolName,
        isError = isError,
        usage = usageModel,
        attachments = attachments,
    )
}

fun ChatMessage.toEntity(sessionId: String): MessageEntity = MessageEntity(
    id = id,
    sessionId = sessionId,
    seq = 0,
    role = role.name,
    content = content,
    reasoning = reasoning,
    toolCallsJson = mapperJson.encodeToString(toolCallListSerializer, toolCalls),
    toolCallId = toolCallId,
    toolName = toolName,
    isError = isError,
    promptTokens = usage?.promptTokens,
    completionTokens = usage?.completionTokens,
    cachedTokens = usage?.cachedTokens,
    createdAt = createdAt,
    attachmentsJson = mapperJson.encodeToString(attachmentListSerializer, attachments),
)

fun ProviderEntity.toModel(): ProviderConfig = ProviderConfig(
    id = id,
    name = name,
    baseUrl = baseUrl,
    model = model,
    contextWindow = contextWindow,
    maxOutputTokens = maxOutputTokens,
    temperature = temperature,
    parallelToolCalls = parallelToolCalls,
    echoReasoning = echoReasoning,
    extraBodyJson = extraBodyJson,
    vision = vision,
)

fun ProviderConfig.toEntity(apiKeyEncrypted: String?): ProviderEntity = ProviderEntity(
    id = id,
    name = name,
    baseUrl = baseUrl,
    model = model,
    contextWindow = contextWindow,
    maxOutputTokens = maxOutputTokens,
    temperature = temperature,
    parallelToolCalls = parallelToolCalls,
    echoReasoning = echoReasoning,
    extraBodyJson = extraBodyJson,
    apiKeyEncrypted = apiKeyEncrypted,
    vision = vision,
)
