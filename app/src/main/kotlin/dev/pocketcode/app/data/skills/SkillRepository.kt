package dev.pocketcode.app.data.skills

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.pocketcode.core.skills.ImportedSkill
import dev.pocketcode.core.skills.Skill
import dev.pocketcode.core.skills.SkillArchive
import dev.pocketcode.core.skills.SkillArchiveException
import dev.pocketcode.core.skills.SkillFiles
import dev.pocketcode.core.skills.SkillParser
import dev.pocketcode.core.skills.SkillRegistry
import dev.pocketcode.core.tools.ToolResult
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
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
    /** Доверие актуально, только если sha256 всех файлов совпадает с сохранённым. */
    val trusted: Boolean,
    /** Файлы менялись после доверия — доверие сброшено. */
    val changed: Boolean,
    val inAppStorage: Boolean,
)

sealed interface ImportOutcome {
    data class Text(val name: String) : ImportOutcome
    data class Archive(val skills: List<ImportedSkill>) : ImportOutcome
}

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

    suspend fun listSkills(workspacePaths: List<String>): List<SkillRow> {
        val roots = workspacePaths.map { workspaceRoot(it) }.distinct() + appSkillsRoot
        val skills = SkillRegistry(roots).scan()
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
        if (dir != null && dir.parentFile == appSkillsRoot) dir.deleteRecursively()
        appContext.skillsDataStore.edit { prefs -> prefs.remove(key(skill.name)) }
        return true
    }

    suspend fun importFromWorkspace(workspacePath: String): Int = withContext(Dispatchers.IO) {
        val sourceRoot = workspaceRoot(workspacePath)
        if (!sourceRoot.isDirectory) return@withContext 0
        var imported = 0
        val dirs = sourceRoot.listFiles { file -> file.isDirectory }?.sortedBy { it.name }.orEmpty()
        for (dir in dirs) {
            if (!File(dir, "SKILL.md").isFile) continue
            val folder = sanitizeFolder(dir.name)
            try {
                copyDirectory(dir, File(appSkillsRoot, folder))
                imported++
            } catch (e: Exception) {
                // Пропускаем папку, которую не удалось скопировать.
            }
        }
        imported
    }

    suspend fun importText(content: String): ImportOutcome.Text {
        val parsed = SkillParser.parse("imported", content, "text")
        if (!parsed.isValid) throw IllegalArgumentException(parsed.error.orEmpty())
        val folder = sanitizeFolder(parsed.name)
        val target = File(appSkillsRoot, folder)
        if (target.exists()) target.deleteRecursively()
        target.mkdirs()
        File(target, "SKILL.md").writeText(content, Charsets.UTF_8)
        return ImportOutcome.Text(parsed.name)
    }

    suspend fun parseUri(uri: Uri): ImportOutcome = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri) ?: "import"
        val resolver = appContext.contentResolver
        val mime = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
        val looksZip = displayName.lowercase().endsWith(".zip") || mime.contains("zip")
        if (looksZip) {
            val skills = resolver.openInputStream(uri)?.use { input ->
                SkillArchive.readZip(input, fallbackName = displayName)
            } ?: throw SkillArchiveException("Не удалось открыть файл")
            ImportOutcome.Archive(skills)
        } else {
            val text = resolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (out.size() + read > 200_000) throw IllegalArgumentException("Файл слишком большой (максимум 200 КБ)")
                    out.write(buffer, 0, read)
                }
                val bytes = out.toByteArray()
                if (bytes.isEmpty()) throw IllegalArgumentException("Файл пуст")
                String(bytes, Charsets.UTF_8)
            } ?: throw IllegalArgumentException("Не удалось открыть файл")
            importText(text)
        }
    }

    suspend fun saveImportedSkills(skills: List<ImportedSkill>): Int = withContext(Dispatchers.IO) {
        var saved = 0
        for (imported in skills) {
            val folder = sanitizeFolder(imported.folderName)
            val target = File(appSkillsRoot, folder)
            val temp = File(appSkillsRoot, "$folder.tmp")
            try {
                if (temp.exists()) temp.deleteRecursively()
                temp.mkdirs()
                var total = 0L
                for ((rel, bytes) in imported.files) {
                    val safe = SkillFiles.safeRelativePath(rel) ?: continue
                    total += bytes.size
                    if (total > 5L * 1024 * 1024) throw IllegalArgumentException("Скилл слишком большой")
                    val out = File(temp, safe)
                    out.parentFile?.mkdirs()
                    out.writeBytes(bytes)
                }
                if (target.exists()) target.deleteRecursively()
                if (!temp.renameTo(target)) {
                    temp.deleteRecursively()
                    throw IOException("Не удалось сохранить скилл")
                }
                saved++
            } catch (e: Exception) {
                temp.deleteRecursively()
            }
        }
        saved
    }

    suspend fun saveAndTrustImported(skills: List<ImportedSkill>): List<String> = withContext(Dispatchers.IO) {
        saveImportedSkills(skills)
        val folders = skills.map { sanitizeFolder(it.folderName) }.toSet()
        val scanned = SkillRegistry(listOf(appSkillsRoot)).scan()
        val trusted = scanned.filter { skill ->
            skill.isValid && File(skill.sourcePath).parentFile?.name in folders
        }
        trusted.forEach { trust(it) }
        trusted.map { it.name }
    }

    suspend fun deleteByFolders(folders: List<String>): List<String> = withContext(Dispatchers.IO) {
        val wanted = folders.map { sanitizeFolder(it) }.toSet()
        val scanned = SkillRegistry(listOf(appSkillsRoot)).scan()
        val removed = scanned.filter { File(it.sourcePath).parentFile?.name in wanted }
        for (skill in removed) delete(skill)
        removed.map { it.name }
    }

    suspend fun findOnDevice(): List<Skill> = withContext(Dispatchers.IO) {
        val foundDirs = LinkedHashMap<String, File>()
        val start = System.currentTimeMillis()
        var visited = 0
        val stack = ArrayDeque<Pair<File, Int>>()
        @Suppress("DEPRECATION")
        val root = Environment.getExternalStorageDirectory()
        if (root != null) stack.add(root to 0)
        while (stack.isNotEmpty() && visited < 25_000 && foundDirs.size < 150 && System.currentTimeMillis() - start < 20_000) {
            val (dir, depth) = stack.removeLast()
            visited++
            val children = try {
                dir.listFiles()
            } catch (e: SecurityException) {
                null
            } ?: continue
            for (child in children) {
                val name = child.name
                if (child.isDirectory) {
                    if (depth >= 12 || name in SKIP_DIRS) continue
                    stack.add(child to depth + 1)
                } else if (child.isFile && name == "SKILL.md") {
                    val parent = child.parentFile ?: continue
                    val canonical = runCatching { parent.canonicalPath }.getOrDefault(parent.absolutePath)
                    foundDirs[canonical] = parent
                }
            }
        }
        foundDirs.values.mapNotNull { dir ->
            val file = File(dir, "SKILL.md")
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@mapNotNull null
            SkillParser.parse(dir.name, text, file.absolutePath)
        }.sortedBy { it.name }
    }

    suspend fun importFound(skill: Skill): Boolean = withContext(Dispatchers.IO) {
        val dir = File(skill.sourcePath).parentFile ?: return@withContext false
        val target = File(appSkillsRoot, sanitizeFolder(skill.name))
        if (isUnderApp(skill.sourcePath)) return@withContext false
        try {
            copyDirectory(dir, target)
            true
        } catch (e: Exception) {
            false
        }
    }

    suspend fun bundledNames(): List<String> = withContext(Dispatchers.IO) {
        try {
            appContext.assets.list("skills")?.filter { it.isNotBlank() }?.sorted().orEmpty()
        } catch (e: IOException) {
            emptyList()
        }
    }

    suspend fun installBundled(name: String): Boolean = withContext(Dispatchers.IO) {
        val target = File(appSkillsRoot, sanitizeFolder(name))
        try {
            if (target.exists()) target.deleteRecursively()
            copyAssetDir("skills/$name", target)
            val installed = SkillRegistry(listOf(appSkillsRoot)).scan()
                .firstOrNull { it.sourcePath == File(target, "SKILL.md").absolutePath }
            if (installed != null && installed.isValid) {
                trust(installed)
                true
            } else {
                false
            }
        } catch (e: Exception) {
            false
        }
    }

    suspend fun readSkillFile(workspace: File, skillName: String, relativePath: String): ToolResult {
        val skill = availableSkills(workspace).firstOrNull { it.name == skillName }
            ?: return ToolResult("Скилл недоступен: $skillName", isError = true)
        val root = File(skill.sourcePath).parentFile
            ?: return ToolResult("Не найдена папка скилла", isError = true)
        val file = SkillFiles.resolve(root, relativePath)
            ?: return ToolResult("Файл не найден в скилле: $relativePath", isError = true)
        if (file.length() > MAX_READ_BYTES) {
            return ToolResult("Файл слишком большой для чтения: $relativePath", isError = true)
        }
        val bytes = runCatching { file.readBytes() }.getOrElse {
            return ToolResult("Не удалось прочитать файл: $relativePath", isError = true)
        }
        if (bytes.take(8000).any { it == 0.toByte() }) {
            return ToolResult("Файл бинарный: $relativePath", isError = true)
        }
        return ToolResult(String(bytes, Charsets.UTF_8).take(MAX_READ_CHARS))
    }

    suspend fun runSkillScript(
        workspace: File,
        skillName: String,
        relativePath: String,
        args: List<String>,
    ): ToolResult = withContext(Dispatchers.IO) {
        val skill = availableSkills(workspace).firstOrNull { it.name == skillName }
            ?: return@withContext ToolResult("Скилл недоступен: $skillName", isError = true)
        val sourceRoot = File(skill.sourcePath).parentFile
            ?: return@withContext ToolResult("Не найдена папка скилла", isError = true)
        val sourceScript = SkillFiles.resolve(sourceRoot, relativePath)
            ?: return@withContext ToolResult("Скрипт не найден в скилле: $relativePath", isError = true)
        val extension = sourceScript.name.substringAfterLast('.', "").lowercase()
        if (extension != "sh") {
            return@withContext ToolResult(
                "Скрипт «${'$'}relativePath» требует интерпретатор .$extension. Запуск Python/Node/других возможен только через termux_run (с подтверждением) или через Termux. Файл можно прочитать через read_skill_file.",
                isError = true,
            )
        }
        val runtimeDir = File(workspace, ".pocketcode/run/${sanitizeFolder(skill.name)}")
        try {
            copyDirectory(sourceRoot, runtimeDir)
        } catch (e: Exception) {
            return@withContext ToolResult("Не удалось подготовить скрипт: ${e.message ?: "ошибка"}", isError = true)
        }
        val safePath = SkillFiles.safeRelativePath(relativePath)
            ?: return@withContext ToolResult("Некорректный путь скрипта", isError = true)
        val script = File(runtimeDir, safePath)
        val sh = if (File("/system/bin/sh").exists()) "/system/bin/sh" else "/bin/sh"
        val builder = ProcessBuilder(listOf(sh, script.absolutePath) + args)
            .directory(runtimeDir)
            .redirectErrorStream(true)
            .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
        val process = try {
            builder.start()
        } catch (e: IOException) {
            return@withContext ToolResult("Не удалось запустить скрипт: ${e.message}", isError = true)
        }
        val output = StringBuilder()
        var total = 0
        var truncated = false
        val reader = Thread {
            try {
                process.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    val buffer = CharArray(4096)
                    while (true) {
                        val read = try {
                            reader.read(buffer)
                        } catch (e: IOException) {
                            -1
                        }
                        if (read < 0) break
                        if (total < OUTPUT_LIMIT) {
                            val take = minOf(read, OUTPUT_LIMIT - total)
                            output.append(buffer, 0, take)
                            total += take
                            if (take < read) truncated = true
                        } else {
                            truncated = true
                        }
                    }
                }
            } catch (e: IOException) {
                // поток закрыт
            }
        }.apply {
            isDaemon = true
            start()
        }
        val finished = process.waitFor(SCRIPT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            process.waitFor(2, TimeUnit.SECONDS)
        }
        reader.join(3000)
        val header = if (finished) "exit_code: ${process.exitValue()}" else "exit_code: timeout after ${SCRIPT_TIMEOUT_SECONDS}s"
        val body = buildString {
            append(header)
            append("\n--- output ---\n")
            append(output)
            if (truncated) append("\n[... вывод обрезан ...]")
        }
        ToolResult(body, isError = !finished || process.exitValue() != 0)
    }

    private suspend fun copyDirectory(source: File, target: File) {
        val sourceCanonical = source.canonicalFile
        val files = mutableListOf<Pair<String, File>>()
        var total = 0L
        val queue = ArrayDeque<File>()
        queue.add(sourceCanonical)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val children = current.listFiles().orEmpty()
            for (child in children) {
                if (child.name in SKIP_DIRS) continue
                val canonical = child.canonicalFile
                if (!canonical.path.startsWith(sourceCanonical.path + File.separator)) continue
                if (child.isDirectory) queue.add(canonical) else if (child.isFile) {
                    val length = child.length()
                    if (length > SkillArchive.MAX_FILE_BYTES) throw IOException("Файл слишком большой: ${child.name}")
                    total += length
                    if (total > SkillArchive.MAX_TOTAL_BYTES) throw IOException("Скилл слишком большой")
                    val relative = canonical.relativeTo(sourceCanonical).path.replace(File.separatorChar, '/')
                    val safe = SkillFiles.safeRelativePath(relative) ?: continue
                    files.add(safe to canonical)
                }
            }
        }
        if (files.size > SkillArchive.MAX_FILES) throw IOException("Слишком много файлов")
        val tmp = File(target.parentFile, "${target.name}.tmp")
        if (tmp.exists()) tmp.deleteRecursively()
        tmp.mkdirs()
        try {
            for ((relative, file) in files) {
                val out = File(tmp, relative)
                out.parentFile?.mkdirs()
                file.copyTo(out, overwrite = true)
            }
            if (target.exists()) target.deleteRecursively()
            if (!tmp.renameTo(target)) throw IOException("Не удалось сохранить скилл")
        } catch (e: Exception) {
            tmp.deleteRecursively()
            throw e
        }
    }

    private fun copyAssetDir(assetPath: String, target: File) {
        val children = appContext.assets.list(assetPath).orEmpty()
        target.mkdirs()
        if (children.isEmpty()) {
            appContext.assets.open(assetPath).use { input ->
                val out = File(target, assetPath.substringAfterLast('/'))
                out.parentFile?.mkdirs()
                out.outputStream().use { input.copyTo(it) }
            }
            return
        }
        for (child in children) {
            val childPath = "$assetPath/$child"
            val nested = appContext.assets.list(childPath).orEmpty()
            if (nested.isEmpty()) {
                val out = File(target, child)
                out.parentFile?.mkdirs()
                appContext.assets.open(childPath).use { input ->
                    out.outputStream().use { input.copyTo(it) }
                }
            } else {
                copyAssetDir(childPath, File(target, child))
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun sanitizeFolder(name: String): String {
        val base = name.replace(Regex("(?i)\\.zip$"), "")
        val safe = base.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim('.', '_', ' ')
        return safe.ifBlank { "skill" }
    }

    private fun isUnderApp(sourcePath: String): Boolean {
        val prefix = appSkillsRoot.absolutePath + File.separator
        return sourcePath.startsWith(prefix)
    }

    companion object {
        const val SKILLS_DIR = ".pocketcode/skills"
        private const val MAX_READ_BYTES = 2L * 1024 * 1024
        private const val MAX_READ_CHARS = 50_000
        private const val OUTPUT_LIMIT = 30_000
        private const val SCRIPT_TIMEOUT_SECONDS = 60L
        private val SKIP_DIRS = setOf(
            ".git",
            "__MACOSX",
            ".DS_Store",
            "node_modules",
            "build",
            ".gradle",
            ".thumbnails",
            "Android",
        )
    }
}
