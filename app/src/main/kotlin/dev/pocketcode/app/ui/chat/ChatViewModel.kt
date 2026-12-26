package dev.pocketcode.app.ui.chat

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.pocketcode.app.data.ChatRepository
import dev.pocketcode.app.data.attachments.AttachmentStore
import dev.pocketcode.app.data.db.SessionEntity
import dev.pocketcode.app.data.settings.CHAT_TEXT_SCALE_DEFAULT
import dev.pocketcode.app.data.settings.SettingsStore
import dev.pocketcode.app.data.settings.sanitizeChatTextScale
import dev.pocketcode.core.agent.AgentRunner
import dev.pocketcode.core.agent.RunState
import dev.pocketcode.core.model.Attachment
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.Role
import dev.pocketcode.core.model.ToolCall
import dev.pocketcode.core.tools.TodoItem
import dev.pocketcode.core.tools.ToolRisk
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ChatAction {
    data class Send(val text: String, val attachments: List<Attachment> = emptyList()) : ChatAction
    data object Stop : ChatAction
    data class Approve(val callId: String) : ChatAction
    data class Deny(val callId: String) : ChatAction
    data object DismissError : ChatAction
}

data class ToolRun(
    val call: ToolCall,
    val result: ChatMessage?,
    val running: Boolean,
)

sealed interface ChatItem {
    val key: String

    data class Message(override val key: String, val message: ChatMessage) : ChatItem
    data class ToolRunItem(override val key: String, val run: ToolRun) : ChatItem
}

data class ChatUiState(
    val sessionId: String = "",
    val title: String = "",
    val folderName: String = "",
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
    val cachedTokens: Long = 0,
    val items: List<ChatItem> = emptyList(),
    val todos: List<TodoItem> = emptyList(),
    val liveText: String = "",
    val liveReasoning: String = "",
    val running: Boolean = false,
    val runningInOtherSession: Boolean = false,
    val pendingApproval: ToolCall? = null,
    val pendingApprovalRisk: ToolRisk? = null,
    val pendingAttachments: List<Attachment> = emptyList(),
    val notice: String? = null,
    val error: String? = null,
    val chatTextScale: Float = CHAT_TEXT_SCALE_DEFAULT,
) {
    val cachePercent: Int?
        get() {
            if (promptTokens <= 0 || cachedTokens <= 0) return null
            val percent = ((cachedTokens * 100 + promptTokens / 2) / promptTokens).toInt()
            return percent.takeIf { it > 0 }
        }
}

private data class ExtraUi(
    val liveText: String,
    val liveReasoning: String,
    val todos: List<TodoItem>,
    val pendingAttachments: List<Attachment>,
    val attachError: String?,
)

@OptIn(FlowPreview::class)
class ChatViewModel(
    private val sessionId: String,
    private val chatRepository: ChatRepository,
    private val agentRunner: AgentRunner,
    private val attachmentStore: AttachmentStore,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    private val pendingAttachments = MutableStateFlow<List<Attachment>>(emptyList())
    private val attachError = MutableStateFlow<String?>(null)
    private val chatScaleDraft = MutableStateFlow<Float?>(null)
    @Volatile
    private var savedChatScale = CHAT_TEXT_SCALE_DEFAULT
    private var chatScaleSaveJob: Job? = null

    private val chatScaleFlow = combine(settingsStore.settings, chatScaleDraft) { settings, draft ->
        sanitizeChatTextScale(draft ?: settings.chatTextScale)
    }

    init {
        viewModelScope.launch {
            settingsStore.settings.collect { savedChatScale = it.chatTextScale }
        }
    }

    private val liveFlow = agentRunner.state
        .map { state ->
            if (state.sessionId == sessionId) state.liveText to state.liveReasoning else "" to ""
        }
        .sample(60)

    private val extraFlow = combine(
        liveFlow,
        agentRunner.todos(sessionId),
        pendingAttachments,
        attachError,
    ) { live, todos, pending, error ->
        ExtraUi(live.first, live.second, todos, pending, error)
    }

    val uiState: StateFlow<ChatUiState> = combine(
        chatRepository.observeMessages(sessionId),
        chatRepository.observeSession(sessionId),
        agentRunner.state,
        extraFlow,
        chatScaleFlow,
    ) { messages, session, runnerState, extra, chatTextScale ->
        buildUiState(
            messages = messages,
            session = session,
            runnerState = runnerState,
            sampledLiveText = extra.liveText,
            sampledLiveReasoning = extra.liveReasoning,
            todos = extra.todos,
            pendingAttachments = extra.pendingAttachments,
            attachError = extra.attachError,
            chatTextScale = chatTextScale,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        ChatUiState(sessionId = sessionId),
    )

    private fun buildUiState(
        messages: List<ChatMessage>,
        session: SessionEntity?,
        runnerState: RunState,
        sampledLiveText: String,
        sampledLiveReasoning: String,
        todos: List<TodoItem>,
        pendingAttachments: List<Attachment>,
        attachError: String?,
        chatTextScale: Float,
    ): ChatUiState {
        val own = runnerState.sessionId == sessionId
        val resultByCall = messages
            .filter { it.role == Role.TOOL && it.toolCallId != null }
            .associateBy { it.toolCallId!! }
        val allCallIds = messages
            .filter { it.role == Role.ASSISTANT }
            .flatMap { it.toolCalls }
            .map { it.id }
            .toSet()
        val activeIds = if (own) {
            runnerState.activeTools.map { it.id }.toSet() +
                setOfNotNull(runnerState.pendingApproval?.id)
        } else {
            emptySet()
        }

        val items = mutableListOf<ChatItem>()
        val seenCallIds = mutableSetOf<String>()
        for (message in messages) {
            when (message.role) {
                Role.USER -> items.add(ChatItem.Message(message.id, message))
                Role.ASSISTANT -> {
                    if (message.content.isNotEmpty() || !message.reasoning.isNullOrEmpty()) {
                        items.add(ChatItem.Message(message.id, message))
                    }
                    for (call in message.toolCalls) {
                        seenCallIds.add(call.id)
                        val result = resultByCall[call.id]
                        val running = result == null && own &&
                            (call.id in activeIds || runnerState.running)
                        items.add(
                            ChatItem.ToolRunItem(
                                key = "tool_${call.id}",
                                run = ToolRun(call = call, result = result, running = running),
                            ),
                        )
                    }
                }
                Role.TOOL -> {
                    if (message.toolCallId == null || message.toolCallId !in allCallIds) {
                        items.add(ChatItem.Message(message.id, message))
                    }
                }
                Role.SYSTEM -> Unit
            }
        }
        if (own) {
            for (call in runnerState.activeTools) {
                if (call.id !in seenCallIds) {
                    seenCallIds.add(call.id)
                    items.add(
                        ChatItem.ToolRunItem(
                            key = "tool_${call.id}",
                            run = ToolRun(call = call, result = resultByCall[call.id], running = true),
                        ),
                    )
                }
            }
        }

        val liveText = if (own) sampledLiveText else ""
        val liveReasoning = if (own) sampledLiveReasoning else ""
        return ChatUiState(
            sessionId = sessionId,
            title = session?.title.orEmpty(),
            folderName = session?.workspacePath?.let { File(it).name.ifBlank { it } }.orEmpty(),
            promptTokens = session?.promptTokens ?: 0,
            completionTokens = session?.completionTokens ?: 0,
            cachedTokens = session?.cachedTokens ?: 0,
            items = items,
            todos = todos,
            liveText = liveText,
            liveReasoning = liveReasoning,
            running = own && runnerState.running,
            runningInOtherSession = runnerState.running && !own,
            pendingApproval = if (own) runnerState.pendingApproval else null,
            pendingApprovalRisk = if (own) runnerState.pendingRisk else null,
            pendingAttachments = pendingAttachments,
            notice = if (own) runnerState.notice else null,
            error = (if (own) runnerState.error else null) ?: attachError,
            chatTextScale = chatTextScale,
        )
    }

    fun setChatTextScale(scale: Float) {
        val safe = sanitizeChatTextScale(scale)
        chatScaleDraft.value = safe
        chatScaleSaveJob?.cancel()
        chatScaleSaveJob = viewModelScope.launch {
            delay(250)
            settingsStore.update { it.copy(chatTextScale = safe) }
            savedChatScale = safe
            if (chatScaleDraft.value == safe) chatScaleDraft.value = null
        }
    }

    fun zoomChatText(zoomChange: Float) {
        if (zoomChange.isNaN() || zoomChange <= 0f || zoomChange == 1f) return
        val current = chatScaleDraft.value ?: savedChatScale
        setChatTextScale(current * zoomChange)
    }

    fun attach(uri: Uri) {
        viewModelScope.launch {
            try {
                val attachment = withContext(Dispatchers.IO) { attachmentStore.importUri(sessionId, uri) }
                pendingAttachments.update { it + attachment }
                attachError.value = null
            } catch (e: Exception) {
                attachError.value = e.message ?: "Не удалось прикрепить файл"
            }
        }
    }

    fun removeAttachment(id: String) {
        val removed = pendingAttachments.value.firstOrNull { it.id == id }
        pendingAttachments.update { list -> list.filterNot { it.id == id } }
        if (removed != null) {
            viewModelScope.launch(Dispatchers.IO) { attachmentStore.delete(removed) }
        }
    }

    fun onAction(action: ChatAction) {
        when (action) {
            is ChatAction.Send -> {
                val text = action.text.trim()
                if (text.isEmpty() && action.attachments.isEmpty()) return
                if (agentRunner.start(sessionId, text, action.attachments)) {
                    pendingAttachments.value = emptyList()
                }
            }
            ChatAction.Stop -> agentRunner.cancel()
            is ChatAction.Approve -> agentRunner.resolveApproval(action.callId, true)
            is ChatAction.Deny -> agentRunner.resolveApproval(action.callId, false)
            ChatAction.DismissError -> {
                agentRunner.clearError()
                attachError.value = null
            }
        }
    }
}
