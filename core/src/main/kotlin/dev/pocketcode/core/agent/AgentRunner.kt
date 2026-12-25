package dev.pocketcode.core.agent

import dev.pocketcode.core.llm.LlmClient
import dev.pocketcode.core.llm.LlmException
import dev.pocketcode.core.model.ApprovalMode
import dev.pocketcode.core.model.Attachment
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.model.Role
import dev.pocketcode.core.model.ToolCall
import dev.pocketcode.core.skills.Skill
import dev.pocketcode.core.tools.TodoItem
import dev.pocketcode.core.tools.ToolRegistry
import dev.pocketcode.core.tools.ToolRisk
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SessionInfo(val id: String, val title: String, val workspacePath: String, val providerId: String?)

data class RunConfig(
    val provider: ProviderConfig,
    val apiKey: String,
    val approvalMode: ApprovalMode,
    val maxSteps: Int,
    /** Максимальный риск, который AUTO одобряет без вопроса. Высокие риски всегда вручную. */
    val maxAutoRisk: ToolRisk = ToolRisk.WRITE,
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

data class RunState(
    val sessionId: String? = null,
    val running: Boolean = false,
    val liveText: String = "",
    val liveReasoning: String = "",
    val activeTools: List<ToolCall> = emptyList(),
    val pendingApproval: ToolCall? = null,
    val pendingRisk: ToolRisk? = null,
    val notice: String? = null,
    val error: String? = null,
)

class AgentRunner(
    private val loop: AgentLoop,
    private val store: ChatStore,
    private val config: RunConfigSource,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val newId: () -> String,
    private val onStart: () -> Unit,
    private val riskOf: (ToolCall) -> ToolRisk = { ToolRisk.WRITE },
    private val policy: ApprovalPolicy = ApprovalPolicy(),
    private val availableSkills: suspend (File) -> List<Skill> = { emptyList() },
) {
    private val _state = MutableStateFlow(RunState())
    val state: StateFlow<RunState> = _state.asStateFlow()

    private val todosBySession = ConcurrentHashMap<String, MutableStateFlow<List<TodoItem>>>()
    private val startLock = Any()
    private val approvalLock = Any()
    private var job: Job? = null
    private var approvalDeferred: CompletableDeferred<Boolean>? = null
    private var approvalCallId: String? = null

    private fun todosFlow(sessionId: String): MutableStateFlow<List<TodoItem>> =
        todosBySession.getOrPut(sessionId) { MutableStateFlow(emptyList()) }

    fun todos(sessionId: String): StateFlow<List<TodoItem>> = todosFlow(sessionId)

    fun start(sessionId: String, text: String, attachments: List<Attachment> = emptyList()): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) return false
        val content = trimmed.ifEmpty { "Опиши вложение" }
        synchronized(startLock) {
            if (_state.value.running) return false
            _state.value = RunState(sessionId = sessionId, running = true)
            job = scope.launch(start = CoroutineStart.LAZY) {
                runSession(sessionId, content, attachments)
            }
        }
        try {
            onStart()
        } catch (e: Exception) {
            synchronized(startLock) {
                job?.cancel()
                job = null
            }
            _state.update { it.copy(running = false, error = e.message ?: "Не удалось запустить сервис") }
            return false
        }
        synchronized(startLock) {
            job?.start()
        }
        return true
    }

    fun cancel() {
        val current = synchronized(startLock) { job }
        current?.cancel()
    }

    fun resolveApproval(callId: String, approved: Boolean) {
        val deferred = synchronized(approvalLock) {
            if (approvalDeferred != null && approvalCallId == callId) approvalDeferred else null
        }
        deferred?.complete(approved)
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private suspend fun runSession(sessionId: String, text: String, attachments: List<Attachment>) {
        try {
            val session = store.session(sessionId)
                ?: throw IllegalStateException("Чат не найден")
            val existing = store.messages(sessionId)
            val userMessage = ChatMessage(
                id = newId(),
                role = Role.USER,
                content = text,
                createdAt = now(),
                attachments = attachments,
            )
            store.append(sessionId, userMessage)
            if (existing.isEmpty()) {
                val title = text.replace(Regex("\\s+"), " ").trim().take(40)
                store.rename(sessionId, title)
            }

            val cfg = config.load(session.providerId)
            val workspace = ensureWorkspace(session.workspacePath)
            if (workspace == null) {
                _state.update {
                    it.copy(
                        error = "Нет доступа к папке ${session.workspacePath}. Выдайте доступ к файлам в настройках",
                    )
                }
                return
            }

            val skills = try {
                availableSkills(workspace)
            } catch (e: Exception) {
                emptyList()
            }
            val input = AgentInput(
                provider = cfg.provider,
                apiKey = cfg.apiKey,
                history = existing + userMessage,
                workspace = workspace,
                todos = todosFlow(sessionId),
                maxSteps = cfg.maxSteps,
                skills = skills,
                sessionId = sessionId,
            )
            loop.run(
                input = input,
                gate = { call -> approve(cfg.approvalMode, cfg.maxAutoRisk, call) },
                emit = { event -> handleEvent(sessionId, event) },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: LlmException) {
            _state.update { it.copy(error = e.message ?: "Ошибка модели") }
        } catch (e: IllegalStateException) {
            _state.update { it.copy(error = e.message ?: "Ошибка состояния") }
        } catch (e: IOException) {
            _state.update { it.copy(error = e.message ?: "Ошибка ввода-вывода") }
        } catch (e: Exception) {
            _state.update { it.copy(error = "Внутренняя ошибка: ${e.javaClass.simpleName}") }
        } finally {
            withContext(NonCancellable) {
                finishRun(sessionId)
            }
        }
    }

    private fun ensureWorkspace(path: String): File? {
        val dir = File(path)
        if (dir.exists()) return dir.takeIf { it.isDirectory }
        return if (dir.mkdirs()) dir else null
    }

    private suspend fun handleEvent(sessionId: String, event: AgentEvent) {
        when (event) {
            is AgentEvent.TextDelta -> _state.update {
                it.copy(liveText = it.liveText + event.delta, notice = null)
            }
            is AgentEvent.ReasoningDelta -> _state.update {
                it.copy(liveReasoning = it.liveReasoning + event.delta, notice = null)
            }
            is AgentEvent.MessageCommitted -> {
                val message = event.message
                store.append(sessionId, message)
                _state.update { current ->
                    val remaining = if (message.role == Role.TOOL) {
                        current.activeTools.filterNot { it.id == message.toolCallId }
                    } else {
                        current.activeTools
                    }
                    current.copy(
                        liveText = "",
                        liveReasoning = "",
                        activeTools = remaining,
                    )
                }
            }
            is AgentEvent.ToolStarted -> _state.update {
                it.copy(activeTools = it.activeTools + event.call)
            }
            is AgentEvent.Retrying -> _state.update {
                it.copy(notice = "Повтор запроса ${event.attempt}: ${event.reason}")
            }
            is AgentEvent.Finished -> {
                if (event.reason == FinishReason.MAX_STEPS) {
                    _state.update {
                        it.copy(
                            notice = "Достигнут предел шагов. Напишите «продолжай», чтобы агент работал дальше",
                        )
                    }
                }
            }
        }
    }

    private suspend fun approve(mode: ApprovalMode, maxAutoRisk: ToolRisk, call: ToolCall): Boolean {
        val baseRisk = riskOf(call)
        if (!policy.requiresApproval(mode, maxAutoRisk, baseRisk, call.argumentsJson)) return true
        val risk = policy.effectiveRisk(baseRisk, call.argumentsJson)
        val deferred = CompletableDeferred<Boolean>()
        synchronized(approvalLock) {
            approvalCallId = call.id
            approvalDeferred = deferred
        }
        _state.update { it.copy(pendingApproval = call, pendingRisk = risk) }
        return try {
            deferred.await()
        } finally {
            synchronized(approvalLock) {
                if (approvalDeferred === deferred) {
                    approvalDeferred = null
                    approvalCallId = null
                }
            }
            _state.update { current ->
                if (current.pendingApproval?.id == call.id) {
                    current.copy(pendingApproval = null, pendingRisk = null)
                } else {
                    current
                }
            }
        }
    }

    private suspend fun finishRun(sessionId: String) {
        val current = _state.value
        if (current.liveText.isNotEmpty()) {
            val partial = ChatMessage(
                id = newId(),
                role = Role.ASSISTANT,
                content = current.liveText + "\n\n[остановлено]",
                createdAt = now(),
                reasoning = current.liveReasoning.takeIf { it.isNotEmpty() },
            )
            try {
                store.append(sessionId, partial)
            } catch (e: Exception) {
                // Keep resetting the run state even if saving the partial answer failed.
            }
        }
        _state.update {
            it.copy(
                running = false,
                liveText = "",
                liveReasoning = "",
                activeTools = emptyList(),
                pendingApproval = null,
                pendingRisk = null,
            )
        }
    }
}
