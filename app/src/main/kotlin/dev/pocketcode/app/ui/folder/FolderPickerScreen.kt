package dev.pocketcode.app.ui.folder

import android.content.Context
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.pocketcode.app.R
import dev.pocketcode.app.data.settings.SettingsStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val STORAGE_ROOT = "/storage/emulated/0"

data class FolderPickerUiState(
    val currentPath: String = STORAGE_ROOT,
    val folders: List<String> = emptyList(),
    val canGoUp: Boolean = false,
    val noAccess: Boolean = false,
    val showCreateDialog: Boolean = false,
    val createError: String? = null,
)

class FolderPickerViewModel(
    private val appContext: Context,
    private val settingsStore: SettingsStore,
) : ViewModel() {
    private val _uiState = MutableStateFlow(FolderPickerUiState())
    val uiState: StateFlow<FolderPickerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val last = settingsStore.settings.first().lastWorkspace
            val initial = if (isAtOrInsideRoot(File(last).absolutePath)) last else STORAGE_ROOT
            loadFolder(initial)
        }
    }

    private fun isAtOrInsideRoot(path: String): Boolean =
        path == STORAGE_ROOT || path.startsWith("$STORAGE_ROOT/")

    private fun canGoUp(path: String): Boolean {
        if (path == STORAGE_ROOT || !isAtOrInsideRoot(path)) return false
        val parent = File(path).parentFile?.absolutePath ?: return false
        return parent == STORAGE_ROOT || parent.startsWith("$STORAGE_ROOT/")
    }

    private suspend fun loadFolder(path: String) {
        val dir = File(path)
        val entries = withContext(Dispatchers.IO) {
            if (!dir.exists()) dir.mkdirs()
            dir.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith(".") }
                ?.sortedBy { it.name.lowercase() }
                ?.map { it.name }
        }
        _uiState.update {
            it.copy(
                currentPath = dir.absolutePath,
                folders = entries ?: emptyList(),
                canGoUp = canGoUp(dir.absolutePath),
                noAccess = entries == null,
            )
        }
    }

    fun openFolder(name: String) {
        val current = _uiState.value.currentPath
        viewModelScope.launch { loadFolder(File(current, name).absolutePath) }
    }

    fun goUp() {
        val current = _uiState.value.currentPath
        if (!canGoUp(current)) return
        val parent = File(current).parentFile ?: return
        viewModelScope.launch { loadFolder(parent.absolutePath) }
    }

    fun showCreateDialog() {
        _uiState.update { it.copy(showCreateDialog = true, createError = null) }
    }

    fun dismissCreateDialog() {
        _uiState.update { it.copy(showCreateDialog = false, createError = null) }
    }

    fun createFolder(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed == ".." || trimmed == ".") {
            _uiState.update { it.copy(createError = appContext.getString(R.string.folder_name_invalid)) }
            return
        }
        val current = _uiState.value.currentPath
        viewModelScope.launch {
            val target = withContext(Dispatchers.IO) {
                val dir = File(current, trimmed)
                when {
                    dir.isDirectory -> dir
                    dir.mkdirs() -> dir
                    else -> null
                }
            }
            if (target == null) {
                _uiState.update { it.copy(createError = appContext.getString(R.string.folder_create_failed)) }
            } else {
                _uiState.update { it.copy(showCreateDialog = false, createError = null) }
                loadFolder(current)
            }
        }
    }

    suspend fun selectCurrent(): String {
        val path = _uiState.value.currentPath
        settingsStore.update { it.copy(lastWorkspace = path) }
        return path
    }
}

@Composable
fun FolderPickerScreen(
    viewModel: FolderPickerViewModel,
    onBack: () -> Unit,
    onSelected: (String) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.folder_title)) },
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
            Text(
                text = uiState.currentPath,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (uiState.noAccess) {
                Text(
                    text = stringResource(R.string.folder_no_access),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (uiState.canGoUp) {
                        item {
                            FolderRow(
                                name = stringResource(R.string.folder_up),
                                onClick = viewModel::goUp,
                            )
                        }
                    }
                    items(uiState.folders, key = { it }) { folder ->
                        FolderRow(name = folder, onClick = { viewModel.openFolder(folder) })
                    }
                    if (uiState.folders.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.folder_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = viewModel::showCreateDialog,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.folder_create))
                }
                Button(
                    onClick = {
                        scope.launch {
                            val path = viewModel.selectCurrent()
                            onSelected(path)
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.folder_select))
                }
            }
        }
    }

    if (uiState.showCreateDialog) {
        var name by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = viewModel::dismissCreateDialog,
            title = { Text(stringResource(R.string.folder_create)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.folder_name)) },
                        singleLine = true,
                    )
                    uiState.createError?.let { error ->
                        Spacer(Modifier.heightIn(min = 4.dp))
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.createFolder(name) }) {
                    Text(stringResource(R.string.folder_create_action))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissCreateDialog) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun FolderRow(name: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_folder),
            contentDescription = null,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(text = name, style = MaterialTheme.typography.bodyLarge)
    }
}
