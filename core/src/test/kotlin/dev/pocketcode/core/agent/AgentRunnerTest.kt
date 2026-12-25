package dev.pocketcode.core.agent

import dev.pocketcode.core.llm.LlmClient
import dev.pocketcode.core.llm.LlmException
import dev.pocketcode.core.llm.LlmRequest
import dev.pocketcode.core.llm.StreamEvent
import dev.pocketcode.core.model.ApprovalMode
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.model.Role
import dev.pocketcode.core.model.ToolCall
import dev.pocketcode.core.tools.Tool
import dev.pocketcode.core.tools.ToolContext
import dev.pocketcode.core.tools.ToolRegistry
import dev.pocketcode.core.tools.ToolResult
import dev.pocketcode.core.tools.ToolRisk
import dev.pocketcode.core.tools.ToolSpec
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class AgentRunnerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class MemoryChatStore(workspacePath: String) : ChatStore {
        val sessions = mutableMapOf(
            "s1" to SessionInfo("s1", "Новый чат", workspacePath, "p1"),
        )
        val messagesBySession = mutableMapOf<String, MutableList<ChatMessage>>()
        val renamed = mutableListOf<Pair<String, String>>()

        override suspend fun session(id: String): SessionInfo? = sessions[id]

        override suspend fun messages(sessionId: String): List<ChatMessage> =
            messagesBySession[sessionId]?.toList() ?: emptyList()

        override suspend fun append(sessionId: String, message: ChatMessage) {
            messagesBySession.getOrPut(sessionId) { mutableListOf() }.add(message)
        }

        override suspend fun rename(sessionId: String, title: String) {
            renamed.add(sessionId to title)
            sessions[sessionId]?.let { sessions[sessionId] = it.copy(title = title) }
        }
    }

    private class TestTool(
        name: String,
        override val readOnly: Boolean,
        risk: ToolRisk? = null,
        private val action: suspend () -> ToolResult = { ToolResult("ok") },
    ) : Tool {
        override val risk: ToolRisk = risk ?: if (readOnly) ToolRisk.READ_ONLY else ToolRisk.WRITE
        override val spec = ToolSpec(name, "test", JsonObject(emptyMap()))
        var executed = 0

        override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
            executed++
            return action()
        }
    }

    private fun provider() = ProviderConfig(
        id = "p1",
        name = "Test",
        baseUrl = "http://localhost/v1",
        model = "test-model",
    )

    private fun defaultConfig(
        approvalMode: ApprovalMode = ApprovalMode.ASK,
        maxSteps: Int = 50,
        maxAutoRisk: ToolRisk = ToolRisk.WRITE,
    ) = RunConfigSource {
        RunConfig(
            provider = provider(),
            apiKey = "sk-test",
            approvalMode = approvalMode,
            maxSteps = maxSteps,
            maxAutoRisk = maxAutoRisk,
        )
    }

    private fun createRunner(
        client: LlmClient,
        store: ChatStore,
        scope: CoroutineScope,
        registry: ToolRegistry = ToolRegistry(emptyList()),
        config: RunConfigSource = defaultConfig(),
        onStart: () -> Unit = {},
    ): AgentRunner {
        var id = 0
        var time = 1_000L
        val now: () -> Long = { time++ }
        val newId: () -> String = { "id_${id++}" }
        val loop = AgentLoop(client, registry, now, newId)
        return AgentRunner(
            loop = loop,
            store = store,
            config = config,
            scope = scope,
            now = now,
            newId = newId,
            onStart = onStart,
            riskOf = { call -> registry.riskOf(call) },
        )
    }

    @Test
    fun saves_user_then_assistant() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val client = FakeLlmClient(listOf(FakeResponse.Success(text = "Ответ")))
            var started = 0
            val runner = createRunner(client, store, this, onStart = { started++ })

            assertTrue(runner.start("s1", "Привет"))
            advanceUntilIdle()

            assertEquals(1, started)
            val messages = store.messages("s1")
            assertEquals(listOf(Role.USER, Role.ASSISTANT), messages.map { it.role })
            assertEquals("Привет", messages[0].content)
            assertEquals("Ответ", messages[1].content)
            assertFalse(runner.state.value.running)
        }
    }

    @Test
    fun second_start_returns_false() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            var started = 0
            val client = object : LlmClient {
                override fun stream(request: LlmRequest): Flow<StreamEvent> = flow {
                    awaitCancellation()
                }
            }
            val runner = createRunner(client, store, this, onStart = { started++ })

            assertTrue(runner.start("s1", "первый"))
            runCurrent()
            assertFalse(runner.start("s1", "второй"))
            assertEquals(1, started)

            runner.cancel()
            advanceUntilIdle()
            assertFalse(runner.state.value.running)
        }
    }

    @Test
    fun blank_text_returns_false() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            var started = 0
            val client = FakeLlmClient(emptyList())
            val runner = createRunner(client, store, this, onStart = { started++ })

            assertFalse(runner.start("s1", "   \n "))
            assertEquals(0, started)
            assertTrue(store.messages("s1").isEmpty())
            assertTrue(client.requests.isEmpty())
        }
    }

    @Test
    fun first_message_sets_title() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val client = FakeLlmClient(listOf(FakeResponse.Success(text = "ok")))
            val runner = createRunner(client, store, this)
            val text = "Первая строка\nвторая строка и ещё немного текста для сорока символов"

            runner.start("s1", text)
            advanceUntilIdle()

            val expected = text.replace(Regex("\\s+"), " ").trim().take(40)
            assertEquals("s1" to expected, store.renamed.first())
        }
    }

    @Test
    fun cancel_saves_partial_text() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val client = object : LlmClient {
                override fun stream(request: LlmRequest): Flow<StreamEvent> = flow {
                    emit(StreamEvent.Text("Часть ответа"))
                    awaitCancellation()
                }
            }
            val runner = createRunner(client, store, this)

            assertTrue(runner.start("s1", "вопрос"))
            runCurrent()
            assertEquals("Часть ответа", runner.state.value.liveText)

            runner.cancel()
            advanceUntilIdle()

            assertFalse(runner.state.value.running)
            val assistant = store.messages("s1").last()
            assertEquals(Role.ASSISTANT, assistant.role)
            assertEquals("Часть ответа\n\n[остановлено]", assistant.content)
        }
    }

    @Test
    fun cancel_during_tool_leaves_repairable_history() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val call = ToolCall("c1", "wait", "{}")
            val client = FakeLlmClient(
                listOf(
                    FakeResponse.Success(toolCalls = listOf(call)),
                    FakeResponse.Success(text = "Готово"),
                ),
            )
            val tool = TestTool("wait", readOnly = true) { awaitCancellation() }
            val runner = createRunner(
                client = client,
                store = store,
                scope = this,
                registry = ToolRegistry(listOf(tool)),
                config = defaultConfig(approvalMode = ApprovalMode.AUTO),
            )

            assertTrue(runner.start("s1", "сделай"))
            runCurrent()
            assertEquals(listOf(call), runner.state.value.activeTools)

            runner.cancel()
            advanceUntilIdle()
            assertFalse(runner.state.value.running)

            assertTrue(runner.start("s1", "продолжай"))
            advanceUntilIdle()

            assertEquals(2, client.requests.size)
            val toolAnswer = client.requests[1].messages.firstOrNull {
                it.role == Role.TOOL && it.toolCallId == "c1"
            }
            assertNotNull(toolAnswer)
            assertTrue(toolAnswer.isError)
            assertEquals("Прервано пользователем", toolAnswer.content)
        }
    }

    @Test
    fun ask_mode_waits_and_approve_runs_tool() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val call = ToolCall("c1", "write", "{}")
            val client = FakeLlmClient(
                listOf(
                    FakeResponse.Success(toolCalls = listOf(call)),
                    FakeResponse.Success(text = "готово"),
                ),
            )
            val tool = TestTool("write", readOnly = false) { ToolResult("записано") }
            val runner = createRunner(
                client = client,
                store = store,
                scope = this,
                registry = ToolRegistry(listOf(tool)),
            )

            assertTrue(runner.start("s1", "запиши"))
            runCurrent()

            assertTrue(runner.state.value.running)
            assertEquals(call, runner.state.value.pendingApproval)
            assertEquals(0, tool.executed)

            runner.resolveApproval("c1", true)
            advanceUntilIdle()

            assertEquals(1, tool.executed)
            val toolMessage = store.messages("s1").first { it.role == Role.TOOL }
            assertEquals("записано", toolMessage.content)
            assertEquals("c1", toolMessage.toolCallId)
            assertFalse(runner.state.value.running)
            assertEquals(null, runner.state.value.pendingApproval)
        }
    }

    @Test
    fun deny_does_not_run_tool() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val call = ToolCall("c1", "write", "{}")
            val client = FakeLlmClient(
                listOf(
                    FakeResponse.Success(toolCalls = listOf(call)),
                    FakeResponse.Success(text = "продолжаю"),
                ),
            )
            val tool = TestTool("write", readOnly = false) { ToolResult("не должно") }
            val runner = createRunner(
                client = client,
                store = store,
                scope = this,
                registry = ToolRegistry(listOf(tool)),
            )

            runner.start("s1", "запиши")
            runCurrent()
            runner.resolveApproval("c1", false)
            advanceUntilIdle()

            assertEquals(0, tool.executed)
            val toolMessage = store.messages("s1").first { it.role == Role.TOOL }
            assertTrue(toolMessage.isError)
            assertEquals("Пользователь отклонил действие", toolMessage.content)
            assertFalse(runner.state.value.running)
        }
    }

    @Test
    fun auto_mode_does_not_wait() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val call = ToolCall("c1", "write", "{}")
            val client = FakeLlmClient(
                listOf(
                    FakeResponse.Success(toolCalls = listOf(call)),
                    FakeResponse.Success(text = "готово"),
                ),
            )
            val tool = TestTool("write", readOnly = false)
            val runner = createRunner(
                client = client,
                store = store,
                scope = this,
                registry = ToolRegistry(listOf(tool)),
                config = defaultConfig(approvalMode = ApprovalMode.AUTO),
            )

            runner.start("s1", "запиши")
            advanceUntilIdle()

            assertEquals(1, tool.executed)
            assertEquals(null, runner.state.value.pendingApproval)
            assertFalse(runner.state.value.running)
        }
    }

    @Test
    fun auto_mode_shell_asks_when_max_auto_risk_is_write() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val call = ToolCall("c1", "shell", "{\"command\":\"ls\"}")
            val client = FakeLlmClient(
                listOf(
                    FakeResponse.Success(toolCalls = listOf(call)),
                    FakeResponse.Success(text = "готово"),
                ),
            )
            val tool = TestTool("shell", readOnly = false, risk = ToolRisk.SHELL)
            val runner = createRunner(
                client = client,
                store = store,
                scope = this,
                registry = ToolRegistry(listOf(tool)),
                config = defaultConfig(approvalMode = ApprovalMode.AUTO, maxAutoRisk = ToolRisk.WRITE),
            )

            runner.start("s1", "выполни")
            runCurrent()

            assertEquals(call, runner.state.value.pendingApproval)
            assertEquals(ToolRisk.SHELL, runner.state.value.pendingRisk)
            assertEquals(0, tool.executed)

            runner.resolveApproval("c1", true)
            advanceUntilIdle()
            assertEquals(1, tool.executed)
            assertEquals(null, runner.state.value.pendingApproval)
            assertEquals(null, runner.state.value.pendingRisk)
        }
    }

    @Test
    fun auto_mode_shell_runs_when_max_auto_risk_is_shell() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val call = ToolCall("c1", "shell", "{\"command\":\"ls\"}")
            val client = FakeLlmClient(
                listOf(
                    FakeResponse.Success(toolCalls = listOf(call)),
                    FakeResponse.Success(text = "готово"),
                ),
            )
            val tool = TestTool("shell", readOnly = false, risk = ToolRisk.SHELL)
            val runner = createRunner(
                client = client,
                store = store,
                scope = this,
                registry = ToolRegistry(listOf(tool)),
                config = defaultConfig(approvalMode = ApprovalMode.AUTO, maxAutoRisk = ToolRisk.SHELL),
            )

            runner.start("s1", "выполни")
            advanceUntilIdle()

            assertEquals(1, tool.executed)
            assertEquals(null, runner.state.value.pendingApproval)
        }
    }

    @Test
    fun auto_mode_self_modify_always_asks_even_with_shell_max() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val call = ToolCall("c1", "build_self", "{}")
            val client = FakeLlmClient(
                listOf(
                    FakeResponse.Success(toolCalls = listOf(call)),
                    FakeResponse.Success(text = "продолжаю"),
                ),
            )
            val tool = TestTool("build_self", readOnly = false, risk = ToolRisk.SELF_MODIFY)
            val runner = createRunner(
                client = client,
                store = store,
                scope = this,
                registry = ToolRegistry(listOf(tool)),
                config = defaultConfig(approvalMode = ApprovalMode.AUTO, maxAutoRisk = ToolRisk.SHELL),
            )

            runner.start("s1", "собери")
            runCurrent()

            assertEquals(call, runner.state.value.pendingApproval)
            assertEquals(ToolRisk.SELF_MODIFY, runner.state.value.pendingRisk)
            assertEquals(0, tool.executed)

            runner.resolveApproval("c1", false)
            advanceUntilIdle()
            assertEquals(0, tool.executed)
            val toolMessage = store.messages("s1").first { it.role == Role.TOOL }
            assertTrue(toolMessage.isError)
            assertEquals("Пользователь отклонил действие", toolMessage.content)
        }
    }

    @Test
    fun auto_mode_pkg_install_always_asks() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val call = ToolCall("c1", "termux_run", "{\"command\":\"pkg install git\"}")
            val client = FakeLlmClient(
                listOf(
                    FakeResponse.Success(toolCalls = listOf(call)),
                    FakeResponse.Success(text = "продолжаю"),
                ),
            )
            val tool = TestTool("termux_run", readOnly = false, risk = ToolRisk.SHELL)
            val runner = createRunner(
                client = client,
                store = store,
                scope = this,
                registry = ToolRegistry(listOf(tool)),
                config = defaultConfig(approvalMode = ApprovalMode.AUTO, maxAutoRisk = ToolRisk.SHELL),
            )

            runner.start("s1", "установи git")
            runCurrent()

            assertEquals(call, runner.state.value.pendingApproval)
            assertEquals(ToolRisk.TERMUX_ADMIN, runner.state.value.pendingRisk)
            assertEquals(0, tool.executed)

            runner.resolveApproval("c1", false)
            advanceUntilIdle()
            assertEquals(0, tool.executed)
        }
    }

    @Test
    fun foreign_call_id_is_ignored() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val call = ToolCall("c1", "write", "{}")
            val client = FakeLlmClient(
                listOf(
                    FakeResponse.Success(toolCalls = listOf(call)),
                    FakeResponse.Success(text = "готово"),
                ),
            )
            val tool = TestTool("write", readOnly = false)
            val runner = createRunner(
                client = client,
                store = store,
                scope = this,
                registry = ToolRegistry(listOf(tool)),
            )

            runner.start("s1", "запиши")
            runCurrent()
            assertNotNull(runner.state.value.pendingApproval)

            runner.resolveApproval("чужой", true)
            runCurrent()
            assertEquals(call, runner.state.value.pendingApproval)
            assertEquals(0, tool.executed)

            runner.resolveApproval("c1", true)
            advanceUntilIdle()
            assertEquals(1, tool.executed)
        }
    }

    @Test
    fun llm_error_goes_to_state_and_running_is_false() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val client = FakeLlmClient(
                listOf(FakeResponse.Failure(LlmException("Сеть недоступна", retryable = false))),
            )
            val runner = createRunner(client, store, this)

            runner.start("s1", "привет")
            advanceUntilIdle()

            assertFalse(runner.state.value.running)
            assertEquals("Сеть недоступна", runner.state.value.error)
        }
    }

    @Test
    fun missing_provider_message_is_shown() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val client = FakeLlmClient(emptyList())
            val runner = createRunner(
                client = client,
                store = store,
                scope = this,
                config = RunConfigSource { throw IllegalStateException("Добавьте провайдера в настройках") },
            )

            runner.start("s1", "привет")
            advanceUntilIdle()

            assertFalse(runner.state.value.running)
            assertEquals("Добавьте провайдера в настройках", runner.state.value.error)
            assertEquals(listOf(Role.USER), store.messages("s1").map { it.role })
        }
    }

    @Test
    fun max_steps_sets_notice() {
        runTest {
            val store = MemoryChatStore(temp.root.absolutePath)
            val call = ToolCall("c1", "read", "{}")
            val client = FakeLlmClient(listOf(FakeResponse.Success(toolCalls = listOf(call))))
            val tool = TestTool("read", readOnly = true)
            val runner = createRunner(
                client = client,
                store = store,
                scope = this,
                registry = ToolRegistry(listOf(tool)),
                config = defaultConfig(maxSteps = 1),
            )

            runner.start("s1", "шаг")
            advanceUntilIdle()

            assertFalse(runner.state.value.running)
            assertTrue(runner.state.value.notice.orEmpty().contains("Достигнут предел шагов"))
            assertEquals(1, client.requests.size)
        }
    }
}
