package dev.pocketcode.app.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pocketcode.app.R
import dev.pocketcode.app.data.settings.CHAT_TEXT_SCALE_DEFAULT
import dev.pocketcode.app.data.settings.CHAT_TEXT_SCALE_MAX
import dev.pocketcode.app.data.settings.CHAT_TEXT_SCALE_MIN
import dev.pocketcode.app.data.settings.formatChatTextScale
import dev.pocketcode.app.ui.rememberRequestFileAccess
import dev.pocketcode.core.model.ApprovalMode
import dev.pocketcode.core.termux.TermuxProtocol
import dev.pocketcode.core.tools.ToolRisk

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onAddProvider: () -> Unit,
    onEditProvider: (String) -> Unit,
    onOpenSkills: () -> Unit,
    onOpenMcp: () -> Unit,
    onOpenPlugins: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showPackagesDialog by remember { mutableStateOf(false) }
    var repoPathInput by remember(uiState.repoPath) { mutableStateOf(uiState.repoPath) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshSystemStatus()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val requestFileAccess = rememberRequestFileAccess(onResult = viewModel::refreshSystemStatus)
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { viewModel.refreshSystemStatus() }
    val termuxPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { viewModel.checkTermux() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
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
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_providers),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (uiState.providers.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.settings_no_providers),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                items(uiState.providers) { provider ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable { viewModel.selectProvider(provider.id) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = provider.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "${provider.model} · ${provider.baseUrl}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                            )
                        }
                        if (provider.id == uiState.activeProviderId) {
                            Icon(
                                painter = painterResource(R.drawable.ic_check),
                                contentDescription = stringResource(R.string.cd_check),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        }
                        TextButton(
                            onClick = { onEditProvider(provider.id) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.settings_edit_provider))
                        }
                    }
                }
            }
            item {
                OutlinedButton(
                    onClick = onAddProvider,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_add_provider))
                }
            }

            item {
                OutlinedButton(
                    onClick = onOpenSkills,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.settings_skills))
                }
            }
            item {
                OutlinedButton(
                    onClick = onOpenMcp,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.settings_mcp))
                }
            }
            item {
                OutlinedButton(
                    onClick = onOpenPlugins,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.settings_plugins))
                }
            }
            item {
                Column {
                    Text(
                        text = stringResource(R.string.settings_termux),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { viewModel.setTermuxEnabled(!uiState.termuxEnabled) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.termux_enabled),
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = uiState.termuxEnabled,
                            onCheckedChange = viewModel::setTermuxEnabled,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = uiState.termuxStatus ?: stringResource(R.string.termux_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.termuxStatus?.startsWith("Ошибка") == true) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    TermuxProtocol.PERMISSION_RUN_COMMAND,
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    viewModel.checkTermux()
                                } else {
                                    termuxPermissionLauncher.launch(TermuxProtocol.PERMISSION_RUN_COMMAND)
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.termux_check)) }
                    }
                    Text(
                        text = stringResource(R.string.termux_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(
                        onClick = { showPackagesDialog = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.termux_recommended_packages)) }
                }
            }

            item { HorizontalDivider() }

            item {
                Text(
                    text = stringResource(R.string.settings_approval),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = uiState.approvalMode == ApprovalMode.ASK,
                        onClick = { viewModel.setApprovalMode(ApprovalMode.ASK) },
                        label = { Text(stringResource(R.string.approval_ask)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                    FilterChip(
                        selected = uiState.approvalMode == ApprovalMode.AUTO,
                        onClick = { viewModel.setApprovalMode(ApprovalMode.AUTO) },
                        label = { Text(stringResource(R.string.approval_auto)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            item {
                Text(
                    text = stringResource(R.string.approval_auto_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            item {
                Text(
                    text = stringResource(R.string.settings_max_auto_risk),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = uiState.maxAutoRisk == ToolRisk.WRITE,
                        onClick = { viewModel.setMaxAutoRisk(ToolRisk.WRITE) },
                        label = { Text(stringResource(R.string.risk_write)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                    FilterChip(
                        selected = uiState.maxAutoRisk == ToolRisk.SHELL,
                        onClick = { viewModel.setMaxAutoRisk(ToolRisk.SHELL) },
                        label = { Text(stringResource(R.string.risk_shell)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            item {
                Text(
                    text = stringResource(R.string.settings_high_risk_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item { HorizontalDivider() }

            item {
                Column {
                    Text(
                        text = stringResource(R.string.settings_max_steps),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.setMaxSteps(uiState.maxSteps - 1) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("−") }
                        Text(
                            text = uiState.maxSteps.toString(),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        OutlinedButton(
                            onClick = { viewModel.setMaxSteps(uiState.maxSteps + 1) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("+") }
                    }
                }
            }

            item { HorizontalDivider() }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.settings_chat_text_scale),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.settings_chat_text_scale_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Slider(
                            value = uiState.chatTextScale,
                            onValueChange = viewModel::setChatTextScale,
                            valueRange = CHAT_TEXT_SCALE_MIN..CHAT_TEXT_SCALE_MAX,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = formatChatTextScale(uiState.chatTextScale),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.width(56.dp),
                        )
                    }
                    TextButton(
                        onClick = { viewModel.setChatTextScale(CHAT_TEXT_SCALE_DEFAULT) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.settings_chat_text_scale_reset))
                    }
                }
            }

            item { HorizontalDivider() }

            item {
                Column {
                    Text(
                        text = stringResource(R.string.settings_file_access),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(
                                if (uiState.hasFileAccess) R.string.state_granted else R.string.state_not_granted,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        if (!uiState.hasFileAccess) {
                            Button(
                                onClick = requestFileAccess,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.grant_access)) }
                        }
                    }
                }
            }

            item {
                Column {
                    Text(
                        text = stringResource(R.string.settings_notifications),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(
                                if (uiState.notificationsEnabled) R.string.state_enabled else R.string.state_disabled,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        if (viewModel.notificationsSupported() && !uiState.notificationsEnabled) {
                            Button(
                                onClick = {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.action_allow)) }
                        }
                    }
                }
            }

            item {
                Column {
                    Text(
                        text = stringResource(R.string.settings_battery),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(
                                if (uiState.batteryOptimizationIgnored) {
                                    R.string.state_battery_off
                                } else {
                                    R.string.state_battery_on
                                },
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        if (!uiState.batteryOptimizationIgnored) {
                            Button(
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                        Uri.parse("package:${context.packageName}"),
                                    )
                                    runCatching { context.startActivity(intent) }
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.action_disable_battery)) }
                        }
                    }
                }
            }

            item { HorizontalDivider() }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_self_build),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.settings_self_build_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = repoPathInput,
                        onValueChange = { repoPathInput = it },
                        label = { Text(stringResource(R.string.settings_repo_path)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { viewModel.saveRepoPath(repoPathInput) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.settings_repo_save)) }
                        OutlinedButton(
                            onClick = viewModel::installLastGoodDev,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.settings_install_last_good_dev)) }
                    }
                    uiState.repoStatus?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (status.startsWith("Ошибка")) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }

            item { HorizontalDivider() }

            item {
                Text(
                    text = stringResource(R.string.settings_version) + ": ${uiState.appVersion}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }

    if (showPackagesDialog) {
        AlertDialog(
            onDismissRequest = { showPackagesDialog = false },
            title = { Text(stringResource(R.string.termux_recommended_packages)) },
            text = {
                Text(stringResource(R.string.termux_recommended_packages_text))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPackagesDialog = false
                        viewModel.installRecommendedPackages()
                    },
                ) { Text(stringResource(R.string.termux_install_packages)) }
            },
            dismissButton = {
                TextButton(onClick = { showPackagesDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
