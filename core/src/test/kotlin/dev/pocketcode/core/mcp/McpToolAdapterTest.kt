package dev.pocketcode.core.mcp

import dev.pocketcode.core.model.ToolCall
import dev.pocketcode.core.tools.ToolContext
import dev.pocketcode.core.tools.ToolRegistry
import dev.pocketcode.core.tools.ToolRisk
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class McpToolAdapterTest {
    private class FakeClient(
        private var result: () -> McpCallResult = { McpCallResult("ok") },
    ) : McpClient {
        var lastTool: String? = null
        var lastArgs: JsonObject? = null

        fun setResult(block: () -> McpCallResult) {
            result = block
        }

        override suspend fun initialize() = Unit
        override suspend fun listTools(): List<McpToolInfo> = emptyList()
        override suspend fun callTool(name: String, arguments: JsonObject): McpCallResult {
            lastTool = name
            lastArgs = arguments
            return result()
        }
    }

    private fun info() = McpToolInfo(
        name = "do.thing",
        description = "Do thing",
        inputSchema = buildJsonObject { put("type", "object") },
    )

    private fun context() = ToolContext(File("/tmp/ws"), MutableStateFlow(emptyList()))

    @Test
    fun adapter_name_schema_risk_and_call() = runBlocking {
        val client = FakeClient { McpCallResult("result") }
        val adapter = McpToolAdapter("my server", info(), client, ToolRisk.SHELL)
        assertEquals("mcp__my_server__do_thing", adapter.spec.name)
        assertEquals("Do thing", adapter.spec.description)
        assertFalse(adapter.readOnly)
        assertEquals(ToolRisk.SHELL, adapter.risk)

        val args = buildJsonObject { put("x", 1) }
        val result = adapter.execute(args, context())
        assertFalse(result.isError)
        assertEquals("result", result.output)
        assertEquals("do.thing", client.lastTool)
        assertEquals(args, client.lastArgs)
    }

    @Test
    fun read_only_risk_is_coerced_to_write() {
        val adapter = McpToolAdapter("s", info(), FakeClient(), ToolRisk.READ_ONLY)
        assertEquals(ToolRisk.WRITE, adapter.risk)
    }

    @Test
    fun output_is_limited_to_30000_chars() = runBlocking {
        val adapter = McpToolAdapter("s", info(), FakeClient { McpCallResult("a".repeat(31_000)) })
        val result = adapter.execute(JsonObject(emptyMap()), context())
        assertFalse(result.isError)
        assertEquals(30_000 + "\n[... вывод обрезан ...]".length, result.output.length)
        assertTrue(result.output.endsWith("[... вывод обрезан ...]"))
    }

    @Test
    fun exception_becomes_error_result() = runBlocking {
        val adapter = McpToolAdapter("s", info(), FakeClient { throw McpException("boom") })
        val result = adapter.execute(JsonObject(emptyMap()), context())
        assertTrue(result.isError)
        assertTrue(result.output.contains("Ошибка MCP"))
        assertTrue(result.output.contains("boom"))
    }

    @Test
    fun is_error_from_server_is_preserved() = runBlocking {
        val adapter = McpToolAdapter("s", info(), FakeClient { McpCallResult("bad input", isError = true) })
        val result = adapter.execute(JsonObject(emptyMap()), context())
        assertTrue(result.isError)
        assertEquals("bad input", result.output)
    }

    @Test
    fun registry_dynamic_tools_can_be_added_and_removed() = runBlocking {
        val registry = ToolRegistry.default()
        val client = FakeClient { McpCallResult("dynamic result") }
        val adapter = McpToolAdapter("server", info(), client, ToolRisk.WRITE)
        registry.replaceDynamic(listOf(adapter))
        assertTrue(registry.specs.any { it.name == adapter.spec.name })
        assertFalse(registry.isReadOnly(adapter.spec.name))

        val result = registry.execute(ToolCall("c1", adapter.spec.name, "{}"), context())
        assertFalse(result.isError)
        assertEquals("dynamic result", result.output)

        registry.replaceDynamic(emptyList())
        assertFalse(registry.specs.any { it.name == adapter.spec.name })
    }
}
