package dev.pocketcode.core.agent

import dev.pocketcode.core.llm.LlmClient
import dev.pocketcode.core.llm.LlmException
import dev.pocketcode.core.llm.LlmRequest
import dev.pocketcode.core.llm.StreamEvent
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.model.Role
import dev.pocketcode.core.model.ToolCall
import dev.pocketcode.core.skills.Skill
import dev.pocketcode.core.tools.TodoItem
import dev.pocketcode.core.tools.ToolContext
import dev.pocketcode.core.tools.ToolRegistry
import dev.pocketcode.core.tools.ToolResult
import dev.pocketcode.core.tools.ToolRisk
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

data class AgentInput(
    val provider: ProviderConfig,
    val apiKey: String,
    /** Без системного сообщения. Последнее сообщение — USER. */
    val history: List<ChatMessage>,
    val workspace: File,
    val todos: MutableStateFlow<List<TodoItem>>,
    val maxSteps: Int = 50,
    val skills: List<Skill> = emptyList(),
    val sessionId: String = "",
)

enum class FinishReason { COMPLETED, MAX_STEPS }

sealed interface AgentEvent {
    data class TextDelta(val delta: String) : AgentEvent
    data class ReasoningDelta(val delta: String) : AgentEvent

    /** Сообщение готово, его нужно сохранить. Живой текст после него сбрасывается. */
    data class MessageCommitted(val message: ChatMessage) : AgentEvent
    data class ToolStarted(val call: ToolCall) : AgentEvent
    data class Retrying(val attempt: Int, val reason: String) : AgentEvent
    data class Finished(val reason: FinishReason) : AgentEvent
}

fun interface ApprovalGate {
    suspend fun approve(call: ToolCall): Boolean
}

class AgentLoop(
    private val llm: LlmClient,
    private val tools: ToolRegistry,
    private val now: () -> Long,
    private val newId: () -> String,
) {
    /** Бросает LlmException, если модель недоступна после повторов. Отмена — через корутину. */
    suspend fun run(input: AgentInput, gate: ApprovalGate, emit: suspend (AgentEvent) -> Unit) {
        val history = input.history.toMutableList()
        val context = ToolContext(
            workspace = input.workspace,
            todos = input.todos,
            sessionId = input.sessionId,
            visionEnabled = input.provider.vision,
            sessionAttachments = input.history.flatMap { it.attachments }.distinctBy { it.id },
        )
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now()))
        val systemMessage = ChatMessage(
            id = newId(),
            role = Role.SYSTEM,
            content = buildSystemPrompt(input.workspace, date, input.skills),
            createdAt = now(),
        )
        val maxChars = (
            input.provider.contextWindow - (input.provider.maxOutputTokens ?: 8192)
            ).coerceAtLeast(4096) * 3

        var step = 0
        while (true) {
            step++
            val requestMessages = buildList {
                add(systemMessage)
                addAll(trimForContext(repairHistory(history), maxChars))
            }
            val done = callModel(input, requestMessages, emit)

            val assistant = ChatMessage(
                id = newId(),
                role = Role.ASSISTANT,
                content = done.text,
                createdAt = now(),
                reasoning = done.reasoning,
                toolCalls = done.toolCalls,
                usage = done.usage,
            )
            emit(AgentEvent.MessageCommitted(assistant))
            history.add(assistant)

            if (done.toolCalls.isEmpty()) {
                emit(AgentEvent.Finished(FinishReason.COMPLETED))
                return
            }

            val results = executeTools(done.toolCalls, context, gate, emit)
            for ((index, call) in done.toolCalls.withIndex()) {
                val result = results[index]
                val toolMessage = ChatMessage(
                    id = newId(),
                    role = Role.TOOL,
                    content = result.output,
                    createdAt = now(),
                    toolCallId = call.id,
                    toolName = call.name,
                    isError = result.isError,
                )
                emit(AgentEvent.MessageCommitted(toolMessage))
                history.add(toolMessage)
            }

            if (context.pendingAttachments.isNotEmpty()) {
                val pending = context.pendingAttachments.toList()
                context.pendingAttachments.clear()
                history.add(
                    ChatMessage(
                        id = newId(),
                        role = Role.USER,
                        content = "Изображение, полученное инструментом",
                        createdAt = now(),
                        attachments = pending,
                    ),
                )
            }

            if (step >= input.maxSteps) {
                emit(AgentEvent.Finished(FinishReason.MAX_STEPS))
                return
            }
        }
    }

    private suspend fun callModel(
        input: AgentInput,
        messages: List<ChatMessage>,
        emit: suspend (AgentEvent) -> Unit,
    ): StreamEvent.Done {
        var retries = 0
        while (true) {
            var hadDelta = false
            try {
                var done: StreamEvent.Done? = null
                llm.stream(
                    LlmRequest(
                        provider = input.provider,
                        apiKey = input.apiKey,
                        messages = messages,
                        tools = tools.specs,
                    ),
                ).collect { event ->
                    when (event) {
                        is StreamEvent.Text -> {
                            hadDelta = true
                            emit(AgentEvent.TextDelta(event.delta))
                        }
                        is StreamEvent.Reasoning -> {
                            hadDelta = true
                            emit(AgentEvent.ReasoningDelta(event.delta))
                        }
                        is StreamEvent.Done -> done = event
                    }
                }
                return done ?: throw LlmException("Поток завершился без итогового события", retryable = false)
            } catch (e: LlmException) {
                if (!e.retryable || hadDelta || retries >= MAX_RETRIES) throw e
                retries++
                emit(AgentEvent.Retrying(retries, e.message ?: "Ошибка запроса"))
                delay(1000L shl (retries - 1))
            }
        }
    }

    private suspend fun executeTools(
        calls: List<ToolCall>,
        context: ToolContext,
        gate: ApprovalGate,
        emit: suspend (AgentEvent) -> Unit,
    ): List<ToolResult> {
        val allReadOnly = calls.all { isReadOnlyCall(it) }
        if (allReadOnly) {
            for (call in calls) emit(AgentEvent.ToolStarted(call))
            return coroutineScope {
                calls.map { call ->
                    async { tools.execute(call, context) }
                }.awaitAll()
            }
        }

        val results = mutableListOf<ToolResult>()
        for (call in calls) {
            val readOnly = isReadOnlyCall(call)
            emit(AgentEvent.ToolStarted(call))
            val result = if (!readOnly) {
                val approved = gate.approve(call)
                if (approved) {
                    tools.execute(call, context)
                } else {
                    ToolResult("Пользователь отклонил действие", isError = true)
                }
            } else {
                tools.execute(call, context)
            }
            results.add(result)
        }
        return results
    }

    private fun isReadOnlyCall(call: ToolCall): Boolean =
        tools.isReadOnly(call.name) && tools.riskOf(call) == ToolRisk.READ_ONLY

    private companion object {
        const val MAX_RETRIES = 3
    }
}
