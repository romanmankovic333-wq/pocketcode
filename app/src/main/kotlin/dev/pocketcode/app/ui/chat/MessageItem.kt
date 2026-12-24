package dev.pocketcode.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.pocketcode.app.R
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.Role
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

internal fun parseArgumentObject(argumentsJson: String): JsonObject =
    runCatching { Json.parseToJsonElement(argumentsJson).jsonObject }.getOrNull() ?: JsonObject(emptyMap())

internal fun argumentString(argumentsJson: String, key: String): String? {
    val value = parseArgumentObject(argumentsJson)[key] as? JsonPrimitive ?: return null
    return if (value.isString) value.content else null
}

internal fun primaryArgument(argumentsJson: String): String {
    val obj = parseArgumentObject(argumentsJson)
    for (key in listOf("command", "path", "pattern")) {
        val value = obj[key] as? JsonPrimitive
        if (value != null && value.isString) return value.content
    }
    val firstString = obj.values.firstOrNull { it is JsonPrimitive && it.isString } as? JsonPrimitive
    return firstString?.content ?: argumentsJson
}

@Composable
fun ChatMessageItem(message: ChatMessage) {
    when (message.role) {
        Role.USER -> UserMessageBlock(message.content)
        Role.ASSISTANT -> AssistantContent(content = message.content, reasoning = message.reasoning)
        Role.TOOL -> AssistantContent(content = message.content, reasoning = message.reasoning)
        Role.SYSTEM -> Unit
    }
}

@Composable
fun UserMessageBlock(content: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = content,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@Composable
fun AssistantContent(content: String, reasoning: String?) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (!reasoning.isNullOrEmpty()) {
            ReasoningSection(reasoning)
        }
        if (content.isNotEmpty()) {
            MarkdownText(text = content, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ReasoningSection(reasoning: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.reasoning_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(if (expanded) "▾" else "▸", style = MaterialTheme.typography.labelLarge)
        }
        if (expanded) {
            Text(
                text = reasoning,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
fun ToolRunItemRow(item: ChatItem.ToolRunItem) {
    val run = item.run
    var expanded by rememberSaveable(item.key) { mutableStateOf(false) }
    var showAll by rememberSaveable(item.key) { mutableStateOf(false) }
    val mainArg = primaryArgument(run.call.argumentsJson)
    val statusText: String
    val statusColor: androidx.compose.ui.graphics.Color
    when {
        run.result != null && run.result.isError -> {
            statusText = stringResource(R.string.tool_state_error)
            statusColor = MaterialTheme.colorScheme.error
        }
        run.result != null -> {
            statusText = stringResource(R.string.tool_state_done)
            statusColor = MaterialTheme.colorScheme.primary
        }
        run.running -> {
            statusText = stringResource(R.string.tool_state_running)
            statusColor = MaterialTheme.colorScheme.tertiary
        }
        else -> {
            statusText = stringResource(R.string.tool_state_interrupted)
            statusColor = MaterialTheme.colorScheme.error
        }
    }
    val oldValue = argumentString(run.call.argumentsJson, "old_string")
    val newValue = argumentString(run.call.argumentsJson, "new_string")
    val outputText = run.result?.content.orEmpty()
    val isEdit = run.call.name == "edit_file"
    val hasLong = run.call.argumentsJson.length > TRUNCATE_LIMIT ||
        outputText.length > TRUNCATE_LIMIT ||
        (isEdit && ((oldValue?.length ?: 0) > TRUNCATE_LIMIT || (newValue?.length ?: 0) > TRUNCATE_LIMIT))

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { expanded = !expanded }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (expanded) "▾" else "▸", modifier = Modifier.padding(end = 8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = run.call.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = mainArg,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, bottom = 8.dp),
            ) {
                if (isEdit && (oldValue != null || newValue != null)) {
                    if (!oldValue.isNullOrEmpty()) {
                        val shown = if (showAll) oldValue else oldValue.take(TRUNCATE_LIMIT)
                        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                            shown.lines().forEach { line ->
                                Text(
                                    text = "- $line",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                    if (!newValue.isNullOrEmpty()) {
                        val shown = if (showAll) newValue else newValue.take(TRUNCATE_LIMIT)
                        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                            shown.lines().forEach { line ->
                                Text(
                                    text = "+ $line",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.tool_arguments_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (showAll) run.call.argumentsJson else run.call.argumentsJson.take(TRUNCATE_LIMIT),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(6.dp),
                )
                if (outputText.isNotEmpty()) {
                    Spacer(Modifier.heightIn(min = 4.dp))
                    Text(
                        text = stringResource(R.string.tool_output_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (showAll) outputText else outputText.take(TRUNCATE_LIMIT),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(6.dp),
                    )
                }
                if (!showAll && hasLong) {
                    TextButton(
                        onClick = { showAll = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.show_all))
                    }
                }
            }
        }
    }
}

private const val TRUNCATE_LIMIT = 4000
