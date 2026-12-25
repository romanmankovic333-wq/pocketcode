package dev.pocketcode.app.ui.skills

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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pocketcode.app.R
import dev.pocketcode.app.data.skills.SkillRow
import dev.pocketcode.core.skills.Skill

@Composable
fun SkillsScreen(
    viewModel: SkillsViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showPaste by rememberSaveable { mutableStateOf(false) }
    var pasteText by rememberSaveable { mutableStateOf("") }
    var showLibrary by rememberSaveable { mutableStateOf(false) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importFromUri(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.skills_title)) },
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = viewModel::importFromWorkspace,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.skills_import)) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.skills_choose_file)) }
                        OutlinedButton(
                            onClick = { showPaste = true },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.skills_paste)) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = viewModel::scanDevice,
                            enabled = !uiState.scanning,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.skills_scan_device)) }
                        OutlinedButton(
                            onClick = { showLibrary = true },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.skills_library)) }
                    }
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
            if (uiState.found.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.skills_found, uiState.found.size),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = viewModel::importAllFound,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.skills_import_all)) }
                    }
                }
                items(uiState.found, key = { "found_${it.sourcePath}" }) { skill ->
                    FoundSkillCard(skill, onImport = { viewModel.importFound(skill) })
                    HorizontalDivider()
                }
            }
            item {
                Text(
                    text = stringResource(R.string.skills_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (uiState.rows.isEmpty() && !uiState.loading) {
                item {
                    Text(
                        text = stringResource(R.string.skills_empty),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                items(uiState.rows, key = { it.skill.sourcePath }) { row ->
                    SkillCard(
                        row = row,
                        onToggle = { viewModel.setEnabled(row, !row.enabled) },
                        onTrust = { viewModel.trust(row) },
                        onDelete = { viewModel.delete(row) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    if (showPaste) {
        AlertDialog(
            onDismissRequest = { showPaste = false },
            title = { Text(stringResource(R.string.skills_paste_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.skills_paste_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp),
                        maxLines = 12,
                        placeholder = { Text("---\nname: ...\ndescription: ...\n---\n...") },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (pasteText.isNotBlank()) {
                            viewModel.importText(pasteText)
                            pasteText = ""
                            showPaste = false
                        }
                    },
                    enabled = pasteText.isNotBlank(),
                ) { Text(stringResource(R.string.skills_paste_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showPaste = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    uiState.pendingArchive?.let { archive ->
        AlertDialog(
            onDismissRequest = viewModel::cancelArchive,
            title = { Text(stringResource(R.string.skills_zip_title, archive.size)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    archive.forEach { imported ->
                        Text(
                            text = "${imported.folderName} (${imported.files.size} файлов)",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmArchive) {
                    Text(stringResource(R.string.skills_zip_import_all))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelArchive) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (showLibrary) {
        AlertDialog(
            onDismissRequest = { showLibrary = false },
            title = { Text(stringResource(R.string.skills_library_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (uiState.bundled.isEmpty()) {
                        Text(stringResource(R.string.skills_library_empty))
                    } else {
                        uiState.bundled.forEach { name ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(name, modifier = Modifier.weight(1f))
                                TextButton(
                                    onClick = {
                                        viewModel.installBundled(name)
                                        showLibrary = false
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) { Text(stringResource(R.string.skills_install)) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLibrary = false }) { Text(stringResource(R.string.ok)) }
            },
        )
    }
}

@Composable
private fun FoundSkillCard(skill: Skill, onImport: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(text = skill.name, style = MaterialTheme.typography.titleSmall)
        if (skill.isValid) {
            Text(text = skill.description, style = MaterialTheme.typography.bodySmall, maxLines = 3)
        } else {
            Text(
                text = stringResource(R.string.skills_invalid, skill.error.orEmpty()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Text(
            text = skill.sourcePath,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onImport,
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.skills_import_one)) }
    }
}

@Composable
private fun SkillCard(
    row: SkillRow,
    onToggle: () -> Unit,
    onTrust: () -> Unit,
    onDelete: () -> Unit,
) {
    val skill = row.skill
    val extras = skill.files.filter { it != "SKILL.md" }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(text = skill.name, style = MaterialTheme.typography.titleMedium)
        if (skill.isValid && skill.description.isNotBlank()) {
            Text(text = skill.description, style = MaterialTheme.typography.bodySmall)
        }
        if (!skill.isValid) {
            Text(
                text = stringResource(R.string.skills_invalid, skill.error.orEmpty()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (extras.isNotEmpty()) {
            Text(
                text = stringResource(R.string.skills_files, extras.joinToString(", ")),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(R.string.skills_source, skill.sourcePath),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val status = when {
            !skill.isValid -> stringResource(R.string.skills_status_invalid)
            row.changed -> stringResource(R.string.skills_status_changed)
            row.trusted && row.enabled -> stringResource(R.string.skills_status_trusted)
            row.trusted && !row.enabled -> stringResource(R.string.skills_status_disabled)
            else -> stringResource(R.string.skills_status_untrusted)
        }
        Text(
            text = status,
            style = MaterialTheme.typography.labelMedium,
            color = if (row.trusted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (skill.isValid) {
                if (!row.trusted) {
                    Button(
                        onClick = onTrust,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.skills_trust)) }
                }
                if (row.trusted) {
                    TextButton(
                        onClick = onToggle,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            stringResource(
                                if (row.enabled) R.string.skills_disable else R.string.skills_enable,
                            ),
                        )
                    }
                }
            }
            if (row.inAppStorage) {
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.skills_delete)) }
            }
        }
    }
}
