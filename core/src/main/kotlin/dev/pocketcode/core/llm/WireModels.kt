package dev.pocketcode.core.llm

import dev.pocketcode.core.model.Role
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal val wireJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
}

@Serializable
internal data class WireRequest(
    val model: String,
    val messages: List<WireMessage>,
    val tools: List<WireTool>? = null,
    @SerialName("parallel_tool_calls") val parallelToolCalls: Boolean? = null,
    val stream: Boolean = true,
    @SerialName("stream_options") val streamOptions: WireStreamOptions = WireStreamOptions(),
    @SerialName("max_tokens") val maxTokens: Int? = null,
    val temperature: Double? = null,
)

@Serializable
internal data class WireStreamOptions(@SerialName("include_usage") val includeUsage: Boolean = true)

@Serializable
internal data class WireMessage(
    val role: Role,
    val content: kotlinx.serialization.json.JsonElement,
    @SerialName("reasoning_content") val reasoningContent: String? = null,
    @SerialName("tool_calls") val toolCalls: List<WireToolCall>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
)

@Serializable
internal data class WireToolCall(val id: String, val function: WireFunctionCall, val type: String = "function")

@Serializable
internal data class WireFunctionCall(val name: String, val arguments: String)

@Serializable
internal data class WireTool(val function: WireFunctionSpec, val type: String = "function")

@Serializable
internal data class WireFunctionSpec(val name: String, val description: String, val parameters: JsonObject)

@Serializable
internal data class WireChunk(
    val choices: List<WireChoice> = emptyList(),
    val usage: WireUsage? = null,
    val error: WireError? = null,
)

@Serializable
internal data class WireChoice(
    val delta: WireDelta = WireDelta(),
    @SerialName("finish_reason") val finishReason: String? = null,
)

@Serializable
internal data class WireDelta(
    val content: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null,
    val reasoning: String? = null,
    @SerialName("tool_calls") val toolCalls: List<WireToolCallDelta>? = null,
)

@Serializable
internal data class WireToolCallDelta(
    val index: Int? = null,
    val id: String? = null,
    val function: WireFunctionDelta? = null,
)

@Serializable
internal data class WireFunctionDelta(val name: String? = null, val arguments: String? = null)

@Serializable
internal data class WireUsage(
    @SerialName("prompt_tokens") val promptTokens: Int = 0,
    @SerialName("completion_tokens") val completionTokens: Int = 0,
    @SerialName("prompt_tokens_details") val promptDetails: WirePromptDetails? = null,
    @SerialName("prompt_cache_hit_tokens") val promptCacheHitTokens: Int? = null,
)

@Serializable
internal data class WirePromptDetails(@SerialName("cached_tokens") val cachedTokens: Int? = null)

@Serializable
internal data class WireError(val message: String = "")
