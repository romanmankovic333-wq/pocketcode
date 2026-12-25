package dev.pocketcode.core.agent

import dev.pocketcode.core.llm.LlmClient
import dev.pocketcode.core.llm.LlmException
import dev.pocketcode.core.llm.LlmRequest
import dev.pocketcode.core.llm.StreamEvent
import dev.pocketcode.core.model.ApprovalMode
import dev.pocketcode.core.model.Attachment
import dev.pocketcode.core.model.AttachmentKind
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.model.Role
import dev.pocketcode.core.model.ToolCall
import dev.pocketcode.core.tools.Tool
import dev.pocketcode.core.tools.ToolContext
import dev.pocketcode.core.tools.ToolRegistry
import dev.pocketcode.core.tools.ToolResult
import dev.pocketcode.core.tools.ToolSpec
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AgentLoopTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class FakeTool(
        name: String,
        override val readOnly: Boolean,
        private val delayMs: Long = 0,
        private val result: () -> ToolResult = { ToolResult("ok") },
    ) : Tool {
        override val spec = ToolSpec(name, "test tool", JsonObject(emptyMap()))
        var executed = 0

        override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
            executed++
            if (delayMs > 0) delay(delayMs)
            return result()
        }
    }

    private fun provider(maxOutputTokens: Int? = null) = ProviderConfig(
        id = "p1",
        name = "Test",
        baseUrl = "http://localhost/v1",
        model = "test-model",
        maxOutputTokens = maxOutputTokens,
    )

    private fun user(text: String = "Привет") =
        ChatMessage(id = "u1", role = Role.USER, content = text, createdAt = 1L)

    private fun newLoop(client: LlmClient, tools: ToolRegistry): AgentLoop {
        var id = 0
        var time = 1_000L
        return AgentLoop(
            llm = client,
            tools = tools,
            now = { time++ },
            newId = { "id_${id++}" },
        )
    }

    private fun input(
        history: List<ChatMessage>,
        maxSteps: Int = 50,
    ) = AgentInput(
        provider = provider(),
        apiKey = "sk-test",
        history = history,
        workspace = temp.root,
        todos = MutableStateFlow(emptyList()),
        maxSteps = maxSteps,
    )

    private suspend fun runLoop(
        loop: AgentLoop,
        input: AgentInput,
        events: MutableList<AgentEvent>,
        gate: ApprovalGate = ApprovalGate { true },
    ) {
        loop.run(input, gate) { events.add(it) }
    }

    @Test
    fun plain_answer_finishes() {
        val client = FakeLlmClient(listOf(FakeResponse.Success(text = "Готово")))
        val events = mutableListOf<AgentEvent>()
        runTest {
            runLoop(newLoop(client, ToolRegistry(emptyList())), input(listOf(user())), events)
        }
        assertTrue(events.any { it is AgentEvent.TextDelta && it.delta == "Готово" })
        val committed = events.filterIsInstance<AgentEvent.MessageCommitted>().map { it.message }
        val assistant = committed.firstOrNull { it.role == Role.ASSISTANT }
        assertNotNull(assistant)
        assertEquals("Готово", assistant.content)
        assertEquals(FinishReason.COMPLETED, (events.last() as AgentEvent.Finished).reason)
        assertEquals(Role.SYSTEM, client.requests[0].messages.first().role)
    }

    @Test
    fun tool_result_is_sent_back() {
        val tool = FakeTool("read_file", readOnly = true) { ToolResult("содержимое файла") }
        val call = ToolCall("call_1", "read_file", "{\"path\":\"a.txt\"}")
        val client = FakeLlmClient(
            listOf(
                FakeResponse.Success(toolCalls = listOf(call)),
                FakeResponse.Success(text = "copy"),
            ),
        )
        val events = mutableListOf<AgentEvent>()
        runTest {
            runLoop(
                newLoop(client, ToolRegistry(listOf(tool))),
                input(listOf(user())),
                events,
            )
        }
        assertEquals(2, client.requests.size)
        val toolMessage = client.requests[1].messages.firstOrNull {
            it.role == Role.TOOL && it.toolCallId == "call_1"
        }
        assertNotNull(toolMessage)
        assertEquals("содержимое файла", toolMessage.content)
        assertEquals(1, tool.executed)
    }

    @Test
    fun readonly_calls_run_in_parallel() {
        val toolA = FakeTool("a", readOnly = true, delayMs = 1000)
        val toolB = FakeTool("b", readOnly = true, delayMs = 1000)
        val calls = listOf(ToolCall("c1", "a", "{}"), ToolCall("c2", "b", "{}"))
        val client = FakeLlmClient(
            listOf(
                FakeResponse.Success(toolCalls = calls),
                FakeResponse.Success(text = "done"),
            ),
        )
        val events = mutableListOf<AgentEvent>()
        runTest {
            runLoop(
                newLoop(client, ToolRegistry(listOf(toolA, toolB))),
                input(listOf(user())),
                events,
            )
            assertEquals(1000L, currentTime)
        }
    }

    @Test
    fun results_keep_call_order() {
        val toolA = FakeTool("a", readOnly = true, delayMs = 1000) { ToolResult("first") }
        val toolB = FakeTool("b", readOnly = true, delayMs = 100) { ToolResult("second") }
        val calls = listOf(ToolCall("c1", "a", "{}"), ToolCall("c2", "b", "{}"))
        val client = FakeLlmClient(
            listOf(
                FakeResponse.Success(toolCalls = calls),
                FakeResponse.Success(text = "done"),
            ),
        )
        val events = mutableListOf<AgentEvent>()
        runTest {
            runLoop(
                newLoop(client, ToolRegistry(listOf(toolA, toolB))),
                input(listOf(user())),
                events,
            )
        }
        val toolMessages = events.filterIsInstance<AgentEvent.MessageCommitted>()
            .map { it.message }
            .filter { it.role == Role.TOOL }
        assertEquals(listOf("c1", "c2"), toolMessages.map { it.toolCallId })
        assertEquals(listOf("first", "second"), toolMessages.map { it.content })
    }

    @Test
    fun mixed_batch_is_sequential() {
        val write = FakeTool("write", readOnly = false, delayMs = 1000) { ToolResult("written") }
        val read = FakeTool("read", readOnly = true, delayMs = 1000) { ToolResult("read") }
        val calls = listOf(
            ToolCall("c1", "write", "{}"),
            ToolCall("c2", "read", "{}"),
        )
        val client = FakeLlmClient(
            listOf(
                FakeResponse.Success(toolCalls = calls),
                FakeResponse.Success(text = "done"),
            ),
        )
        val events = mutableListOf<AgentEvent>()
        val approved = mutableListOf<String>()
        runTest {
            runLoop(
                newLoop(client, ToolRegistry(listOf(write, read))),
                input(listOf(user())),
                events,
                gate = ApprovalGate { call ->
                    approved.add(call.name)
                    true
                },
            )
            assertEquals(2000L, currentTime)
        }
        assertEquals(listOf("write"), approved)
    }

    @Test
    fun denied_call_returns_error_and_tool_is_not_executed() {
        val write = FakeTool("write", readOnly = false)
        val call = ToolCall("c1", "write", "{}")
        val client = FakeLlmClient(
            listOf(
                FakeResponse.Success(toolCalls = listOf(call)),
                FakeResponse.Success(text = "continue"),
            ),
        )
        val events = mutableListOf<AgentEvent>()
        runTest {
            runLoop(
                newLoop(client, ToolRegistry(listOf(write))),
                input(listOf(user())),
                events,
                gate = ApprovalGate { false },
            )
        }
        assertEquals(0, write.executed)
        val toolMessage = events.filterIsInstance<AgentEvent.MessageCommitted>()
            .map { it.message }
            .first { it.role == Role.TOOL }
        assertTrue(toolMessage.isError)
        assertEquals("Пользователь отклонил действие", toolMessage.content)
        assertEquals(FinishReason.COMPLETED, (events.last() as AgentEvent.Finished).reason)
    }

    @Test
    fun readonly_does_not_ask_approval() {
        val read = FakeTool("read", readOnly = true)
        val call = ToolCall("c1", "read", "{}")
        val client = FakeLlmClient(
            listOf(
                FakeResponse.Success(toolCalls = listOf(call)),
                FakeResponse.Success(text = "done"),
            ),
        )
        var gateCalls = 0
        val events = mutableListOf<AgentEvent>()
        runTest {
            runLoop(
                newLoop(client, ToolRegistry(listOf(read))),
                input(listOf(user())),
                events,
                gate = ApprovalGate {
                    gateCalls++
                    false
                },
            )
        }
        assertEquals(0, gateCalls)
        assertEquals(1, read.executed)
    }

    @Test
    fun retries_then_succeeds() {
        val client = FakeLlmClient(
            listOf(
                FakeResponse.Failure(LlmException("429", httpCode = 429, retryable = true)),
                FakeResponse.Failure(LlmException("429", httpCode = 429, retryable = true)),
                FakeResponse.Success(text = "ok"),
            ),
        )
        val events = mutableListOf<AgentEvent>()
        runTest {
            runLoop(newLoop(client, ToolRegistry(emptyList())), input(listOf(user())), events)
        }
        val retries = events.filterIsInstance<AgentEvent.Retrying>()
        assertEquals(2, retries.size)
        assertEquals(listOf(1, 2), retries.map { it.attempt })
        assertEquals(3, client.requests.size)
        assertEquals(FinishReason.COMPLETED, (events.last() as AgentEvent.Finished).reason)
    }

    @Test
    fun no_retry_after_first_delta() {
        val client = FakeLlmClient(
            listOf(
                FakeResponse.Failure(
                    LlmException("boom", retryable = true),
                    textBeforeError = "часть",
                ),
            ),
        )
        val events = mutableListOf<AgentEvent>()
        runTest {
            var caught: LlmException? = null
            try {
                runLoop(newLoop(client, ToolRegistry(emptyList())), input(listOf(user())), events)
            } catch (e: LlmException) {
                caught = e
            }
            assertNotNull(caught)
        }
        assertEquals(0, events.count { it is AgentEvent.Retrying })
        assertEquals(1, client.requests.size)
    }

    @Test
    fun no_retry_on_401() {
        val client = FakeLlmClient(
            listOf(FakeResponse.Failure(LlmException("unauthorized", httpCode = 401, retryable = false))),
        )
        val events = mutableListOf<AgentEvent>()
        runTest {
            var caught: LlmException? = null
            try {
                runLoop(newLoop(client, ToolRegistry(emptyList())), input(listOf(user())), events)
            } catch (e: LlmException) {
                caught = e
            }
            assertNotNull(caught)
        }
        assertEquals(0, events.count { it is AgentEvent.Retrying })
        assertEquals(1, client.requests.size)
    }

    @Test
    fun stops_at_max_steps() {
        val read = FakeTool("read", readOnly = true)
        val client = FakeLlmClient(
            listOf(
                FakeResponse.Success(toolCalls = listOf(ToolCall("c1", "read", "{}"))),
                FakeResponse.Success(toolCalls = listOf(ToolCall("c2", "read", "{}"))),
                FakeResponse.Success(text = "never"),
            ),
        )
        val events = mutableListOf<AgentEvent>()
        runTest {
            runLoop(
                newLoop(client, ToolRegistry(listOf(read))),
                input(listOf(user()), maxSteps = 2),
                events,
            )
        }
        assertEquals(2, client.requests.size)
        assertEquals(FinishReason.MAX_STEPS, (events.last() as AgentEvent.Finished).reason)
        assertEquals(2, events.count { it is AgentEvent.MessageCommitted && it.message.role == Role.TOOL })
    }

    @Test
    fun pending_tool_image_is_added_to_next_request_without_ui_message() {
        val imageAttachment = Attachment(
            id = "img-1",
            kind = AttachmentKind.IMAGE,
            path = "/tmp/a.jpg",
            name = "a.jpg",
            mime = "image/jpeg",
        )
        val call = ToolCall("c1", "read_image", "{}")
        val imageTool = object : Tool {
            override val spec = ToolSpec("read_image", "test", JsonObject(emptyMap()))
            override val readOnly = true
            override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
                context.pendingAttachments.add(imageAttachment)
                return ToolResult("prepared")
            }
        }
        val client = FakeLlmClient(
            listOf(
                FakeResponse.Success(toolCalls = listOf(call)),
                FakeResponse.Success(text = "done"),
            ),
        )
        val events = mutableListOf<AgentEvent>()
        runTest {
            runLoop(
                newLoop(client, ToolRegistry(listOf(imageTool))),
                input(listOf(user())),
                events,
            )
        }
        assertEquals(2, client.requests.size)
        val sent = client.requests[1].messages
        val injected = sent.lastOrNull { it.attachments.isNotEmpty() }
        assertNotNull(injected)
        assertEquals(Role.USER, injected.role)
        assertEquals(listOf(imageAttachment), injected.attachments)
        val committedUser = events.filterIsInstance<AgentEvent.MessageCommitted>()
            .map { it.message }
            .filter { it.role == Role.USER && it.attachments.isNotEmpty() }
        assertTrue(committedUser.isEmpty())
    }

    @Test
    fun cancellation_propagates() {
        var started = false
        val client = object : LlmClient {
            override fun stream(request: LlmRequest): Flow<StreamEvent> = flow {
                started = true
                awaitCancellation()
            }
        }
        val events = mutableListOf<AgentEvent>()
        runTest {
            val loop = newLoop(client, ToolRegistry(emptyList()))
            val job = launch { loop.run(input(listOf(user())), ApprovalGate { true }) { events.add(it) } }
            yield()
            assertTrue(started)
            job.cancel()
            job.join()
            assertTrue(job.isCancelled)
        }
        assertFalse(events.any { it is AgentEvent.Finished })
    }
}
