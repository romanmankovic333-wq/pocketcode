package dev.pocketcode.core.llm

import dev.pocketcode.core.model.TokenUsage
import dev.pocketcode.core.model.ToolCall
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamAccumulatorTest {

    private fun chunk(json: String): WireChunk =
        wireJson.decodeFromString(WireChunk.serializer(), json)

    @Test
    fun text_deltas_are_joined() {
        val acc = StreamAccumulator()
        val e1 = acc.accept(chunk("""{"choices":[{"delta":{"content":"При"}}]}"""))
        val e2 = acc.accept(chunk("""{"choices":[{"delta":{"content":"вет"}}]}"""))
        assertEquals(listOf(StreamEvent.Text("При")), e1)
        assertEquals(listOf(StreamEvent.Text("вет")), e2)
        val done = acc.finish()
        assertEquals("Привет", done.text)
        assertNull(done.reasoning)
    }

    @Test
    fun two_parallel_calls_with_interleaved_arguments() {
        val acc = StreamAccumulator()
        acc.accept(chunk("""{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_a","function":{"name":"read_file","arguments":"{\"pa"}}]}}]}"""))
        acc.accept(chunk("""{"choices":[{"delta":{"tool_calls":[{"index":1,"id":"call_b","function":{"name":"shell","arguments":"{\"comm"}}]}}]}"""))
        acc.accept(chunk("""{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"th\":\"a\"}"}}]}}]}"""))
        acc.accept(chunk("""{"choices":[{"delta":{"tool_calls":[{"index":1,"function":{"arguments":"and\":\"ls\"}"}}]}}]}"""))
        val done = acc.finish()
        assertEquals(
            listOf(
                ToolCall("call_a", "read_file", """{"path":"a"}"""),
                ToolCall("call_b", "shell", """{"command":"ls"}"""),
            ),
            done.toolCalls,
        )
    }

    @Test
    fun calls_without_index_are_split_by_id() {
        val acc = StreamAccumulator()
        acc.accept(chunk("""{"choices":[{"delta":{"tool_calls":[{"id":"a","function":{"name":"f","arguments":"{\"x\":"}}]}}]}"""))
        acc.accept(chunk("""{"choices":[{"delta":{"tool_calls":[{"function":{"arguments":"1}"}}]}}]}"""))
        acc.accept(chunk("""{"choices":[{"delta":{"tool_calls":[{"id":"b","function":{"name":"g","arguments":"{\"y\":2}"}}]}}]}"""))
        val done = acc.finish()
        assertEquals(
            listOf(
                ToolCall("a", "f", """{"x":1}"""),
                ToolCall("b", "g", """{"y":2}"""),
            ),
            done.toolCalls,
        )
    }

    @Test
    fun empty_arguments_become_empty_object() {
        val acc = StreamAccumulator()
        acc.accept(chunk("""{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"list_files"}}]}}]}"""))
        val done = acc.finish()
        assertEquals(1, done.toolCalls.size)
        assertEquals("{}", done.toolCalls[0].argumentsJson)
        assertEquals("call_1", done.toolCalls[0].id)
    }

    @Test
    fun usage_from_chunk_without_choices() {
        val acc = StreamAccumulator()
        val events = acc.accept(
            chunk("""{"choices":[],"usage":{"prompt_tokens":100,"completion_tokens":20,"prompt_tokens_details":{"cached_tokens":64}}}"""),
        )
        assertTrue(events.isEmpty())
        assertEquals(TokenUsage(100, 20, 64), acc.finish().usage)
    }

    @Test
    fun deepseek_cache_hit_field_is_used() {
        val acc = StreamAccumulator()
        acc.accept(chunk("""{"usage":{"prompt_tokens":50,"completion_tokens":10,"prompt_cache_hit_tokens":30}}"""))
        assertEquals(TokenUsage(50, 10, 30), acc.finish().usage)
    }
}
