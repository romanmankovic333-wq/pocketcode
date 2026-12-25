package dev.pocketcode.app.data.plugins

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.pocketcode.app.data.mcp.McpRepository
import dev.pocketcode.app.data.skills.SkillRepository
import dev.pocketcode.core.mcp.McpTransport
import dev.pocketcode.core.plugins.PluginArchive
import dev.pocketcode.core.plugins.PluginException
import dev.pocketcode.core.plugins.PluginPackage
import dev.pocketcode.core.skills.SkillFiles
import dev.pocketcode.core.tools.ToolRisk
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class PluginRecord(
    val folder: String,
    val name: String,
    val version: String,
    val description: String,
    val sha256: String,
    val source: String,
    val installedAt: Long = 0,
    val skillFolders: List<String> = emptyList(),
    val trustedSkillNames: List<String> = emptyList(),
    val mcpServerIds: List<String> = emptyList(),
)

data class PluginPreview(
    val packageInfo: PluginPackage,
    val source: String,
)

private val Context.pluginsDataStore: DataStore<Preferences> by preferencesDataStore(name = "plugins")

class PluginRepository(
    context: Context,
    private val skillRepository: SkillRepository,
    private val mcpRepository: McpRepository,
    private val pluginsRoot: File = File(context.applicationContext.filesDir, "plugins"),
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun observeInstalled(): Flow<List<PluginRecord>> =
        appContext.pluginsDataStore.data.map { prefs -> decodeRecords(prefs) }

    suspend fun installed(): List<PluginRecord> =
        decodeRecords(appContext.pluginsDataStore.data.first())

    private fun decodeRecords(prefs: Preferences): List<PluginRecord> =
        prefs.asMap().mapNotNull { (key, value) ->
            if (!key.name.startsWith("plugin_")) return@mapNotNull null
            val text = value as? String ?: return@mapNotNull null
            runCatching { json.decodeFromString<PluginRecord>(text) }.getOrNull()
        }.sortedBy { it.name.lowercase() }

    private fun key(folder: String) = stringPreferencesKey("plugin_$folder")

    suspend fun parseUri(uri: Uri): PluginPreview = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver
        val displayName = runCatching {
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull() ?: "plugin.zip"
        val mime = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
        val looksZip = displayName.lowercase().endsWith(".zip") || mime.contains("zip")
        if (!looksZip) throw PluginException("Выберите ZIP-архив плагина (plugin.json + skills/ + mcp.json)")
        val pkg = resolver.openInputStream(uri)?.use { input ->
            PluginArchive.readZip(input, displayName)
        } ?: throw PluginException("Не удалось открыть файл")
        PluginPreview(pkg, displayName)
    }

    suspend fun loadFromWorkspace(workspacePath: String): List<PluginPreview> = withContext(Dispatchers.IO) {
        val workspace = File(workspacePath)
        val result = mutableListOf<PluginPreview>()
        if (File(workspace, "plugin.json").isFile) {
            result.add(PluginPreview(PluginArchive.readDirectory(workspace), workspace.absolutePath))
        }
        val root = File(workspace, ".pocketcode/plugins")
        val dirs = root.listFiles { file -> file.isDirectory }?.sortedBy { it.name }.orEmpty()
        for (dir in dirs) {
            if (!File(dir, "plugin.json").isFile) continue
            try {
                result.add(PluginPreview(PluginArchive.readDirectory(dir), dir.absolutePath))
            } catch (e: PluginException) {
                // Битый плагин пропускаем, остальные можно установить.
            }
        }
        result
    }

    suspend fun install(preview: PluginPreview): PluginRecord = withContext(Dispatchers.IO) {
        val pkg = preview.packageInfo
        val folder = PluginArchive.sanitizeFolder(pkg.manifest.name)
        val existing = installed().firstOrNull { it.folder == folder }
        if (existing != null) deleteInternal(existing)
        val target = File(pluginsRoot, folder)
        val temp = File(pluginsRoot, "$folder.tmp")
        if (temp.exists()) temp.deleteRecursively()
        temp.mkdirs()
        try {
            for ((rel, bytes) in pkg.files) {
                val safe = SkillFiles.safeRelativePath(rel)
                    ?: throw PluginException("Некорректный путь файла в плагине: $rel")
                val out = File(temp, safe)
                out.parentFile?.mkdirs()
                out.writeBytes(bytes)
            }
            if (target.exists()) target.deleteRecursively()
            if (!temp.renameTo(target)) throw PluginException("Не удалось сохранить плагин")
        } catch (e: Exception) {
            temp.deleteRecursively()
            throw if (e is PluginException) e else PluginException("Не удалось сохранить плагин: ${e.message ?: "ошибка"}")
        }

        val skillFolders = pkg.skills.map { PluginArchive.sanitizeFolder(it.folderName) }
        val trustedNames = runCatching { skillRepository.saveAndTrustImported(pkg.skills) }.getOrDefault(emptyList())
        val mcpIds = mutableListOf<String>()
        try {
            for (server in pkg.mcpServers) {
                val transport = if (server.transport == "stdio") McpTransport.STDIO else McpTransport.HTTP_SSE
                val id = UUID.randomUUID().toString()
                mcpRepository.save(
                    id = id,
                    name = server.name,
                    url = server.url,
                    authHeader = server.authHeader,
                    tokenInput = server.token,
                    enabled = server.enabled,
                    timeoutSeconds = server.timeoutSeconds,
                    risk = if (server.risk == "SHELL") ToolRisk.SHELL else ToolRisk.WRITE,
                    transport = transport,
                    command = if (transport == McpTransport.STDIO) server.command else null,
                )
                mcpIds.add(id)
            }
        } catch (e: Exception) {
            for (id in mcpIds) runCatching { mcpRepository.delete(id) }
            runCatching { skillRepository.deleteByFolders(skillFolders) }
            target.deleteRecursively()
            throw PluginException("Не удалось установить MCP-серверы плагина: ${e.message ?: "ошибка"}")
        }

        val record = PluginRecord(
            folder = folder,
            name = pkg.manifest.name,
            version = pkg.manifest.version,
            description = pkg.manifest.description,
            sha256 = pkg.sha256,
            source = preview.source,
            installedAt = now(),
            skillFolders = skillFolders,
            trustedSkillNames = trustedNames,
            mcpServerIds = mcpIds,
        )
        appContext.pluginsDataStore.edit { prefs -> prefs[key(folder)] = json.encodeToString(record) }
        record
    }

    suspend fun delete(record: PluginRecord) = withContext(Dispatchers.IO) {
        deleteInternal(record)
    }

    private suspend fun deleteInternal(record: PluginRecord) {
        val target = File(pluginsRoot, record.folder)
        if (target.exists() && !target.deleteRecursively()) {
            throw PluginException("Не удалось удалить файлы плагина")
        }
        runCatching { skillRepository.deleteByFolders(record.skillFolders) }
        for (id in record.mcpServerIds) runCatching { mcpRepository.delete(id) }
        appContext.pluginsDataStore.edit { prefs -> prefs.remove(key(record.folder)) }
    }

    suspend fun findWorkspacePath(): String {
        @Suppress("DEPRECATION")
        return Environment.getExternalStorageDirectory()?.absolutePath.orEmpty()
    }
}
