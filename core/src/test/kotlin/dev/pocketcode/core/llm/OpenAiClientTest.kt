package dev.pocketcode.core.llm

import dev.pocketcode.core.model.Attachment
import dev.pocketcode.core.model.AttachmentKind
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.model.Role
import dev.pocketcode.core.tools.ToolSpec
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient

class OpenAiClientTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var client: OpenAiClient
    private val json = Json { ignoreUnknownKeys = true }

    @BeforeTest
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OpenAiClient(OkHttpClient())
    }

    @AfterTest
    fun tearDown() {
        server.close()
    }

    private fun provider(
        baseUrl: String = server.url("/v1").toString().trimEnd('/'),
        echoReasoning: Boolean = false,
        extraBodyJson: String? = null,
        vision: Boolean = false,
    ) = ProviderConfig(
        id = "p1",
        name = "Test",
        baseUrl = baseUrl,
        model = "test-model",
        echoReasoning = echoReasoning,
        extraBodyJson = extraBodyJson,
        vision = vision,
    )

    private fun userMessage(text: String = "Привет") = ChatMessage(
        id = "m1",
        role = Role.USER,
        content = text,
        createdAt = 1L,
    )

    private fun sseResponse(vararg dataLines: String): MockResponse {
        val body = dataLines.joinToString("") { "data: $it\n\n" }
        return MockResponse.Builder()
            .code(200)
            .setHeader("Content-Type", "text/event-stream")
            .body(body)
            .build()
    }

    private fun collect(provider: ProviderConfig, messages: List<ChatMessage> = listOf(userMessage())): List<StreamEvent> =
        runBlocking {
            client.stream(LlmRequest(provider, "sk-test", messages, emptyList())).toList()
        }

    @Test
    fun streams_text_then_done() {
        server.enqueue(
            sseResponse(
                """{"choices":[{"delta":{"content":"При"}}]}""",
                """{"choices":[{"delta":{"content":"вет"}}]}""",
                """{"choices":[{"delta":{},"finish_reason":"stop"}]}""",
                "[DONE]",
            ),
        )
        val events = collect(provider())
        assertEquals(listOf(StreamEvent.Text("При"), StreamEvent.Text("вет")), events.dropLast(1))
        val done = events.last()
        assertTrue(done is StreamEvent.Done)
        assertEquals("Привет", done.text)
        assertEquals("stop", done.finishReason)
    }

    @Test
    fun request_body_has_stream_options_and_tools() {
        server.enqueue(sseResponse("""{"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}""", "[DONE]"))
        val tool = ToolSpec(
            name = "read_file",
            description = "Read a file",
            parameters = json.parseToJsonElement("""{"type":"object","properties":{}}""").jsonObject,
        )
        runBlocking {
            client.stream(LlmRequest(provider(), "sk-test", listOf(userMessage()), listOf(tool))).toList()
        }
        val request = server.takeRequest()
        val body = json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals(true, body["stream_options"]!!.jsonObject["include_usage"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("read_file", body["tools"]!!.jsonArray[0].jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(true, body["parallel_tool_calls"]!!.jsonPrimitive.content.toBoolean())
    }

    @Test
    fun reasoning_is_echoed_only_when_enabled() {
        val messages = listOf(
            ChatMessage(id = "m1", role = Role.ASSISTANT, content = "a", createdAt = 1L, reasoning = "думал"),
            ChatMessage(id = "m2", role = Role.ASSISTANT, content = "b", createdAt = 2L, reasoning = null),
            userMessage(),
        )

        server.enqueue(sseResponse("""{"choices":[{"delta":{},"finish_reason":"stop"}]}""", "[DONE]"))
        collect(provider(echoReasoning = true), messages)
        val withReasoning = json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        val enabledMessages = withReasoning["messages"]!!.jsonArray
        assertEquals("думал", enabledMessages[0].jsonObject["reasoning_content"]!!.jsonPrimitive.content)
        assertEquals("", enabledMessages[1].jsonObject["reasoning_content"]!!.jsonPrimitive.content)
        assertFalse("reasoning_content" in enabledMessages[2].jsonObject)

        server.enqueue(sseResponse("""{"choices":[{"delta":{},"finish_reason":"stop"}]}""", "[DONE]"))
        collect(provider(echoReasoning = false), messages)
        val withoutReasoning = json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        val disabledMessages = withoutReasoning["messages"]!!.jsonArray
        assertFalse("reasoning_content" in disabledMessages[0].jsonObject)
        assertFalse("reasoning_content" in disabledMessages[1].jsonObject)
    }

    @Test
    fun extra_body_is_merged() {
        server.enqueue(sseResponse("""{"choices":[{"delta":{},"finish_reason":"stop"}]}""", "[DONE]"))
        collect(provider(extraBodyJson = """{"provider":{"only":["x"]}}"""))
        val body = json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        val only = body["provider"]!!.jsonObject["only"]!!.jsonArray
        assertEquals(1, only.size)
        assertEquals("x", only[0].jsonPrimitive.content)
    }

    @Test
    fun http_429_is_retryable() {
        server.enqueue(
            MockResponse.Builder()
                .code(429)
                .setHeader("Content-Type", "application/json")
                .body("""{"error":{"message":"rate limited"}}""")
                .build(),
        )
        val error = assertFailsWith<LlmException> { collect(provider()) }
        assertEquals(429, error.httpCode)
        assertTrue(error.retryable)
        assertTrue("rate limited" in error.message.orEmpty())
        assertFalse("sk-test" in error.message.orEmpty())
    }

    @Test
    fun http_401_is_not_retryable() {
        server.enqueue(
            MockResponse.Builder()
                .code(401)
                .setHeader("Content-Type", "application/json")
                .body("""{"error":{"message":"invalid api key"}}""")
                .build(),
        )
        val error = assertFailsWith<LlmException> { collect(provider()) }
        assertEquals(401, error.httpCode)
        assertFalse(error.retryable)
        assertTrue("invalid api key" in error.message.orEmpty())
        assertFalse("sk-test" in error.message.orEmpty())
    }

    @Test
    fun broken_stream_is_retryable_error() {
        server.enqueue(
            sseResponse(
                """{"choices":[{"delta":{"content":"начало"}}]}""",
            ),
        )
        val error = assertFailsWith<LlmException> { collect(provider()) }
        assertTrue(error.retryable)
        assertNotNull(error.message)
    }

    @Test
    fun cancelling_collection_closes_connection() {
        val firstEvent = "data: {\"choices\":[{\"delta\":{\"content\":\"a\"}}]}\n\n"
        val body = firstEvent + "x".repeat(8_000)
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .setHeader("Content-Type", "text/event-stream")
                .chunkedBody(body, 1024)
                .throttleBody(1024, 10, TimeUnit.SECONDS)
                .build(),
        )
        var events: List<StreamEvent> = emptyList()
        val elapsed = measureTimeMillis {
            events = runBlocking {
                client.stream(LlmRequest(provider(), "sk-test", listOf(userMessage()), emptyList())).take(1).toList()
            }
        }
        assertEquals(1, events.size)
        assertTrue(events[0] is StreamEvent.Text)
        assertTrue(elapsed < 3_000, "cancellation took ${elapsed}ms")
    }

    @Test
    fun invalid_extra_body_gives_non_retryable_error() {
        val error = assertFailsWith<LlmException> {
            collect(provider(extraBodyJson = "not json"))
        }
        assertFalse(error.retryable)
        assertTrue(error.httpCode == null)
        assertTrue(server.requestCount == 0)
    }

    private fun imageMessage(): ChatMessage {
        val file = File(temp.root, "photo.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val attachment = Attachment(
            id = "att-1",
            kind = AttachmentKind.IMAGE,
            path = file.absolutePath,
            name = "photo.jpg",
            mime = "image/jpeg",
            size = 4,
            thumbnailPath = file.absolutePath,
        )
        return userMessage("Что на фото?").copy(attachments = listOf(attachment))
    }

    @Test
    fun vision_enabled_sends_text_and_image_content_parts() {
        server.enqueue(sseResponse("""{"choices":[{"delta":{"content":"кот"},"finish_reason":"stop"}]}""", "[DONE]"))
        collect(provider(vision = true), listOf(imageMessage()))
        val body = json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        val content = body["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        assertEquals(2, content.size)
        assertEquals("text", content[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue(content[0].jsonObject["text"]!!.jsonPrimitive.content.contains("attachment://att-1"))
        assertEquals("image_url", content[1].jsonObject["type"]!!.jsonPrimitive.content)
        val url = content[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
        assertTrue(url.startsWith("data:image/jpeg;base64,"), url)
    }

    @Test
    fun vision_disabled_keeps_plain_text_with_attachment_id() {
        server.enqueue(sseResponse("""{"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}""", "[DONE]"))
        collect(provider(vision = false), listOf(imageMessage()))
        val body = json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        val content = body["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content
        assertTrue(content.contains("attachment://att-1"))
        assertFalse(content.contains("image_url"))
    }
}
