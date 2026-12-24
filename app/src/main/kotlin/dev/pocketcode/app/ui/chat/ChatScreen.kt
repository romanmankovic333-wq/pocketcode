package dev.pocketcode.app.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.pocketcode.app.R
import dev.pocketcode.app.data.ChatRepository
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.Role
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class ChatUiState(
    val title: String = "",
    val workspacePath: String = "",
    val messages: List<ChatMessage> = emptyList(),
)

class ChatPreviewViewModel(
    sessionId: String,
    chatRepository: ChatRepository,
) : ViewModel() {
    val uiState: StateFlow<ChatUiState> = combine(
        chatRepository.observeSession(sessionId),
        chatRepository.observeMessages(sessionId),
    ) { session, messages ->
        ChatUiState(
            title = session?.title.orEmpty(),
            workspacePath = session?.workspacePath.orEmpty(),
            messages = messages,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ChatUiState())
}

@Composable
fun ChatScreen(
    viewModel: ChatPreviewViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = uiState.title.ifBlank { stringResource(R.string.chat_fallback_title) },
                        maxLines = 1,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_back),
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
        ) {
            val visible = uiState.messages.filter { it.role != Role.SYSTEM }
            if (visible.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.chat_empty))
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                ) {
                    items(visible, key = { it.id }) { message ->
                        ChatMessagePreview(message)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessagePreview(message: ChatMessage) {
    val label = when (message.role) {
        Role.USER -> stringResource(R.string.role_user)
        Role.ASSISTANT -> stringResource(R.string.role_assistant)
        Role.TOOL -> stringResource(R.string.role_tool)
        Role.SYSTEM -> ""
    }
    val body = when {
        message.content.isNotBlank() -> message.content
        message.role == Role.ASSISTANT && message.toolCalls.isNotEmpty() -> {
            stringResource(R.string.chat_tool_calls, message.toolCalls.joinToString(", ") { it.name })
        }
        else -> ""
    }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.heightIn(min = 2.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
