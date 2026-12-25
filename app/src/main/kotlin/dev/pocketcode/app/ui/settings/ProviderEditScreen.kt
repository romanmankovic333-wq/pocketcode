package dev.pocketcode.app.ui.settings

import android.view.WindowManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pocketcode.app.R
import dev.pocketcode.app.ui.findActivity

@Composable
fun ProviderEditScreen(
    viewModel: ProviderEditViewModel,
    onBack: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    LaunchedEffect(uiState.saved) {
        if (uiState.saved) {
            viewModel.consumeSaved()
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (uiState.isNew) R.string.provider_new_title else R.string.provider_edit_title,
                        ),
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
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = false,
                    onClick = { viewModel.applyTemplate(ProviderTemplate.DEEPSEEK) },
                    label = { Text(stringResource(R.string.template_deepseek)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                FilterChip(
                    selected = false,
                    onClick = { viewModel.applyTemplate(ProviderTemplate.OPENAI) },
                    label = { Text(stringResource(R.string.template_openai)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                FilterChip(
                    selected = false,
                    onClick = { viewModel.applyTemplate(ProviderTemplate.LOCAL) },
                    label = { Text(stringResource(R.string.template_local)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }

            OutlinedTextField(
                value = uiState.name,
                onValueChange = viewModel::updateName,
                label = { Text(stringResource(R.string.provider_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = uiState.baseUrl,
                onValueChange = viewModel::updateBaseUrl,
                label = { Text(stringResource(R.string.provider_base_url)) },
                isError = uiState.baseUrlError != null,
                supportingText = uiState.baseUrlError?.let { error -> { Text(error) } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = uiState.model,
                onValueChange = viewModel::updateModel,
                label = { Text(stringResource(R.string.provider_model)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = uiState.apiKeyInput,
                onValueChange = viewModel::updateApiKey,
                label = { Text(stringResource(R.string.provider_api_key)) },
                visualTransformation = PasswordVisualTransformation(),
                supportingText = when {
                    uiState.hasStoredKey && uiState.apiKeyInput.isEmpty() -> {
                        { Text(stringResource(R.string.provider_api_key_hint)) }
                    }
                    else -> null
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (uiState.hasStoredKey || uiState.apiKeyInput.isNotEmpty()) {
                OutlinedButton(
                    onClick = viewModel::deleteKey,
                    enabled = !uiState.saving && !uiState.testing,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.provider_delete_key))
                }
            }
            OutlinedTextField(
                value = uiState.contextWindow,
                onValueChange = viewModel::updateContextWindow,
                label = { Text(stringResource(R.string.provider_context)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = uiState.maxOutputTokens,
                onValueChange = viewModel::updateMaxOutput,
                label = { Text(stringResource(R.string.provider_max_output)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = uiState.temperature,
                onValueChange = viewModel::updateTemperature,
                label = { Text(stringResource(R.string.provider_temperature)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { viewModel.updateParallelToolCalls(!uiState.parallelToolCalls) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.provider_parallel),
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = uiState.parallelToolCalls,
                    onCheckedChange = viewModel::updateParallelToolCalls,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { viewModel.updateEchoReasoning(!uiState.echoReasoning) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.provider_echo_reasoning),
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = uiState.echoReasoning,
                    onCheckedChange = viewModel::updateEchoReasoning,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { viewModel.updateVision(!uiState.vision) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.provider_vision),
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = uiState.vision,
                    onCheckedChange = viewModel::updateVision,
                )
            }
            OutlinedTextField(
                value = uiState.extraBodyJson,
                onValueChange = viewModel::updateExtraBodyJson,
                label = { Text(stringResource(R.string.provider_extra_json)) },
                isError = uiState.extraBodyError != null,
                supportingText = uiState.extraBodyError?.let { error -> { Text(error) } },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )

            uiState.formError?.let { error ->
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            uiState.testResult?.let { result ->
                Text(
                    text = result,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = viewModel::testConnection,
                    enabled = !uiState.testing && !uiState.saving,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (uiState.testing) R.string.provider_testing else R.string.provider_test,
                        ),
                    )
                }
                Button(
                    onClick = viewModel::save,
                    enabled = !uiState.saving && !uiState.testing,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.provider_save))
                }
            }
            Spacer(Modifier.width(1.dp))
        }
    }
}
