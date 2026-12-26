package dev.pocketcode.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.pocketcode.app.AppContainer
import dev.pocketcode.app.ui.chat.ChatViewModel
import dev.pocketcode.app.ui.chat.ChatScreen
import dev.pocketcode.app.ui.folder.FolderPickerScreen
import dev.pocketcode.app.ui.folder.FolderPickerViewModel
import dev.pocketcode.app.ui.mcp.McpScreen
import dev.pocketcode.app.ui.mcp.McpViewModel
import dev.pocketcode.app.ui.plugins.PluginsScreen
import dev.pocketcode.app.ui.plugins.PluginsViewModel
import dev.pocketcode.app.ui.sessions.SessionsScreen
import dev.pocketcode.app.ui.sessions.SessionsViewModel
import dev.pocketcode.app.ui.settings.ProviderEditScreen
import dev.pocketcode.app.ui.settings.ProviderEditViewModel
import dev.pocketcode.app.ui.settings.SettingsScreen
import dev.pocketcode.app.ui.settings.SettingsViewModel
import dev.pocketcode.app.ui.skills.SkillsScreen
import dev.pocketcode.app.ui.skills.SkillsViewModel
import kotlinx.coroutines.flow.StateFlow

const val RESULT_FOLDER_KEY = "selected_folder"

object Routes {
    const val SESSIONS = "sessions"
    const val SETTINGS = "settings"
    const val SKILLS = "skills"
    const val MCP = "mcp"
    const val PLUGINS = "plugins"
    const val FOLDER = "folder"
    const val CHAT_PATTERN = "chat/{sessionId}"
    const val PROVIDER_PATTERN = "provider/{providerId}"

    fun chat(sessionId: String): String = "chat/${Uri.encode(sessionId)}"
    fun provider(providerId: String): String = "provider/${Uri.encode(providerId)}"
}

fun hasFileAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
    }

fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

@Composable
fun rememberRequestFileAccess(onResult: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { onResult() }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
            runCatching { context.startActivity(intent) }
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                ),
            )
        }
    }
}

fun <VM : ViewModel> viewModelFactory(create: () -> VM): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = create() as T
    }

@Composable
fun AppNav(container: AppContainer) {
    val navController = rememberNavController()
    val appContext = LocalContext.current.applicationContext

    NavHost(navController = navController, startDestination = Routes.SESSIONS) {
        composable(Routes.SESSIONS) { backStackEntry ->
            val viewModel: SessionsViewModel = viewModel(
                factory = viewModelFactory {
                    SessionsViewModel(
                        appContext,
                        container.chatRepository,
                        container.providerRepository,
                        container.settingsStore,
                    )
                },
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(uiState.navigateToNewProvider) {
                if (uiState.navigateToNewProvider) {
                    viewModel.consumeNavigateToNewProvider()
                    navController.navigate(Routes.provider(ProviderEditViewModel.NEW_ID))
                }
            }
            LaunchedEffect(uiState.navigateToFolder) {
                if (uiState.navigateToFolder) {
                    viewModel.consumeNavigateToFolder()
                    navController.navigate(Routes.FOLDER)
                }
            }
            LaunchedEffect(uiState.createdSessionId) {
                val id = uiState.createdSessionId
                if (id != null) {
                    viewModel.consumeCreatedSession()
                    navController.navigate(Routes.chat(id))
                }
            }

            val folderResultFlow: StateFlow<String?> =
                backStackEntry.savedStateHandle.getStateFlow(RESULT_FOLDER_KEY, null)
            val folderResult by folderResultFlow.collectAsStateWithLifecycle()
            LaunchedEffect(folderResult) {
                val path = folderResult
                if (path != null) {
                    backStackEntry.savedStateHandle[RESULT_FOLDER_KEY] = null
                    viewModel.onFolderSelected(path)
                }
            }

            SessionsScreen(
                uiState = uiState,
                onNewChat = viewModel::onNewChat,
                onOpenSession = { id -> navController.navigate(Routes.chat(id)) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onRefreshAccess = viewModel::refreshAccess,
                onDeleteRequest = viewModel::requestDelete,
                onDeleteConfirm = viewModel::confirmDelete,
                onDeleteCancel = viewModel::cancelDelete,
                onDismissError = viewModel::clearError,
            )
        }

        composable(Routes.SETTINGS) {
            val viewModel: SettingsViewModel = viewModel(
                factory = viewModelFactory {
                    SettingsViewModel(
                        appContext,
                        container.settingsStore,
                        container.providerRepository,
                        container.termuxBridge,
                    )
                },
            )
            SettingsScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onAddProvider = { navController.navigate(Routes.provider(ProviderEditViewModel.NEW_ID)) },
                onEditProvider = { id -> navController.navigate(Routes.provider(id)) },
                onOpenSkills = { navController.navigate(Routes.SKILLS) },
                onOpenMcp = { navController.navigate(Routes.MCP) },
                onOpenPlugins = { navController.navigate(Routes.PLUGINS) },
            )
        }

        composable(Routes.PLUGINS) {
            val viewModel: PluginsViewModel = viewModel(
                factory = viewModelFactory {
                    PluginsViewModel(
                        container.settingsStore,
                        container.chatRepository,
                        container.pluginRepository,
                        container.mcpManager,
                    )
                },
            )
            PluginsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }

        composable(Routes.SKILLS) {
            val viewModel: SkillsViewModel = viewModel(
                factory = viewModelFactory {
                    SkillsViewModel(
                        container.settingsStore,
                        container.skillRepository,
                        container.chatRepository,
                    )
                },
            )
            SkillsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }

        composable(Routes.MCP) {
            val viewModel: McpViewModel = viewModel(
                factory = viewModelFactory {
                    McpViewModel(container.mcpRepository, container.mcpManager)
                },
            )
            McpScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }

        composable(
            route = Routes.PROVIDER_PATTERN,
            arguments = listOf(navArgument("providerId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val providerId = Uri.decode(backStackEntry.arguments?.getString("providerId").orEmpty())
            val viewModel: ProviderEditViewModel = viewModel(
                factory = viewModelFactory {
                    ProviderEditViewModel(
                        appContext,
                        providerId,
                        container.providerRepository,
                        container.llmClient,
                        container.settingsStore,
                    )
                },
            )
            ProviderEditScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }

        composable(Routes.FOLDER) {
            val viewModel: FolderPickerViewModel = viewModel(
                factory = viewModelFactory {
                    FolderPickerViewModel(appContext, container.settingsStore)
                },
            )
            FolderPickerScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onSelected = { path ->
                    navController.previousBackStackEntry?.savedStateHandle?.set(RESULT_FOLDER_KEY, path)
                    navController.popBackStack()
                },
            )
        }

        composable(
            route = Routes.CHAT_PATTERN,
            arguments = listOf(navArgument("sessionId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val sessionId = Uri.decode(backStackEntry.arguments?.getString("sessionId").orEmpty())
            val viewModel: ChatViewModel = viewModel(
                factory = viewModelFactory {
                    ChatViewModel(
                        sessionId,
                        container.chatRepository,
                        container.agentRunner,
                        container.attachmentStore,
                        container.settingsStore,
                    )
                },
            )
            ChatScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
        }
    }
}
