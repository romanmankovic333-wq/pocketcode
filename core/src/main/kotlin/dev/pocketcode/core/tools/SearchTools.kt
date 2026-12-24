package dev.pocketcode.core.tools

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.regex.PatternSyntaxException
import kotlinx.serialization.json.JsonObject

private val SKIP_DIRECTORIES = setOf(".git", ".gradle", "build", "node_modules")

private fun walkWorkspaceFiles(
    base: File,
    onFile: (File, String) -> Boolean,
): Boolean {
    fun recurse(dir: File): Boolean {
        val children = dir.listFiles() ?: return true
        for (child in children.sortedBy { it.name }) {
            val symlink = try {
                Files.isSymbolicLink(child.toPath())
            } catch (e: IOException) {
                false
            }
            if (child.isDirectory) {
                if (symlink || child.name in SKIP_DIRECTORIES) continue
                if (!recurse(child)) return false
            } else if (child.isFile) {
                val relative = base.toPath().relativize(child.toPath()).toString()
                    .replace(File.separatorChar, '/')
                if (!onFile(child, relative)) return false
            }
        }
        return true
    }
    return recurse(base)
}

private fun globToRegex(glob: String): Regex {
    val pattern = glob.replace('\\', '/').removePrefix("./")
    val regex = StringBuilder("^")
    var i = 0
    while (i < pattern.length) {
        val c = pattern[i]
        when {
            c == '*' && i + 2 < pattern.length && pattern[i + 1] == '*' && pattern[i + 2] == '/' -> {
                regex.append("(?:.*/)?")
                i += 3
            }
            c == '*' && i + 1 < pattern.length && pattern[i + 1] == '*' -> {
                regex.append(".*")
                i += 2
            }
            c == '*' -> {
                regex.append("[^/]*")
                i++
            }
            c == '?' -> {
                regex.append("[^/]")
                i++
            }
            else -> {
                regex.append(Regex.escape(c.toString()))
                i++
            }
        }
    }
    regex.append('$')
    return Regex(regex.toString())
}

private fun looksBinary(file: File): Boolean {
    if (file.length() > 10L * 1024 * 1024) return true
    return try {
        file.inputStream().use { stream ->
            val buffer = ByteArray(8000)
            val read = stream.read(buffer)
            read > 0 && (0 until read).any { buffer[it] == 0.toByte() }
        }
    } catch (e: IOException) {
        true
    }
}

internal class ListFilesTool : Tool {
    override val spec = ToolSpec(
        name = "list_files",
        description = "List files matching a glob pattern inside the workspace. Skips .git, .gradle, build and node_modules. Returns up to 500 relative paths.",
        parameters = objectSchema(
            listOf(
                "pattern" to stringSchema("Glob pattern relative to path, for example **/*.kt (default **/*)."),
                "path" to stringSchema("Directory inside the workspace to search (default .)."),
            ),
            required = emptyList(),
        ),
    )

    override val readOnly = true

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val pattern = args.optionalString("pattern")?.takeIf { it.isNotEmpty() } ?: "**/*"
        val path = args.optionalString("path")?.takeIf { it.isNotEmpty() } ?: "."

        val base = resolveInside(context.workspace, path)
        if (!base.exists()) throw ToolArgumentException("Папка не найдена: $path")
        if (!base.isDirectory) throw ToolArgumentException("Это не папка: $path")

        val glob = globToRegex(pattern)
        val found = mutableListOf<String>()
        walkWorkspaceFiles(base) { _, relative ->
            if (glob.matches(relative)) {
                found.add(relative)
                found.size < MAX_RESULTS
            } else {
                true
            }
        }
        return ToolResult(found.sorted().joinToString("\n"))
    }

    private companion object {
        const val MAX_RESULTS = 500
    }
}

internal class SearchFilesTool : Tool {
    override val spec = ToolSpec(
        name = "search_files",
        description = "Search text files in the workspace with a regular expression. Returns up to 200 matching lines as path:line: text.",
        parameters = objectSchema(
            listOf(
                "pattern" to stringSchema("Regular expression to search for."),
                "path" to stringSchema("Directory inside the workspace to search (default .)."),
                "include" to stringSchema("Optional glob filter for file names or relative paths, for example **/*.kt."),
                "ignore_case" to boolSchema("Case-insensitive search (default false)."),
            ),
            required = listOf("pattern"),
        ),
    )

    override val readOnly = true

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val patternText = args.requiredString("pattern")
        val path = args.optionalString("path")?.takeIf { it.isNotEmpty() } ?: "."
        val include = args.optionalString("include")?.takeIf { it.isNotEmpty() }
        val ignoreCase = args.optionalBool("ignore_case") ?: false

        val base = resolveInside(context.workspace, path)
        if (!base.exists()) throw ToolArgumentException("Папка не найдена: $path")
        if (!base.isDirectory) throw ToolArgumentException("Это не папка: $path")

        val regex = try {
            Regex(patternText, if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())
        } catch (e: PatternSyntaxException) {
            throw ToolArgumentException("Некорректное регулярное выражение: ${e.message}")
        }
        val includeRegex = include?.let { globToRegex(it) }
        val includeUsesPath = include != null && (include.contains('/') || include.contains("**"))

        val matches = mutableListOf<String>()
        walkWorkspaceFiles(base) { file, relative ->
            val passesInclude = includeRegex == null || includeRegex.matches(
                if (includeUsesPath) relative else file.name,
            )
            if (!passesInclude || looksBinary(file)) return@walkWorkspaceFiles true

            try {
                file.bufferedReader(Charsets.UTF_8).use { reader ->
                    var lineNumber = 0
                    while (true) {
                        val line = reader.readLine() ?: break
                        lineNumber++
                        if (regex.containsMatchIn(line)) {
                            matches.add("$relative:$lineNumber: ${line.take(MAX_LINE_CHARS)}")
                            if (matches.size >= MAX_RESULTS) return@walkWorkspaceFiles false
                        }
                    }
                }
            } catch (e: IOException) {
                // Unreadable file: skip it and continue searching.
            }
            true
        }
        return ToolResult(matches.joinToString("\n"))
    }

    private companion object {
        const val MAX_RESULTS = 200
        const val MAX_LINE_CHARS = 300
    }
}
