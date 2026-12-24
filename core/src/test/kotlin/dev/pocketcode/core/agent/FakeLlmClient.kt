package dev.pocketcode.core.agent

import dev.pocketcode.core.llm.LlmClient
import dev.pocketcode.core.llm.LlmException
import dev.pocketcode.core.llm.LlmRequest
import dev.pocketcode.core.llm.StreamEvent
import dev.pocketcode.core.model.TokenUsage
import dev.pocketcode.core.model.ToolCall
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

sealed interface FakeResponse {
    data class Success(
        val text: String = "",
        val reasoning: String? = null,
        val toolCalls: List<ToolCall> = emptyList(),
        val usage: TokenUsage? = null,
        val finishReason: String? = "stop",
    ) : FakeResponse

    data class Failure(
        val exception: LlmException,
        val textBeforeError: String? = null,
    ) : FakeResponse
}

class FakeLlmClient(responses: List<FakeResponse>) : LlmClient {
    val requests = mutableListOf<LlmRequest>()
    private val queue = ArrayDeque(responses)

    override fun stream(request: LlmRequest): Flow<StreamEvent> = flow {
        requests.add(request)
        val response = queue.removeFirstOrNull()
            ?: throw IllegalStateException("FakeLlmClient: нет заготовленного ответа")
        when (response) {
            is FakeResponse.Success -> {
                if (!response.reasoning.isNullOrEmpty()) emit(StreamEvent.Reasoning(response.reasoning))
                if (response.text.isNotEmpty()) emit(StreamEvent.Text(response.text))
                emit(
                    StreamEvent.Done(
                        text = response.text,
                        reasoning = response.reasoning?.takeIf { it.isNotEmpty() },
                        toolCalls = response.toolCalls,
                        usage = response.usage,
                        finishReason = response.finishReason,
                    ),
                )
            }
            is FakeResponse.Failure -> {
                if (!response.textBeforeError.isNullOrEmpty()) emit(StreamEvent.Text(response.textBeforeError))
                throw response.exception
            }
        }
    }
}
