package dev.pocketcode.app.ui.plugins

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pocketcode.app.R
import dev.pocketcode.app.data.plugins.PluginPreview
import dev.pocketcode.app.data.plugins.PluginRecord

@Composable
fun PluginsScreen(
    viewModel: PluginsViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importFromUri(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.plugins_title)) },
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
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.plugins_choose_zip)) }
                        OutlinedButton(
                            onClick = viewModel::importFromWorkspace,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.plugins_from_workspace)) }
                    }
                    Text(
                        text = stringResource(R.string.plugins_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
            if (uiState.installed.isEmpty() && !uiState.loading) {
                item {
                    Text(
                        text = stringResource(R.string.plugins_empty),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                items(uiState.installed, key = { it.folder }) { record ->
                    PluginCard(record, onDelete = { viewModel.requestDelete(record) })
                    HorizontalDivider()
                }
            }
        }
    }

    uiState.pending.let { pending ->
        if (pending.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = viewModel::cancelPending,
                title = { Text(stringResource(R.string.plugins_preview_title, pending.size)) },
                text = {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(pending) { preview ->
                            PluginPreviewItem(preview)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = viewModel::confirmInstall) {
                        Text(stringResource(R.string.plugins_trust_install))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::cancelPending) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
    }

    uiState.deleting?.let { record ->
        AlertDialog(
            onDismissRequest = viewModel::cancelDelete,
            title = { Text(stringResource(R.string.plugins_delete_title)) },
            text = { Text(stringResource(R.string.plugins_delete_text, record.name)) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDelete) {
                    Text(stringResource(R.string.skills_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelDelete) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun PluginPreviewItem(preview: PluginPreview) {
    val pkg = preview.packageInfo
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "${pkg.manifest.name} ${pkg.manifest.version}",
            style = MaterialTheme.typography.titleSmall,
        )
        if (pkg.manifest.description.isNotBlank()) {
            Text(text = pkg.manifest.description, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            text = stringResource(
                R.string.plugins_preview_skills,
                pkg.skills.size,
                pkg.skills.joinToString(", ") { it.folderName },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(
                R.string.plugins_preview_mcp,
                pkg.mcpServers.size,
                pkg.mcpServers.joinToString(", ") { it.name },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.plugins_preview_files, pkg.files.size, pkg.sha256.take(16)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.plugins_preview_source, preview.source),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.plugins_preview_warning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun PluginCard(record: PluginRecord, onDelete: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${record.name} ${record.version}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onDelete,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.skills_delete)) }
        }
        if (record.description.isNotBlank()) {
            Text(text = record.description, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            text = stringResource(R.string.plugins_installed_skills, record.trustedSkillNames.size, record.trustedSkillNames.joinToString(", ")),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.plugins_installed_mcp, record.mcpServerIds.size),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.plugins_preview_source, record.source),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
