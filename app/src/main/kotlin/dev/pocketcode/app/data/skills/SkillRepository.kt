package dev.pocketcode.app.data.skills

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.pocketcode.core.skills.Skill
import dev.pocketcode.core.skills.SkillRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SkillRecord(
    val trusted: Boolean = false,
    val enabled: Boolean = false,
    val sha256: String = "",
    val source: String = "",
    val updatedAt: Long = 0,
)

data class SkillRow(
    val skill: Skill,
    val enabled: Boolean,
    /** Доверие актуально, только если sha256 файла совпадает с сохранённым. */
    val trusted: Boolean,
    /** Файл менялся после доверия — доверие сброшено. */
    val changed: Boolean,
    val inAppStorage: Boolean,
)

private val Context.skillsDataStore: DataStore<Preferences> by preferencesDataStore(name = "skills")

class SkillRepository(
    context: Context,
    private val appSkillsRoot: File = File(context.applicationContext.filesDir, "skills"),
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun workspaceRoot(path: String): File = File(path, SKILLS_DIR)

    private fun key(name: String) = stringPreferencesKey("skill_$name")

    private suspend fun records(): Map<String, SkillRecord> {
        val prefs = appContext.skillsDataStore.data.first()
        val result = mutableMapOf<String, SkillRecord>()
        for ((prefKey, value) in prefs.asMap()) {
            val name = prefKey.name.removePrefix("skill_")
            val text = value as? String ?: continue
            runCatching { json.decodeFromString<SkillRecord>(text) }.getOrNull()?.let { result[name] = it }
        }
        return result
    }

    private suspend fun updateRecord(name: String, transform: (SkillRecord) -> SkillRecord) {
        appContext.skillsDataStore.edit { prefs ->
            val prefKey = key(name)
            val stored = prefs[prefKey]
            val existing = stored?.let {
                runCatching { json.decodeFromString<SkillRecord>(it) }.getOrNull()
            } ?: SkillRecord()
            prefs[prefKey] = json.encodeToString(transform(existing))
        }
    }

    suspend fun listSkills(workspacePath: String): List<SkillRow> {
        val skills = SkillRegistry(listOf(workspaceRoot(workspacePath), appSkillsRoot)).scan()
        val recs = records()
        return skills.map { skill ->
            val rec = recs[skill.name]
            SkillRow(
                skill = skill,
                enabled = rec?.enabled ?: false,
                trusted = rec != null && rec.trusted && rec.sha256 == skill.sha256,
                changed = rec != null && rec.trusted && rec.sha256 != skill.sha256,
                inAppStorage = isUnderApp(skill.sourcePath),
            )
        }
    }

    suspend fun availableSkills(workspace: File): List<Skill> {
        val skills = SkillRegistry(listOf(File(workspace, SKILLS_DIR), appSkillsRoot)).scan()
        val recs = records()
        return skills.filter { skill ->
            val rec = recs[skill.name] ?: return@filter false
            skill.isValid && rec.enabled && rec.trusted && rec.sha256 == skill.sha256
        }
    }

    suspend fun trust(skill: Skill) {
        updateRecord(skill.name) { record ->
            record.copy(
                trusted = true,
                enabled = true,
                sha256 = skill.sha256,
                source = skill.sourcePath,
                updatedAt = now(),
            )
        }
    }

    suspend fun setEnabled(skill: Skill, enabled: Boolean) {
        updateRecord(skill.name) { it.copy(enabled = enabled) }
    }

    suspend fun delete(skill: Skill): Boolean {
        if (!isUnderApp(skill.sourcePath)) return false
        val file = File(skill.sourcePath)
        val dir = file.parentFile
        file.delete()
        if (dir != null && dir.parentFile == appSkillsRoot) dir.delete()
        appContext.skillsDataStore.edit { prefs -> prefs.remove(key(skill.name)) }
        return true
    }

    suspend fun importFromWorkspace(workspacePath: String): Int {
        val sourceRoot = workspaceRoot(workspacePath)
        if (!sourceRoot.isDirectory) return 0
        var imported = 0
        val dirs = sourceRoot.listFiles { file -> file.isDirectory }?.sortedBy { it.name }.orEmpty()
        for (dir in dirs) {
            val sourceFile = File(dir, "SKILL.md")
            if (!sourceFile.isFile) continue
            val safeName = dir.name
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .takeIf { it.isNotBlank() && it != "." && it != ".." }
                ?: continue
            try {
                val targetDir = File(appSkillsRoot, safeName)
                if (!targetDir.exists()) targetDir.mkdirs()
                sourceFile.copyTo(File(targetDir, "SKILL.md"), overwrite = true)
                imported++
            } catch (e: Exception) {
                // Пропускаем файл, который не удалось скопировать.
            }
        }
        return imported
    }

    private fun isUnderApp(sourcePath: String): Boolean {
        val prefix = appSkillsRoot.absolutePath + File.separator
        return sourcePath.startsWith(prefix)
    }

    companion object {
        const val SKILLS_DIR = ".pocketcode/skills"
    }
}
