package dev.pocketcode.core.tools

import dev.pocketcode.core.model.ToolCall
import java.io.File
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

class SearchToolsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val registry = ToolRegistry.default()

    private fun call(name: String, args: JsonObject): ToolResult = runBlocking {
        registry.execute(ToolCall("id", name, args.toString()), ToolContext(temp.root, MutableStateFlow(emptyList())))
    }

    private fun write(relative: String, text: String) {
        val file = File(temp.root, relative)
        file.parentFile.mkdirs()
        file.writeText(text)
    }

    @Test
    fun glob_double_star_matches_root_file() {
        write("Root.kt", "x")
        write("sub/Deep.kt", "x")
        write("sub/Other.txt", "x")
        val result = call("list_files", buildJsonObject { put("pattern", "**/*.kt") })
        assertFalse(result.isError)
        val lines = result.output.lines()
        assertTrue(lines.contains("Root.kt"), result.output)
        assertTrue(lines.contains("sub/Deep.kt"), result.output)
        assertFalse(lines.contains("sub/Other.txt"))
    }

    @Test
    fun skips_git_and_build() {
        write(".git/a.txt", "x")
        write(".gradle/b.txt", "x")
        write("build/c.txt", "x")
        write("node_modules/d.txt", "x")
        write("src/ok.txt", "x")
        val result = call("list_files", buildJsonObject { })
        assertFalse(result.isError)
        assertTrue(result.output.contains("src/ok.txt"), result.output)
        assertFalse(result.output.contains(".git"))
        assertFalse(result.output.contains("build"))
        assertFalse(result.output.contains("node_modules"))
        assertFalse(result.output.contains(".gradle"))
    }

    @Test
    fun search_returns_path_line_text() {
        write("sub/a.txt", "first\nsecond needle\nthird")
        val result = call("search_files", buildJsonObject { put("pattern", "needle") })
        assertFalse(result.isError)
        assertTrue(result.output.contains("sub/a.txt:2: second needle"), result.output)
    }

    @Test
    fun search_bad_regex_is_error() {
        write("a.txt", "x")
        val result = call("search_files", buildJsonObject { put("pattern", "[") })
        assertTrue(result.isError)
    }

    @Test
    fun search_limits_to_200() {
        write("many.txt", (1..250).joinToString("\n") { "hit $it" })
        val result = call("search_files", buildJsonObject { put("pattern", "hit") })
        assertFalse(result.isError)
        assertTrue(result.output.lines().size == 200, "got ${result.output.lines().size}")
    }
}
