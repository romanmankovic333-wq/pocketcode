package dev.pocketcode.core.tools

import dev.pocketcode.core.model.ToolCall
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileToolsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val registry = ToolRegistry.default()

    private fun context(): ToolContext =
        ToolContext(temp.root, MutableStateFlow(emptyList()))

    private fun call(name: String, args: JsonObject): ToolResult = runBlocking {
        registry.execute(ToolCall("id", name, args.toString()), context())
    }

    @Test
    fun read_numbers_lines() {
        File(temp.root, "a.txt").writeText("a\nb")
        val result = call("read_file", buildJsonObject { put("path", "a.txt") })
        assertFalse(result.isError)
        assertEquals("1: a\n2: b", result.output)
    }

    @Test
    fun read_offset_limit_shows_footer() {
        File(temp.root, "lines.txt").writeText("one\ntwo\nthree\nfour\nfive")
        val result = call(
            "read_file",
            buildJsonObject {
                put("path", "lines.txt")
                put("offset", 3)
                put("limit", 2)
            },
        )
        assertFalse(result.isError)
        assertTrue(result.output.contains("3: three"))
        assertTrue(result.output.contains("4: four"))
        assertTrue(result.output.contains("[показаны строки 3-4 из 5]"))
    }

    @Test
    fun read_binary_is_error() {
        File(temp.root, "bin.dat").writeBytes(byteArrayOf(0, 1, 2, 65))
        val result = call("read_file", buildJsonObject { put("path", "bin.dat") })
        assertTrue(result.isError)
        assertTrue(result.output.contains("бинарный"))
    }

    @Test
    fun read_empty_file_ok() {
        File(temp.root, "empty.txt").writeText("")
        val result = call("read_file", buildJsonObject { put("path", "empty.txt") })
        assertFalse(result.isError)
        assertEquals("", result.output)
    }

    @Test
    fun write_creates_parent_dirs() {
        val result = call(
            "write_file",
            buildJsonObject {
                put("path", "sub/dir/a.txt")
                put("content", "hi\nho")
            },
        )
        assertFalse(result.isError)
        val file = File(temp.root, "sub/dir/a.txt")
        assertTrue(file.isFile)
        assertEquals("hi\nho", file.readText())
        assertTrue(result.output.contains("создан"))
    }

    @Test
    fun edit_replaces_unique() {
        val file = File(temp.root, "d.txt")
        file.writeText("hello world")
        val result = call(
            "edit_file",
            buildJsonObject {
                put("path", "d.txt")
                put("old_string", "world")
                put("new_string", "there")
            },
        )
        assertFalse(result.isError)
        assertEquals("hello there", file.readText())
        assertTrue(result.output.contains("изменён"))
        assertTrue(result.output.contains("замен: 1"))
    }

    @Test
    fun edit_zero_matches_is_error() {
        File(temp.root, "d.txt").writeText("hello world")
        val result = call(
            "edit_file",
            buildJsonObject {
                put("path", "d.txt")
                put("old_string", "zzz")
                put("new_string", "x")
            },
        )
        assertTrue(result.isError)
        assertTrue(result.output.contains("Прочитайте"))
    }

    @Test
    fun edit_two_matches_is_error_with_count() {
        val file = File(temp.root, "d.txt")
        file.writeText("a a")
        val result = call(
            "edit_file",
            buildJsonObject {
                put("path", "d.txt")
                put("old_string", "a")
                put("new_string", "b")
            },
        )
        assertTrue(result.isError)
        assertTrue(result.output.contains("2"))
        assertEquals("a a", file.readText())
    }

    @Test
    fun edit_replace_all() {
        val file = File(temp.root, "d.txt")
        file.writeText("a a")
        val result = call(
            "edit_file",
            buildJsonObject {
                put("path", "d.txt")
                put("old_string", "a")
                put("new_string", "b")
                put("replace_all", true)
            },
        )
        assertFalse(result.isError)
        assertEquals("b b", file.readText())
        assertTrue(result.output.contains("замен: 2"))
    }

    @Test
    fun edit_keeps_crlf() {
        val file = File(temp.root, "d.txt")
        file.writeText("a\r\nb\r\n")
        val result = call(
            "edit_file",
            buildJsonObject {
                put("path", "d.txt")
                put("old_string", "a")
                put("new_string", "x")
            },
        )
        assertFalse(result.isError)
        val content = file.readText()
        assertTrue(content.contains("\r\n"))
        assertEquals("x\r\nb\r\n", content)
    }

    @Test
    fun edit_dollar_and_backslash_are_literal() {
        val file = File(temp.root, "d.txt")
        file.writeText("start\nend")
        val result = call(
            "edit_file",
            buildJsonObject {
                put("path", "d.txt")
                put("old_string", "start")
                put("new_string", "\$1\\n")
            },
        )
        assertFalse(result.isError)
        val content = file.readText()
        assertTrue(content.startsWith("\$1\\n"), "actual: $content")
        assertFalse(content.startsWith("1\\n"))
    }

    @Test
    fun utf8_cyrillic_roundtrip() {
        val text = "Привет, мир\nстрока"
        val write = call(
            "write_file",
            buildJsonObject {
                put("path", "ru.txt")
                put("content", text)
            },
        )
        assertFalse(write.isError)
        assertEquals(text, File(temp.root, "ru.txt").readText())
        val read = call("read_file", buildJsonObject { put("path", "ru.txt") })
        assertFalse(read.isError)
        assertTrue(read.output.contains("1: Привет, мир"))
        assertTrue(read.output.contains("2: строка"))
    }
}
