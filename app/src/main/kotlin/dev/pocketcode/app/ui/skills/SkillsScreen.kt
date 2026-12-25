package dev.pocketcode.app.ui.skills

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pocketcode.app.R
import dev.pocketcode.app.data.skills.SkillRow

@Composable
fun SkillsScreen(
    viewModel: SkillsViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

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
                OutlinedButton(
                    onClick = viewModel::importFromWorkspace,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.skills_import))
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
}

@Composable
private fun SkillCard(
    row: SkillRow,
    onToggle: () -> Unit,
    onTrust: () -> Unit,
    onDelete: () -> Unit,
) {
    val skill = row.skill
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
