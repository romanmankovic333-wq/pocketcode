package dev.pocketcode.app

import dev.pocketcode.app.data.db.MessageEntity
import dev.pocketcode.app.data.db.toEntity
import dev.pocketcode.app.data.db.toModel
import dev.pocketcode.app.data.validateProvider
import dev.pocketcode.core.model.Attachment
import dev.pocketcode.core.model.AttachmentKind
import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.ProviderConfig
import dev.pocketcode.core.model.Role
import dev.pocketcode.core.model.TokenUsage
import dev.pocketcode.core.model.ToolCall
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MappersTest {

    @Test
    fun assistant_with_two_tool_calls_roundtrip() {
        val message = ChatMessage(
            id = "m1",
            role = Role.ASSISTANT,
            content = "сейчас прочитаю",
            createdAt = 123L,
            reasoning = "думаю",
            toolCalls = listOf(
                ToolCall("c1", "read_file", """{"path":"a.txt"}"""),
                ToolCall("c2", "list_files", "{}"),
            ),
            usage = TokenUsage(10, 5, 2),
        )
        val entity = message.toEntity("s1")
        assertEquals("s1", entity.sessionId)
        assertEquals(0, entity.seq)
        assertEquals("ASSISTANT", entity.role)
        val restored = entity.toModel()
        assertEquals(message, restored)
    }

    @Test
    fun tool_message_roundtrip() {
        val message = ChatMessage(
            id = "m2",
            role = Role.TOOL,
            content = "ошибка",
            createdAt = 456L,
            toolCallId = "c1",
            toolName = "shell",
            isError = true,
        )
        val entity = message.toEntity("s1")
        val restored = entity.toModel()
        assertEquals(message, restored)
        assertEquals("[]", entity.toolCallsJson)
    }

    @Test
    fun user_message_attachments_roundtrip() {
        val attachment = Attachment(
            id = "a1",
            kind = AttachmentKind.IMAGE,
            path = "/files/attachments/s1/a1_photo.jpg",
            name = "photo.jpg",
            mime = "image/jpeg",
            size = 1234,
            thumbnailPath = "/files/attachments/s1/a1_vision.jpg",
            width = 640,
            height = 480,
        )
        val message = ChatMessage(
            id = "m5",
            role = Role.USER,
            content = "что на фото?",
            createdAt = 789L,
            attachments = listOf(attachment),
        )
        val entity = message.toEntity("s1")
        assertTrue(entity.attachmentsJson.contains("a1"))
        assertEquals(message, entity.toModel())
    }

    @Test
    fun broken_attachments_json_gives_empty_list() {
        val entity = MessageEntity(
            id = "m6",
            sessionId = "s1",
            seq = 0,
            role = "USER",
            content = "x",
            reasoning = null,
            toolCallsJson = "[]",
            toolCallId = null,
            toolName = null,
            isError = false,
            promptTokens = null,
            completionTokens = null,
            cachedTokens = null,
            createdAt = 1L,
            attachmentsJson = "{bad",
        )
        assertTrue(entity.toModel().attachments.isEmpty())
    }

    @Test
    fun broken_tool_calls_json_gives_empty_list() {
        val entity = MessageEntity(
            id = "m3",
            sessionId = "s1",
            seq = 1,
            role = "ASSISTANT",
            content = "x",
            reasoning = null,
            toolCallsJson = "{not valid json",
            toolCallId = null,
            toolName = null,
            isError = false,
            promptTokens = null,
            completionTokens = null,
            cachedTokens = null,
            createdAt = 1L,
        )
        val model = entity.toModel()
        assertTrue(model.toolCalls.isEmpty())
        assertEquals(Role.ASSISTANT, model.role)
    }

    @Test
    fun null_usage_stays_null() {
        val message = ChatMessage(
            id = "m4",
            role = Role.USER,
            content = "привет",
            createdAt = 1L,
            usage = null,
        )
        val entity = message.toEntity("s1")
        assertNull(entity.promptTokens)
        assertNull(entity.completionTokens)
        assertNull(entity.cachedTokens)
        assertNull(entity.toModel().usage)
    }

    @Test
    fun provider_roundtrip() {
        val config = ProviderConfig(
            id = "p1",
            name = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-chat",
            contextWindow = 64_000,
            maxOutputTokens = 4096,
            temperature = 0.7,
            parallelToolCalls = false,
            echoReasoning = true,
            extraBodyJson = """{"provider":{"only":["x"]}}""",
            vision = true,
        )
        val entity = config.toEntity("encrypted-key")
        assertEquals("encrypted-key", entity.apiKeyEncrypted)
        assertEquals(config, entity.toModel())
    }

    @Test
    fun http_remote_rejected() {
        val config = ProviderConfig(
            id = "p1",
            name = "Remote",
            baseUrl = "http://example.com/v1",
            model = "m",
        )
        assertFailsWith<IllegalArgumentException> { validateProvider(config) }
    }

    @Test
    fun http_localhost_allowed() {
        val localhost = ProviderConfig(
            id = "p1",
            name = "Local",
            baseUrl = "http://localhost:8080/v1",
            model = "m",
        )
        assertEquals("http://localhost:8080/v1", validateProvider(localhost).baseUrl)

        val loopback = localhost.copy(baseUrl = "http://127.0.0.1:8080/v1")
        assertEquals("http://127.0.0.1:8080/v1", validateProvider(loopback).baseUrl)
    }

    @Test
    fun trailing_slash_removed() {
        val config = ProviderConfig(
            id = "p1",
            name = "HTTPS",
            baseUrl = "https://api.example.com/v1///",
            model = "m",
        )
        assertEquals("https://api.example.com/v1", validateProvider(config).baseUrl)
    }

    @Test
    fun bad_extra_body_rejected() {
        val broken = ProviderConfig(
            id = "p1",
            name = "X",
            baseUrl = "https://api.example.com/v1",
            model = "m",
            extraBodyJson = "{bad json",
        )
        assertFailsWith<IllegalArgumentException> { validateProvider(broken) }

        val notObject = broken.copy(extraBodyJson = "[]")
        assertFailsWith<IllegalArgumentException> { validateProvider(notObject) }
    }

    @Test
    fun blank_extra_body_becomes_null() {
        val config = ProviderConfig(
            id = "p1",
            name = "X",
            baseUrl = "https://api.example.com/v1",
            model = "m",
            extraBodyJson = "   ",
        )
        assertNull(validateProvider(config).extraBodyJson)
    }
}
