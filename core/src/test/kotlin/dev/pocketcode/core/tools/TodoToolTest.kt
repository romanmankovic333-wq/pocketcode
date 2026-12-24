package dev.pocketcode.core.tools

import dev.pocketcode.core.model.ToolCall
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

class TodoToolTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val registry = ToolRegistry.default()

    private fun call(itemsJson: String, ctx: ToolContext): ToolResult = runBlocking {
        val args: JsonObject = kotlinx.serialization.json.Json
            .parseToJsonElement("""{"items":$itemsJson}""")
            .let { it as JsonObject }
        registry.execute(ToolCall("id", "todo_write", args.toString()), ctx)
    }

    private fun context() = ToolContext(temp.root, MutableStateFlow(emptyList()))

    @Test
    fun replaces_list() {
        val ctx = context()
        val first = call(
            """[{"text":"a","status":"pending"},{"text":"b","status":"in_progress"}]""",
            ctx,
        )
        assertFalse(first.isError)
        assertEquals(
            listOf(TodoItem("a", TodoStatus.PENDING), TodoItem("b", TodoStatus.IN_PROGRESS)),
            ctx.todos.value,
        )
        val second = call("""[{"text":"c","status":"done"}]""", ctx)
        assertFalse(second.isError)
        assertEquals(listOf(TodoItem("c", TodoStatus.DONE)), ctx.todos.value)
    }

    @Test
    fun two_in_progress_is_error() {
        val ctx = context()
        val result = call(
            """[{"text":"a","status":"in_progress"},{"text":"b","status":"in_progress"}]""",
            ctx,
        )
        assertTrue(result.isError)
        assertTrue(ctx.todos.value.isEmpty())
    }

    @Test
    fun bad_status_is_error() {
        val ctx = context()
        val result = call("""[{"text":"a","status":"weird"}]""", ctx)
        assertTrue(result.isError)
    }
}
