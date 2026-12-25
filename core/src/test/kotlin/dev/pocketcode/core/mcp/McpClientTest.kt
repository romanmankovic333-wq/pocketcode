package dev.pocketcode.core.mcp

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient

class McpClientTest {
    private lateinit var server: MockWebServer
    private val json = Json { ignoreUnknownKeys = true }

    @BeforeTest
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @AfterTest
    fun tearDown() {
        server.close()
    }

    private fun config(
        url: String = server.url("/mcp").toString(),
        token: String? = "secret",
        header: String? = "Authorization",
        timeout: Int = 10,
    ) = McpServerConfig(
        id = "s1",
        name = "Test",
        url = url,
        authHeader = header,
        authToken = token,
        timeoutSeconds = timeout,
    )

    private fun response(body: String, code: Int = 200, sessionId: String? = null): MockResponse {
        val builder = MockResponse.Builder()
            .code(code)
            .setHeader("Content-Type", "application/json")
            .body(body)
        if (sessionId != null) builder.setHeader("Mcp-Session-Id", sessionId)
        return builder.build()
    }

    @Test
    fun initialize_list_and_call_flow() {
        server.enqueue(
            response(
                """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18","capabilities":{}}}""",
                sessionId = "session-1",
            ),
        )
        server.enqueue(MockResponse.Builder().code(202).build())
        server.enqueue(
            response(
                """{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"echo","description":"Echo text","inputSchema":{"type":"object","properties":{"text":{"type":"string"}}}}]}}""",
            ),
        )
        server.enqueue(
            response(
                """{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"echo: hi"}],"isError":false}}""",
            ),
        )

        val client = HttpMcpClient(config(), OkHttpClient())
        runBlocking {
            client.initialize()
            val tools = client.listTools()
            assertEquals(1, tools.size)
            assertEquals("echo", tools.single().name)
            assertEquals("Echo text", tools.single().description)
            val result = client.callTool("echo", buildJsonObject { put("text", "hi") })
            assertFalse(result.isError)
            assertEquals("echo: hi", result.output)
        }

        val initRequest = server.takeRequest()
        assertEquals("Bearer secret", initRequest.headers["Authorization"])
        assertEquals("/mcp", initRequest.url.encodedPath)
        val initBody = json.parseToJsonElement(initRequest.body!!.utf8()).jsonObject
        assertEquals("initialize", initBody["method"]!!.jsonPrimitive.content)

        val notification = server.takeRequest()
        val notificationBody = json.parseToJsonElement(notification.body!!.utf8()).jsonObject
        assertEquals("notifications/initialized", notificationBody["method"]!!.jsonPrimitive.content)
        assertFalse("id" in notificationBody)

        val listRequest = server.takeRequest()
        assertEquals("session-1", listRequest.headers["Mcp-Session-Id"])
        assertEquals("tools/list", json.parseToJsonElement(listRequest.body!!.utf8()).jsonObject["method"]!!.jsonPrimitive.content)

        val callRequest = server.takeRequest()
        assertEquals("session-1", callRequest.headers["Mcp-Session-Id"])
        val callBody = json.parseToJsonElement(callRequest.body!!.utf8()).jsonObject
        val params = callBody["params"]!!.jsonObject
        assertEquals("echo", params["name"]!!.jsonPrimitive.content)
        assertEquals("hi", params["arguments"]!!.jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test
    fun tools_list_reads_sse_response() {
        server.enqueue(response("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18"}}"""))
        server.enqueue(MockResponse.Builder().code(202).build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .setHeader("Content-Type", "text/event-stream")
                .body(
                    "event: message\n" +
                        "data: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"tools\":[{\"name\":\"sse_tool\",\"description\":\"d\",\"inputSchema\":{\"type\":\"object\",\"properties\":{}}}]}}\n\n",
                )
                .build(),
        )
        val client = HttpMcpClient(config(), OkHttpClient())
        val tools = runBlocking {
            client.initialize()
            client.listTools()
        }
        assertEquals("sse_tool", tools.single().name)
    }

    @Test
    fun http_401_is_mcp_exception_without_token() {
        server.enqueue(response("""{"error":{"message":"bad token secret-token"}}""", code = 401))
        val client = HttpMcpClient(config(token = "secret-token"), OkHttpClient())
        val error = assertFailsWith<McpException> { runBlocking { client.initialize() } }
        assertTrue(error.message.orEmpty().contains("401"), error.message.orEmpty())
        assertFalse(error.message.orEmpty().contains("secret-token"), error.message.orEmpty())
    }

    @Test
    fun jsonrpc_error_is_mcp_exception() {
        server.enqueue(
            response("""{"jsonrpc":"2.0","id":1,"error":{"code":-32601,"message":"Method not found"}}"""),
        )
        val client = HttpMcpClient(config(), OkHttpClient())
        val error = assertFailsWith<McpException> { runBlocking { client.initialize() } }
        assertTrue(error.message.orEmpty().contains("-32601"), error.message.orEmpty())
        assertTrue(error.message.orEmpty().contains("Method not found"), error.message.orEmpty())
    }

    @Test
    fun call_tool_is_error_and_non_text_content() {
        server.enqueue(response("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18"}}"""))
        server.enqueue(MockResponse.Builder().code(202).build())
        server.enqueue(
            response(
                """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"failed"},{"type":"image","mimeType":"image/png"}],"isError":true}}""",
            ),
        )
        val client = HttpMcpClient(config(), OkHttpClient())
        val result = runBlocking {
            client.initialize()
            client.callTool("x", buildJsonObject {})
        }
        assertTrue(result.isError)
        assertTrue(result.output.contains("failed"))
        assertTrue(result.output.contains("[изображение, image/png]"))
    }

    @Test
    fun custom_auth_header_gets_raw_token() {
        server.enqueue(response("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18"}}"""))
        server.enqueue(MockResponse.Builder().code(202).build())
        val client = HttpMcpClient(config(token = "raw-key", header = "X-API-Key"), OkHttpClient())
        runBlocking {
            client.initialize()
        }
        val request = server.takeRequest()
        assertEquals("raw-key", request.headers["X-API-Key"])
    }
}
