package dev.pocketcode.core.plugins

import dev.pocketcode.core.skills.ImportedSkill
import dev.pocketcode.core.skills.SkillArchive
import dev.pocketcode.core.skills.SkillFiles
import dev.pocketcode.core.skills.SkillParser
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class PluginException(message: String) : Exception(message)

@Serializable
data class PluginManifest(
    val name: String = "",
    val version: String = "1.0.0",
    val description: String = "",
    val id: String = "",
)

data class PluginMcpServer(
    val name: String,
    val transport: String = "http",
    val url: String = "",
    val command: String = "",
    val authHeader: String? = null,
    val token: String? = null,
    val risk: String = "WRITE",
    val timeoutSeconds: Int = 30,
    val enabled: Boolean = true,
)

data class PluginPackage(
    val manifest: PluginManifest,
    val skills: List<ImportedSkill>,
    val mcpServers: List<PluginMcpServer>,
    val files: Map<String, ByteArray>,
    val sha256: String,
)

object PluginArchive {
    const val MAX_TOTAL_BYTES = 10 * 1024 * 1024
    const val MAX_FILES = 400
    const val MAX_FILE_BYTES = 2 * 1024 * 1024
    const val MAX_SKILL_FILE_BYTES = 100 * 1024
    private const val MAX_MANIFEST_BYTES = 100 * 1024
    private val FORBIDDEN_EXTENSIONS = setOf("apk", "dex", "so", "jar", "class")
    private val SKIP_NAMES = setOf(".git", "__MACOSX", ".DS_Store", "node_modules", "build", ".gradle")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun readZip(input: InputStream, fallbackName: String): PluginPackage {
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0
        var fileCount = 0
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            while (true) {
                val entry = try {
                    zip.nextEntry
                } catch (e: IOException) {
                    throw PluginException("Повреждённый ZIP-архив")
                } ?: break
                if (entry.isDirectory) continue
                val normalized = normalizeEntry(entry.name) ?: continue
                if (normalized.startsWith("__MACOSX/") || normalized == ".DS_Store") continue
                fileCount++
                if (fileCount > MAX_FILES) throw PluginException("Слишком много файлов в архиве (максимум $MAX_FILES)")
                rejectForbidden(normalized)
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val read = zip.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_TOTAL_BYTES) {
                        throw PluginException("Архив слишком большой (максимум ${MAX_TOTAL_BYTES / (1024 * 1024)} МБ)")
                    }
                    if (out.size() + read > MAX_FILE_BYTES) {
                        throw PluginException("Файл слишком большой: $normalized")
                    }
                    out.write(buffer, 0, read)
                }
                entries[normalized] = out.toByteArray()
            }
        }
        return parseEntries(entries, fallbackName)
    }

    fun readDirectory(dir: File): PluginPackage {
        if (!dir.isDirectory) throw PluginException("Папка плагина не найдена")
        val root = try {
            dir.canonicalFile
        } catch (e: IOException) {
            throw PluginException("Не удалось открыть папку плагина")
        }
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0L
        val queue = ArrayDeque<File>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val children = try {
                current.listFiles().orEmpty()
            } catch (e: SecurityException) {
                emptyArray()
            }
            for (child in children) {
                if (child.name in SKIP_NAMES) continue
                val canonical = try {
                    child.canonicalFile
                } catch (e: IOException) {
                    continue
                }
                if (!canonical.path.startsWith(root.path + File.separator)) continue
                if (child.isDirectory) {
                    queue.add(canonical)
                } else if (child.isFile) {
                    if (entries.size >= MAX_FILES) throw PluginException("Слишком много файлов в плагине (максимум $MAX_FILES)")
                    val relative = canonical.relativeTo(root).path.replace(File.separatorChar, '/')
                    val normalized = normalizeEntry(relative) ?: continue
                    rejectForbidden(normalized)
                    val length = child.length()
                    if (length > MAX_FILE_BYTES) throw PluginException("Файл слишком большой: $normalized")
                    total += length
                    if (total > MAX_TOTAL_BYTES) throw PluginException("Плагин слишком большой")
                    val bytes = try {
                        child.readBytes()
                    } catch (e: IOException) {
                        throw PluginException("Не удалось прочитать файл: $normalized")
                    }
                    entries[normalized] = bytes
                }
            }
        }
        return parseEntries(entries, root.name)
    }

    private fun parseEntries(raw: Map<String, ByteArray>, fallbackName: String): PluginPackage {
        val manifestCandidates = raw.keys.filter { it == "plugin.json" || it.endsWith("/plugin.json") }
            .filter { it.count { c -> c == '/' } <= 1 }
        if (manifestCandidates.isEmpty()) throw PluginException("В плагине нет plugin.json")
        val manifestPath = manifestCandidates.minByOrNull { it.length } ?: manifestCandidates.first()
        val root = manifestPath.removeSuffix("plugin.json").trimEnd('/')
        val prefix = if (root.isEmpty()) "" else "$root/"
        val files = LinkedHashMap<String, ByteArray>()
        for ((path, bytes) in raw) {
            if (root.isEmpty()) {
                files[path] = bytes
            } else if (path.startsWith(prefix)) {
                files[path.removePrefix(prefix)] = bytes
            }
        }
        val manifestBytes = files["plugin.json"] ?: throw PluginException("В плагине нет plugin.json")
        if (manifestBytes.size > MAX_MANIFEST_BYTES) throw PluginException("plugin.json слишком большой")
        val manifest = try {
            json.decodeFromString(PluginManifest.serializer(), String(manifestBytes, Charsets.UTF_8))
        } catch (e: Exception) {
            throw PluginException("Некорректный plugin.json: ${e.message ?: "ошибка"}")
        }
        if (manifest.name.isBlank()) throw PluginException("В plugin.json не указано имя плагина (name)")

        val skillFolders = LinkedHashSet<String>()
        for (path in files.keys) {
            if (path == "skills") continue
            if (path.endsWith("/SKILL.md") && path.startsWith("skills/")) {
                val folder = path.removePrefix("skills/").removeSuffix("/SKILL.md").trim('/')
                if (folder.isNotEmpty() && !folder.contains('/')) skillFolders.add(folder)
            }
        }
        val skills = mutableListOf<ImportedSkill>()
        for (folder in skillFolders) {
            val skillPrefix = "skills/$folder/"
            val skillFiles = LinkedHashMap<String, ByteArray>()
            for ((path, bytes) in files) {
                if (path.startsWith(skillPrefix)) skillFiles[path.removePrefix(skillPrefix)] = bytes
            }
            val skillMd = skillFiles["SKILL.md"] ?: continue
            if (skillMd.size > MAX_SKILL_FILE_BYTES) {
                throw PluginException("SKILL.md слишком большой (максимум 100 КБ): $folder")
            }
            val parsed = SkillParser.parse(folder, String(skillMd, Charsets.UTF_8), "plugin:$folder")
            if (!parsed.isValid) throw PluginException("Невалидный скилл $folder: ${parsed.error.orEmpty()}")
            skills.add(ImportedSkill(folder, skillFiles))
        }

        val mcpServers = if (files.containsKey("mcp.json")) {
            val bytes = files.getValue("mcp.json")
            if (bytes.size > MAX_MANIFEST_BYTES) throw PluginException("mcp.json слишком большой")
            parseMcp(String(bytes, Charsets.UTF_8))
        } else {
            emptyList()
        }

        val digest = MessageDigest.getInstance("SHA-256")
        for ((path, bytes) in files.toSortedMap()) {
            digest.update(path.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(MessageDigest.getInstance("SHA-256").digest(bytes))
            digest.update('\n'.code.toByte())
        }
        val sha = SkillParser.hex(digest.digest())
        return PluginPackage(
            manifest = manifest.copy(name = manifest.name.trim()),
            skills = skills,
            mcpServers = mcpServers,
            files = files,
            sha256 = sha,
        )
    }

    private fun parseMcp(text: String): List<PluginMcpServer> {
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
                ?: throw PluginException("mcp.json должен быть объектом")
        } catch (e: PluginException) {
            throw e
        } catch (e: Exception) {
            throw PluginException("Некорректный mcp.json: ${e.message ?: "ошибка"}")
        }
        val array = (root["servers"] as? JsonArray)
            ?: (root["mcpServers"] as? JsonArray)
            ?: return emptyList()
        val result = mutableListOf<PluginMcpServer>()
        for (element in array) {
            val obj = element as? JsonObject ?: throw PluginException("Некорректная запись сервера в mcp.json")
            val name = obj.str("name") ?: throw PluginException("У сервера в mcp.json не указано name")
            val rawTransport = (obj.str("transport") ?: "http").lowercase()
            val transport = when (rawTransport) {
                "http", "http_sse", "https", "sse", "streamable_http" -> "http"
                "stdio" -> "stdio"
                else -> throw PluginException("Неизвестный транспорт в mcp.json: $rawTransport")
            }
            val url = obj.str("url").orEmpty().trim()
            val command = obj.str("command").orEmpty().trim()
            if (transport == "http") {
                val uri = runCatching { java.net.URI(url) }.getOrNull()
                val scheme = uri?.scheme?.lowercase()
                if (scheme != "https" && scheme != "http") {
                    throw PluginException("URL MCP-сервера $name должен начинаться с https:// или http://")
                }
                if (scheme == "http") {
                    val host = uri.host?.lowercase()
                    if (host != "localhost" && host != "127.0.0.1") {
                        throw PluginException("HTTP разрешён только для localhost и 127.0.0.1: $name")
                    }
                }
            } else if (command.isEmpty()) {
                throw PluginException("У stdio-сервера $name не указана команда command")
            }
            val risk = when (obj.str("risk")?.uppercase()) {
                "SHELL" -> "SHELL"
                else -> "WRITE"
            }
            val enabled = (obj["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true
            val timeout = (obj["timeoutSeconds"] as? JsonPrimitive)?.intOrNull ?: 30
            result.add(
                PluginMcpServer(
                    name = name.trim(),
                    transport = transport,
                    url = url.trimEnd('/'),
                    command = command.replace(Regex("\\s*\\r?\\n\\s*"), " ").trim(),
                    authHeader = obj.str("authHeader")?.takeIf { it.isNotBlank() },
                    token = obj.str("token")?.takeIf { it.isNotBlank() },
                    risk = risk,
                    timeoutSeconds = timeout.coerceIn(5, 300),
                    enabled = enabled,
                ),
            )
        }
        return result
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun rejectForbidden(path: String) {
        val ext = path.substringAfterLast('.', "").lowercase()
        if (ext in FORBIDDEN_EXTENSIONS) {
            throw PluginException("Плагин не может содержать исполняемые файлы приложения ($path)")
        }
    }

    private fun normalizeEntry(name: String): String? {
        val normalized = name.replace('\\', '/')
        if (normalized.startsWith("/") || normalized.contains('\u0000')) return null
        val parts = normalized.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }

    fun sanitizeFolder(name: String): String {
        val base = name.replace(Regex("(?i)\\.zip$"), "")
        val safe = base.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim('.', '_', ' ')
        return safe.ifBlank { "plugin" }
    }
}
