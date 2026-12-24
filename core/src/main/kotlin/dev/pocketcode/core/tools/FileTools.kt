package dev.pocketcode.core.tools

import java.io.File
import java.io.IOException
import kotlinx.serialization.json.JsonObject

internal class ReadFileTool : Tool {
    override val spec = ToolSpec(
        name = "read_file",
        description = "Read a text file from the workspace with line numbers. Binary files and files larger than 10 MB are rejected. Use offset and limit to read large files in parts.",
        parameters = objectSchema(
            listOf(
                "path" to stringSchema("Path relative to the workspace, or an absolute path inside it."),
                "offset" to intSchema("First line to show, starting from 1."),
                "limit" to intSchema("Maximum number of lines to show (default 2000)."),
            ),
            required = listOf("path"),
        ),
    )

    override val readOnly = true

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val path = args.requiredString("path")
        val offset = args.optionalInt("offset") ?: 1
        val limit = args.optionalInt("limit") ?: 2000
        if (offset < 1) throw ToolArgumentException("offset должен быть не меньше 1")
        if (limit < 1) throw ToolArgumentException("limit должен быть не меньше 1")

        val file = resolveInside(context.workspace, path)
        if (!file.exists()) throw ToolArgumentException("Файл не найден: $path")
        if (file.isDirectory) throw ToolArgumentException("Это папка, а не файл: $path")
        if (file.length() > MAX_FILE_SIZE) throw ToolArgumentException("Файл больше 10 МБ: $path")

        val bytes = file.readBytes()
        if (bytes.isEmpty()) return ToolResult("")
        if (bytes.take(8000).any { it == 0.toByte() }) {
            throw ToolArgumentException("Файл бинарный: $path")
        }
        val text = String(bytes, Charsets.UTF_8)
        val lines = text.lineSequence().toList()
        if (offset > lines.size) return ToolResult("")

        val start = offset - 1
        val end = minOf(lines.size, start + limit)
        val builder = StringBuilder()
        for (i in start until end) {
            val original = lines[i]
            val shown = if (original.length > MAX_LINE_CHARS) original.take(MAX_LINE_CHARS) + "…" else original
            builder.append(i + 1).append(": ").append(shown)
            if (i < end - 1 || end < lines.size) builder.append('\n')
        }
        if (end < lines.size) {
            builder.append("[показаны строки ${start + 1}-$end из ${lines.size}]")
        }
        return ToolResult(builder.toString())
    }

    private companion object {
        const val MAX_FILE_SIZE = 10L * 1024 * 1024
        const val MAX_LINE_CHARS = 2000
    }
}

internal class WriteFileTool : Tool {
    override val spec = ToolSpec(
        name = "write_file",
        description = "Create or overwrite a file in the workspace. Parent directories are created automatically. Read an existing file before overwriting it.",
        parameters = objectSchema(
            listOf(
                "path" to stringSchema("Path relative to the workspace, or an absolute path inside it."),
                "content" to stringSchema("Full text content to write."),
            ),
            required = listOf("path", "content"),
        ),
    )

    override val readOnly = false

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val path = args.requiredString("path")
        val content = args.requiredString("content")
        val file = resolveInside(context.workspace, path)
        if (file.isDirectory) throw ToolArgumentException("Путь указывает на папку: $path")
        val existed = file.exists()

        val parent = file.parentFile ?: throw IOException("Не удалось определить родительскую папку для $path")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Не удалось создать папку: ${parent.path}")
        }
        if (!parent.isDirectory) throw IOException("Родительский путь не является папкой: ${parent.path}")

        val temp = File.createTempFile(".${file.name}.", ".tmp", parent)
        try {
            temp.writeText(content, Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                if (file.exists()) file.delete()
                if (!temp.renameTo(file)) {
                    throw IOException("Не удалось переименовать временный файл в $path")
                }
            }
        } finally {
            if (temp.exists()) temp.delete()
        }

        val lineCount = if (content.isEmpty()) 0 else content.lines().size
        val verb = if (existed) "перезаписан" else "создан"
        return ToolResult("$verb $path, $lineCount строк")
    }
}

internal class EditFileTool : Tool {
    override val spec = ToolSpec(
        name = "edit_file",
        description = "Replace an exact text fragment in an existing file. Read the file first; old_string must match exactly and uniquely unless replace_all is true.",
        parameters = objectSchema(
            listOf(
                "path" to stringSchema("Path relative to the workspace, or an absolute path inside it."),
                "old_string" to stringSchema("Exact text to replace. Must be non-empty."),
                "new_string" to stringSchema("Replacement text."),
                "replace_all" to boolSchema("Replace every occurrence instead of exactly one (default false)."),
            ),
            required = listOf("path", "old_string", "new_string"),
        ),
    )

    override val readOnly = false

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val path = args.requiredString("path")
        val rawOld = args.requiredString("old_string")
        val rawNew = args.requiredString("new_string")
        val replaceAll = args.optionalBool("replace_all") ?: false

        if (rawOld.isEmpty()) throw ToolArgumentException("old_string не может быть пустым")
        if (rawOld == rawNew) throw ToolArgumentException("old_string и new_string совпадают, заменять нечего")

        val file = resolveInside(context.workspace, path)
        if (!file.exists()) throw ToolArgumentException("Файл не найден: $path")
        if (file.isDirectory) throw ToolArgumentException("Это папка, а не файл: $path")

        val text = file.readText(Charsets.UTF_8)
        val usesCrlf = text.contains("\r\n")
        fun adjustNewlines(value: String): String =
            if (usesCrlf) value.replace("\r\n", "\n").replace("\n", "\r\n") else value

        val old = adjustNewlines(rawOld)
        val new = adjustNewlines(rawNew)

        var count = 0
        var searchFrom = 0
        while (true) {
            val index = text.indexOf(old, searchFrom)
            if (index < 0) break
            count++
            searchFrom = index + old.length
        }
        if (count == 0) {
            throw ToolArgumentException(
                "Строка не найдена в $path. Прочитайте файл через read_file и проверьте точный текст.",
            )
        }
        if (count > 1 && !replaceAll) {
            throw ToolArgumentException(
                "Найдено $count совпадений в $path. Укажите больше текста или используйте replace_all = true.",
            )
        }

        val firstIndex = text.indexOf(old)
        val result = if (replaceAll) {
            text.replace(old, new)
        } else {
            text.substring(0, firstIndex) + new + text.substring(firstIndex + old.length)
        }
        file.writeText(result, Charsets.UTF_8)

        val replacedCount = if (replaceAll) count else 1
        val fragment = buildFragment(result, firstIndex)
        return ToolResult("изменён $path, замен: $replacedCount\n$fragment")
    }

    private fun buildFragment(text: String, position: Int): String {
        val lines = text.lines()
        val before = text.substring(0, position.coerceIn(0, text.length)).count { it == '\n' }
        val from = (before - 3).coerceAtLeast(0)
        val to = (before + 4).coerceAtMost(lines.size)
        return lines.subList(from, to).joinToString("\n")
    }
}
