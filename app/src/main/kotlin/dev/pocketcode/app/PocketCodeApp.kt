package dev.pocketcode.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.room.Room
import dev.pocketcode.app.data.ChatRepository
import dev.pocketcode.app.data.ProviderRepository
import dev.pocketcode.app.data.attachments.AttachmentStore
import dev.pocketcode.app.data.attachments.ReadAttachmentTool
import dev.pocketcode.app.data.attachments.ReadImageTool
import dev.pocketcode.app.data.attachments.VideoFramesTool
import dev.pocketcode.app.data.attachments.VideoInfoTool
import dev.pocketcode.app.data.db.AppDatabase
import dev.pocketcode.app.data.db.DatabaseBackup
import dev.pocketcode.app.data.mcp.McpManager
import dev.pocketcode.app.data.mcp.McpRepository
import dev.pocketcode.app.data.plugins.PluginRepository
import dev.pocketcode.app.data.settings.KeyCipher
import dev.pocketcode.app.data.settings.SettingsStore
import dev.pocketcode.app.data.skills.SkillRepository
import dev.pocketcode.app.data.updates.SharedUpdates
import dev.pocketcode.app.service.AgentService
import dev.pocketcode.app.service.TermuxBridge
import dev.pocketcode.core.agent.AgentLoop
import dev.pocketcode.core.agent.AgentRunner
import dev.pocketcode.core.llm.LlmClient
import dev.pocketcode.core.llm.OpenAiClient
import dev.pocketcode.core.tools.BuildSelfTool
import dev.pocketcode.core.tools.ReadSkillFileTool
import dev.pocketcode.core.tools.RunSkillScriptTool
import dev.pocketcode.core.tools.TermuxTool
import dev.pocketcode.core.tools.ToolRegistry
import dev.pocketcode.core.tools.UseSkillTool
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

class PocketCodeApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        container.scope.launch {
            runCatching { container.mcpManager.refresh() }
        }
    }
}

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val scope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Default) }

    val databaseBackup: DatabaseBackup by lazy {
        DatabaseBackup(
            dbFile = appContext.getDatabasePath("pocketcode.db"),
            backupDir = File(appContext.filesDir, "backups"),
        )
    }

    val database: AppDatabase by lazy {
        runCatching { databaseBackup.backupIfNeeded(AppDatabase.VERSION) }
        Room.databaseBuilder(appContext, AppDatabase::class.java, "pocketcode.db")
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
            )
            .build()
    }

    val keyCipher: KeyCipher by lazy { KeyCipher() }

    val settingsStore: SettingsStore by lazy { SettingsStore(appContext) }

    val providerRepository: ProviderRepository by lazy {
        ProviderRepository(database.providerDao(), keyCipher, settingsStore)
    }

    val chatRepository: ChatRepository by lazy {
        ChatRepository(database.chatDao())
    }

    val okHttpClient: OkHttpClient by lazy { OkHttpClient() }

    val mcpRepository: McpRepository by lazy { McpRepository(database.mcpDao(), keyCipher) }

    val llmClient: LlmClient by lazy { OpenAiClient(okHttpClient) }

    val attachmentStore: AttachmentStore by lazy { AttachmentStore(appContext) }

    val termuxBridge: TermuxBridge by lazy { TermuxBridge(appContext) }

    val isDevBuild: Boolean by lazy { appContext.packageName.endsWith(".dev") }

    val skillRepository: SkillRepository by lazy { SkillRepository(appContext) }

    val pluginRepository: PluginRepository by lazy {
        PluginRepository(appContext, skillRepository, mcpRepository)
    }

    val toolRegistry: ToolRegistry by lazy {
        val tools = buildList {
            add(UseSkillTool { workspace -> skillRepository.availableSkills(workspace) })
            add(ReadSkillFileTool { workspace, skill, path ->
                skillRepository.readSkillFile(workspace, skill, path)
            })
            add(RunSkillScriptTool { workspace, skill, path, args ->
                skillRepository.runSkillScript(workspace, skill, path, args)
            })
            add(ReadImageTool(attachmentStore))
            add(ReadAttachmentTool(attachmentStore))
            add(VideoInfoTool(attachmentStore))
            add(VideoFramesTool(attachmentStore))
            add(TermuxTool(termuxBridge) { settingsStore.settings.first().termuxEnabled })
            if (isDevBuild) {
                add(
                    BuildSelfTool(
                        executor = termuxBridge,
                        repoPath = { settingsStore.settings.first().repoPath },
                        sharedUpdatesDir = SharedUpdates.dir(),
                        isDevBuild = true,
                    ),
                )
            }
        }
        ToolRegistry.default(tools)
    }

    val mcpManager: McpManager by lazy {
        @Suppress("DEPRECATION")
        val bridgeDir = File(Environment.getExternalStorageDirectory(), "PocketCode/.pocketcode/termux-mcp")
        McpManager(mcpRepository, okHttpClient, toolRegistry, termuxBridge, bridgeDir)
    }

    val agentRunner: AgentRunner by lazy {
        val now = { System.currentTimeMillis() }
        val newId = { UUID.randomUUID().toString() }
        val loop = AgentLoop(
            llm = llmClient,
            tools = toolRegistry,
            now = now,
            newId = newId,
        )
        AgentRunner(
            loop = loop,
            store = chatRepository,
            config = providerRepository,
            scope = scope,
            now = now,
            newId = newId,
            onStart = {
                ContextCompat.startForegroundService(
                    appContext,
                    Intent(appContext, AgentService::class.java),
                )
            },
            riskOf = { call -> toolRegistry.riskOf(call) },
            availableSkills = { workspace -> skillRepository.availableSkills(workspace) },
        )
    }
}
