package dev.pocketcode.app.ui.mcp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pocketcode.app.R
import dev.pocketcode.app.data.mcp.McpServerStatus
import dev.pocketcode.app.data.mcp.McpServerUi
import dev.pocketcode.core.mcp.McpTransport
import dev.pocketcode.core.tools.ToolRisk

@Composable
fun McpScreen(
    viewModel: McpViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.mcp_title)) },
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                OutlinedButton(
                    onClick = viewModel::startAdd,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.mcp_add)) }
            }
            uiState.notice?.let { notice ->
                item {
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            uiState.error?.let { error ->
                item {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            item {
                Text(
                    text = stringResource(R.string.mcp_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (uiState.servers.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.mcp_empty),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                items(uiState.servers, key = { it.id }) { server ->
                    ServerCard(
                        server = server,
                        status = uiState.statuses[server.id],
                        onToggle = { viewModel.toggle(server, it) },
                        onTest = { viewModel.test(server) },
                        onEdit = { viewModel.startEdit(server) },
                        onDelete = { viewModel.delete(server) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    uiState.editing?.let { edit ->
        AlertDialog(
            onDismissRequest = viewModel::cancelEdit,
            title = {
                Text(
                    stringResource(
                        if (edit.isNew) R.string.mcp_new_title else R.string.mcp_edit_title,
                    ),
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = edit.name,
                        onValueChange = { value ->
                            viewModel.updateEditing { it.copy(name = value, error = null) }
                        },
                        label = { Text(stringResource(R.string.mcp_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.mcp_transport),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = edit.transport == McpTransport.HTTP_SSE,
                            onClick = {
                                viewModel.updateEditing {
                                    it.copy(transport = McpTransport.HTTP_SSE, error = null)
                                }
                            },
                            label = { Text(stringResource(R.string.mcp_transport_http)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                        FilterChip(
                            selected = edit.transport == McpTransport.STDIO,
                            onClick = {
                                viewModel.updateEditing {
                                    it.copy(transport = McpTransport.STDIO, error = null)
                                }
                            },
                            label = { Text(stringResource(R.string.mcp_transport_stdio)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    if (edit.transport == McpTransport.STDIO) {
                        OutlinedTextField(
                            value = edit.command,
                            onValueChange = { value ->
                                viewModel.updateEditing { it.copy(command = value, error = null) }
                            },
                            label = { Text(stringResource(R.string.mcp_command)) },
                            supportingText = { Text(stringResource(R.string.mcp_command_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        OutlinedTextField(
                            value = edit.url,
                            onValueChange = { value ->
                                viewModel.updateEditing { it.copy(url = value, error = null) }
                            },
                            label = { Text(stringResource(R.string.mcp_url)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = edit.authHeader,
                            onValueChange = { value ->
                                viewModel.updateEditing { it.copy(authHeader = value) }
                            },
                            label = { Text(stringResource(R.string.mcp_auth_header)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = edit.tokenInput.orEmpty(),
                            onValueChange = { value ->
                                viewModel.updateEditing { it.copy(tokenInput = value) }
                            },
                            label = { Text(stringResource(R.string.mcp_token)) },
                            visualTransformation = PasswordVisualTransformation(),
                            supportingText = if (edit.hasToken && edit.tokenInput == null) {
                                { Text(stringResource(R.string.mcp_token_hint)) }
                            } else {
                                null
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                            viewModel.updateEditing { it.copy(enabled = !it.enabled) }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.mcp_enabled),
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = edit.enabled,
                            onCheckedChange = { value ->
                                viewModel.updateEditing { it.copy(enabled = value) }
                            },
                        )
                    }
                    Text(
                        text = stringResource(R.string.mcp_risk),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = edit.risk == ToolRisk.WRITE,
                            onClick = { viewModel.updateEditing { it.copy(risk = ToolRisk.WRITE) } },
                            label = { Text(stringResource(R.string.risk_write)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                        FilterChip(
                            selected = edit.risk == ToolRisk.SHELL,
                            onClick = { viewModel.updateEditing { it.copy(risk = ToolRisk.SHELL) } },
                            label = { Text(stringResource(R.string.risk_shell)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    edit.error?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::saveEditing) {
                    Text(stringResource(R.string.provider_save))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelEdit) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun ServerCard(
    server: McpServerUi,
    status: McpServerStatus?,
    onToggle: (Boolean) -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = server.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (server.transport == McpTransport.STDIO) {
                        stringResource(R.string.mcp_stdio_command, server.command.orEmpty())
                    } else {
                        server.url
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = server.enabled, onCheckedChange = onToggle)
        }
        Text(
            text = stringResource(
                if (server.transport == McpTransport.STDIO) {
                    R.string.mcp_transport_stdio
                } else {
                    R.string.mcp_transport_http
                },
            ) + " · " + stringResource(
                if (server.risk == ToolRisk.SHELL) R.string.risk_shell else R.string.risk_write,
            ) + " · " + stringResource(
                if (server.hasToken) R.string.mcp_token_set else R.string.mcp_no_token,
            ) + " · " + stringResource(R.string.mcp_tool_prefix, server.name),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val statusText = when {
            status == null -> stringResource(R.string.mcp_not_checked)
            status.loading -> stringResource(R.string.mcp_checking)
            status.error != null -> stringResource(R.string.mcp_error, status.error)
            else -> stringResource(
                R.string.mcp_tools_found,
                status.tools.size,
                if (status.tools.isEmpty()) "" else ": " + status.tools.joinToString(", ") { it.name },
            )
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.bodySmall,
            color = if (status?.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onTest,
                enabled = status?.loading != true,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.mcp_test)) }
            TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.mcp_edit))
            }
            TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.skills_delete))
            }
        }
    }
}
