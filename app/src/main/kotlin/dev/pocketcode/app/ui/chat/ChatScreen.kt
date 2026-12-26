package dev.pocketcode.app.ui.chat

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pocketcode.app.R
import dev.pocketcode.core.model.AttachmentKind
import dev.pocketcode.core.tools.TodoStatus
import dev.pocketcode.core.tools.ToolRisk
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val onAction = viewModel::onAction
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var draft by rememberSaveable { mutableStateOf("") }
    var notificationAsked by rememberSaveable { mutableStateOf(false) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.attach(uri)
    }

    val showLive = uiState.running && (uiState.liveText.isNotEmpty() || uiState.liveReasoning.isNotEmpty())
    val totalItems = uiState.items.size + if (showLive) 1 else 0

    val atBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            info.totalItemsCount == 0 ||
                (last != null &&
                    last.index == info.totalItemsCount - 1 &&
                    last.offset + last.size <= info.viewportEndOffset + 8)
        }
    }
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to atBottom }.collect { (scrolling, bottom) ->
            if (scrolling) follow = bottom
        }
    }
    LaunchedEffect(totalItems, uiState.liveText.length, uiState.liveReasoning.length) {
        if (follow && totalItems > 0) {
            listState.scrollToItem(totalItems - 1)
        }
    }

    fun send() {
        val text = draft
        val attachments = uiState.pendingAttachments
        if ((text.isBlank() && attachments.isEmpty()) || uiState.runningInOtherSession) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationAsked) {
            notificationAsked = true
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        onAction(ChatAction.Send(text, attachments))
        draft = ""
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = uiState.title.ifBlank { stringResource(R.string.chat_fallback_title) },
                                maxLines = 1,
                            )
                            Text(
                                text = uiState.folderName,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
                val cachePercent = uiState.cachePercent
                val tokenLine = if (cachePercent != null) {
                    stringResource(
                        R.string.token_line_cache,
                        uiState.promptTokens,
                        uiState.completionTokens,
                        cachePercent,
                    )
                } else {
                    stringResource(
                        R.string.token_line,
                        uiState.promptTokens,
                        uiState.completionTokens,
                    )
                }
                Text(
                    text = tokenLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
        ) {
            uiState.error?.let { error ->
                val closeDescription = stringResource(R.string.cd_close)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { onAction(ChatAction.DismissError) },
                        modifier = Modifier.semantics { contentDescription = closeDescription },
                    ) {
                        Text("✕", color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }

            val chatScale = uiState.chatTextScale
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.count { it.pressed } >= 2) {
                                    val zoom = event.calculateZoom()
                                    if (zoom != 1f) {
                                        viewModel.zoomChatText(zoom)
                                        event.changes.forEach { if (it.pressed) it.consume() }
                                    }
                                }
                                if (event.changes.none { it.pressed }) break
                            }
                        }
                    },
            ) {
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, density.fontScale * chatScale),
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(uiState.items, key = { it.key }) { item ->
                            when (item) {
                                is ChatItem.Message -> ChatMessageItem(item.message)
                                is ChatItem.ToolRunItem -> ToolRunItemRow(item)
                            }
                        }
                        if (showLive) {
                            item(key = "live") {
                                AssistantContent(
                                    content = uiState.liveText,
                                    reasoning = uiState.liveReasoning.ifEmpty { null },
                                )
                            }
                        }
                    }
                }
                if (!atBottom && totalItems > 0) {
                    Button(
                        onClick = {
                            follow = true
                            scope.launch {
                                if (totalItems > 0) listState.animateScrollToItem(totalItems - 1)
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.scroll_down))
                    }
                }
            }

            uiState.notice?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            if (uiState.todos.isNotEmpty()) {
                PlanSection(uiState.todos)
            }

            if (uiState.pendingAttachments.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        uiState.pendingAttachments.forEach { attachment ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = attachment.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        modifier = Modifier.padding(start = 8.dp),
                                    )
                                    IconButton(
                                        onClick = { viewModel.removeAttachment(attachment.id) },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Text("✕", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    if (uiState.pendingAttachments.any { it.kind == AttachmentKind.IMAGE }) {
                        Text(
                            text = stringResource(R.string.attachment_vision_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            uiState.pendingApproval?.let { call ->
                ApprovalPanel(
                    toolName = call.name,
                    risk = uiState.pendingApprovalRisk,
                    argument = primaryArgument(call.argumentsJson),
                    onDeny = { onAction(ChatAction.Deny(call.id)) },
                    onApprove = { onAction(ChatAction.Approve(call.id)) },
                )
            }

            if (uiState.runningInOtherSession) {
                Text(
                    text = stringResource(R.string.running_in_other_chat),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                IconButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_attach),
                        contentDescription = stringResource(R.string.cd_attach),
                    )
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    enabled = !uiState.runningInOtherSession,
                    placeholder = { Text(stringResource(R.string.input_placeholder)) },
                    maxLines = 6,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                if (uiState.running) {
                    FilledIconButton(
                        onClick = { onAction(ChatAction.Stop) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_stop),
                            contentDescription = stringResource(R.string.cd_stop),
                        )
                    }
                } else {
                    FilledIconButton(
                        onClick = { send() },
                        enabled = (draft.isNotBlank() || uiState.pendingAttachments.isNotEmpty()) &&
                            !uiState.runningInOtherSession,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_send),
                            contentDescription = stringResource(R.string.cd_send),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanSection(todos: List<dev.pocketcode.core.tools.TodoItem>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val done = todos.count { it.status == TodoStatus.DONE }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.plan_summary, done, todos.size),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            Text(if (expanded) "▾" else "▸")
        }
        if (expanded) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                todos.forEach { item ->
                    val prefix = when (item.status) {
                        TodoStatus.DONE -> "✓"
                        TodoStatus.IN_PROGRESS -> "▸"
                        TodoStatus.PENDING -> "○"
                    }
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(prefix, modifier = Modifier.padding(end = 8.dp))
                        Text(item.text, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun riskLabel(risk: ToolRisk?): String = when (risk) {
    ToolRisk.READ_ONLY -> stringResource(R.string.risk_read_only)
    ToolRisk.WRITE -> stringResource(R.string.risk_write)
    ToolRisk.SHELL -> stringResource(R.string.risk_shell)
    ToolRisk.TERMUX_ADMIN -> stringResource(R.string.risk_termux_admin)
    ToolRisk.SELF_MODIFY -> stringResource(R.string.risk_self_modify)
    null -> stringResource(R.string.risk_write)
}

@Composable
private fun ApprovalPanel(
    toolName: String,
    risk: ToolRisk?,
    argument: String,
    onDeny: () -> Unit,
    onApprove: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp),
    ) {
        Text(
            text = stringResource(R.string.approval_request_title, toolName),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = stringResource(R.string.approval_risk_line, riskLabel(risk)),
            style = MaterialTheme.typography.labelMedium,
        )
        if (risk == ToolRisk.TERMUX_ADMIN || risk == ToolRisk.SELF_MODIFY) {
            Text(
                text = stringResource(R.string.approval_high_risk_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.heightIn(min = 4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 140.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = argument,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
        }
        Spacer(Modifier.heightIn(min = 8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onDeny,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.deny))
            }
            Button(
                onClick = onApprove,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.approve))
            }
        }
    }
}
