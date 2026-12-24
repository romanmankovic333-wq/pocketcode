package dev.pocketcode.core.agent

import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.Role
import dev.pocketcode.core.model.ToolCall
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

class HistoryOpsTest {

    private fun user(id: String, text: String = "u") =
        ChatMessage(id = id, role = Role.USER, content = text, createdAt = 1L)

    private fun assistant(id: String, text: String = "a", calls: List<ToolCall> = emptyList()) =
        ChatMessage(id = id, role = Role.ASSISTANT, content = text, createdAt = 1L, toolCalls = calls)

    private fun tool(id: String, callId: String, content: String = "result") =
        ChatMessage(id = id, role = Role.TOOL, content = content, createdAt = 1L, toolCallId = callId)

    @Test
    fun dangling_call_gets_error_result() {
        val call1 = ToolCall("c1", "read_file", "{}")
        val call2 = ToolCall("c2", "write_file", "{}")
        val history = listOf(
            user("u1"),
            assistant("a1", calls = listOf(call1, call2)),
            tool("t1", "c1"),
        )
        val repaired = repairHistory(history)
        assertEquals(listOf(Role.USER, Role.ASSISTANT, Role.TOOL, Role.TOOL), repaired.map { it.role })
        val restored = repaired.filter { it.role == Role.TOOL }
        assertEquals(listOf("c1", "c2"), restored.map { it.toolCallId })
        assertEquals("Прервано пользователем", restored[1].content)
        assertTrue(restored[1].isError)
    }

    @Test
    fun complete_history_is_unchanged() {
        val history = listOf(
            user("u1"),
            assistant("a1", calls = listOf(ToolCall("c1", "read_file", "{}"))),
            tool("t1", "c1"),
        )
        val repaired = repairHistory(history)
        assertEquals(history, repaired)
    }

    @Test
    fun trims_old_tool_output_first() {
        val oldTool = tool("t1", "c1", "x".repeat(5000))
        val history = listOf(
            user("u1"),
            assistant("a1", calls = listOf(ToolCall("c1", "read_file", "{}"))),
            oldTool,
            assistant("a2", "done"),
            user("u2", "r1"),
            assistant("a3", "r1"),
            user("u3", "r2"),
            assistant("a4", "r2"),
            user("u4", "r3"),
            assistant("a5", "r3"),
        )
        val trimmed = trimForContext(history, maxChars = 1000)
        assertEquals(history.size, trimmed.size)
        assertEquals("[старый вывод удалён для экономии контекста]", trimmed[2].content)
        assertEquals(history.takeLast(6), trimmed.takeLast(6))
        assertEquals(history[1], trimmed[1])
    }

    @Test
    fun drops_whole_turns_only() {
        val turn1User = user("u1", "x".repeat(5000))
        val turn1Assistant = assistant("a1", "a1")
        val turn2User = user("u2", "second")
        val turn2Assistant = assistant("a2", "done")
        val history = listOf(turn1User, turn1Assistant, turn2User, turn2Assistant)
        val trimmed = trimForContext(history, maxChars = 100)
        assertEquals(listOf(turn2User, turn2Assistant), trimmed)
    }

    @Test
    fun last_turn_is_never_dropped() {
        val history = listOf(
            user("u1", "x".repeat(5000)),
            assistant("a1", "final answer"),
        )
        val trimmed = trimForContext(history, maxChars = 100)
        assertEquals(2, trimmed.size)
        assertEquals("final answer", trimmed.last().content)
    }

    @Test
    fun small_history_is_same_instance() {
        val history = listOf(user("u1", "hi"), assistant("a1", "hello"))
        assertSame(history, trimForContext(history, maxChars = 1000))
    }
}
