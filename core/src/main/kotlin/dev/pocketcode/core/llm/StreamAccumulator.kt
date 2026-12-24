package dev.pocketcode.core.llm

import dev.pocketcode.core.model.TokenUsage
import dev.pocketcode.core.model.ToolCall

internal class StreamAccumulator {
    private data class CallState(
        val index: Int,
        var id: String? = null,
        var name: String? = null,
        val arguments: StringBuilder = StringBuilder(),
    )

    private val text = StringBuilder()
    private val reasoning = StringBuilder()
    private val calls = LinkedHashMap<Int, CallState>()
    private val seenIds = mutableSetOf<String>()
    private var lastCallIndex: Int? = null
    private var nextSyntheticIndex = 0
    private var usage: TokenUsage? = null
    private var finishReason: String? = null

    fun accept(chunk: WireChunk): List<StreamEvent> {
        chunk.usage?.let { u ->
            usage = TokenUsage(
                promptTokens = u.promptTokens,
                completionTokens = u.completionTokens,
                cachedTokens = u.promptDetails?.cachedTokens ?: u.promptCacheHitTokens ?: 0,
            )
        }

        val events = mutableListOf<StreamEvent>()
        for (choice in chunk.choices) {
            choice.finishReason?.let { finishReason = it }
            val delta = choice.delta

            val textDelta = delta.content
            if (!textDelta.isNullOrEmpty()) {
                text.append(textDelta)
                events.add(StreamEvent.Text(textDelta))
            }

            val reasoningDelta = delta.reasoningContent ?: delta.reasoning
            if (!reasoningDelta.isNullOrEmpty()) {
                reasoning.append(reasoningDelta)
                events.add(StreamEvent.Reasoning(reasoningDelta))
            }

            delta.toolCalls?.forEach { callDelta -> acceptToolCall(callDelta) }
        }
        return events
    }

    private fun acceptToolCall(delta: WireToolCallDelta) {
        val id = delta.id?.takeIf { it.isNotEmpty() }
        val index = delta.index
        if (index != null) {
            val state = calls.getOrPut(index) { CallState(index) }
            applyDelta(state, delta, id)
            if (id != null) seenIds.add(id)
            lastCallIndex = index
            return
        }

        if (id != null && id !in seenIds) {
            while (calls.containsKey(nextSyntheticIndex)) nextSyntheticIndex++
            val state = CallState(nextSyntheticIndex, id = id)
            calls[state.index] = state
            seenIds.add(id)
            applyDelta(state, delta, id)
            lastCallIndex = state.index
            nextSyntheticIndex++
            return
        }

        val state = lastCallIndex?.let { calls[it] }
            ?: CallState(nextSyntheticIndex).also {
                calls[it.index] = it
                lastCallIndex = it.index
                nextSyntheticIndex++
            }
        applyDelta(state, delta, id)
        if (id != null) seenIds.add(id)
    }

    private fun applyDelta(state: CallState, delta: WireToolCallDelta, id: String?) {
        if (state.id.isNullOrEmpty() && id != null) state.id = id
        val fn = delta.function
        if (state.name == null) {
            val name = fn?.name
            if (!name.isNullOrEmpty()) state.name = name
        }
        val arguments = fn?.arguments
        if (!arguments.isNullOrEmpty()) state.arguments.append(arguments)
    }

    fun finish(): StreamEvent.Done {
        val toolCalls = calls.values
            .sortedBy { it.index }
            .map { state ->
                ToolCall(
                    id = state.id?.takeIf { it.isNotEmpty() } ?: "call_${state.index}",
                    name = state.name ?: "",
                    argumentsJson = state.arguments.toString().ifEmpty { "{}" },
                )
            }
        return StreamEvent.Done(
            text = text.toString(),
            reasoning = reasoning.toString().takeIf { it.isNotEmpty() },
            toolCalls = toolCalls,
            usage = usage,
            finishReason = finishReason,
        )
    }
}
