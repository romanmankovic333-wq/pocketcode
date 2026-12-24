package dev.pocketcode.core.tools

import dev.pocketcode.core.model.ToolCall
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ToolRegistryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val registry = ToolRegistry.default()

    private fun context() = ToolContext(temp.root, MutableStateFlow(emptyList()))

    @Test
    fun default_has_seven_tools() {
        assertEquals(
            setOf("read_file", "write_file", "edit_file", "list_files", "search_files", "shell", "todo_write"),
            registry.specs.map { it.name }.toSet(),
        )
        assertEquals(7, registry.specs.size)
    }

    @Test
    fun unknown_tool_is_error() {
        val result = runBlocking {
            registry.execute(ToolCall("id", "nope", "{}"), context())
        }
        assertTrue(result.isError)
        assertTrue(result.output.contains("read_file"))
    }

    @Test
    fun invalid_json_is_error() {
        val result = runBlocking {
            registry.execute(ToolCall("id", "read_file", "not json"), context())
        }
        assertTrue(result.isError)
        assertTrue(result.output.contains("Аргументы не являются JSON-объектом"), result.output)
    }
}
