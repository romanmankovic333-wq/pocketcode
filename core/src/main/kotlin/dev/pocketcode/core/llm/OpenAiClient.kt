package dev.pocketcode.core.llm

import dev.pocketcode.core.model.Attachment
import dev.pocketcode.core.model.AttachmentKind
import dev.pocketcode.core.model.Role
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources

class OpenAiClient(private val client: OkHttpClient) : LlmClient {

    private data class Prepared(
        val httpClient: OkHttpClient,
        val request: Request,
        val apiKey: String,
    )

    override fun stream(request: LlmRequest): Flow<StreamEvent> = flow {
        val prepared = prepare(request)
        emitAll(collect(prepared))
    }

    private fun prepare(request: LlmRequest): Prepared {
        val provider = request.provider
        val tools = if (request.tools.isEmpty()) null else request.tools.map {
            WireTool(function = WireFunctionSpec(it.name, it.description, it.parameters))
        }
        val wireMessages = request.messages.map { message ->
            WireMessage(
                role = message.role,
                content = wireContent(message, provider.vision),
                reasoningContent = if (provider.echoReasoning && message.role == Role.ASSISTANT) {
                    message.reasoning ?: ""
                } else {
                    null
                },
                toolCalls = message.toolCalls.takeIf { it.isNotEmpty() }?.map {
                    WireToolCall(function = WireFunctionCall(it.name, it.argumentsJson), id = it.id)
                },
                toolCallId = message.toolCallId,
            )
        }
        val wireRequest = WireRequest(
            model = provider.model,
            messages = wireMessages,
            tools = tools,
            parallelToolCalls = if (tools != null) provider.parallelToolCalls else null,
            maxTokens = provider.maxOutputTokens,
            temperature = provider.temperature,
        )
        val baseObject = wireJson.encodeToJsonElement(WireRequest.serializer(), wireRequest).jsonObject
        val bodyObject = mergeExtraBody(baseObject, provider.extraBodyJson)
        val body = bodyObject.toString().toRequestBody(JSON_MEDIA_TYPE)

        val headers = Request.Builder()
            .url("${provider.baseUrl.trimEnd('/')}/chat/completions")
            .header("Accept", "text/event-stream")
        if (request.apiKey.isNotEmpty()) {
            headers.header("Authorization", "Bearer ${request.apiKey}")
        }
        val httpRequest = headers.post(body).build()
        val httpClient = client.newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
        return Prepared(httpClient, httpRequest, request.apiKey)
    }

    private fun wireContent(message: dev.pocketcode.core.model.ChatMessage, vision: Boolean): JsonElement {
        val attachments = message.attachments
        val textWithAttachments = if (attachments.isEmpty()) {
            message.content
        } else {
            buildString {
                append(message.content)
                if (isNotEmpty()) append("\n\n")
                append("Вложения сообщения (только чтение, в пределах текущей сессии): ")
                append(
                    attachments.joinToString("; ") { attachment ->
                        val kind = when (attachment.kind) {
                            AttachmentKind.IMAGE -> "изображение"
                            AttachmentKind.VIDEO -> "видео"
                            AttachmentKind.FILE -> "файл"
                        }
                        "attachment://${attachment.id} ($kind, ${attachment.name.ifBlank { attachment.mime }})"
                    },
                )
            }
        }
        val images = if (vision && message.role == Role.USER) {
            attachments.filter { it.kind == AttachmentKind.IMAGE }
        } else {
            emptyList()
        }
        if (images.isEmpty()) return JsonPrimitive(textWithAttachments)
        val parts = mutableListOf<JsonElement>()
        if (textWithAttachments.isNotEmpty()) {
            parts.add(
                buildJsonObject {
                    put("type", "text")
                    put("text", textWithAttachments)
                },
            )
        }
        for (image in images) {
            val file = File(image.thumbnailPath ?: image.path)
            val bytes = try {
                file.readBytes()
            } catch (e: Exception) {
                null
            }
            if (bytes == null || bytes.isEmpty()) {
                parts.add(
                    buildJsonObject {
                        put("type", "text")
                        put("text", "[Изображение недоступно: ${image.name}]")
                    },
                )
                continue
            }
            val mime = image.mime.takeIf { it.startsWith("image/") } ?: "image/jpeg"
            val base64 = Base64.getEncoder().encodeToString(bytes)
            parts.add(
                buildJsonObject {
                    put("type", "image_url")
                    putJsonObject("image_url") {
                        put("url", "data:$mime;base64,$base64")
                    }
                },
            )
        }
        return JsonArray(parts)
    }

    private fun mergeExtraBody(base: JsonObject, extraBodyJson: String?): JsonObject {
        if (extraBodyJson.isNullOrBlank()) return base
        val extra = try {
            wireJson.parseToJsonElement(extraBodyJson)
        } catch (e: Exception) {
            throw LlmException("Дополнительный JSON не является корректным JSON: ${e.message}", retryable = false)
        }
        val extraObject = extra as? JsonObject
            ?: throw LlmException("Дополнительный JSON должен быть JSON-объектом", retryable = false)
        return JsonObject(base + extraObject)
    }

    private fun collect(prepared: Prepared): Flow<StreamEvent> = callbackFlow {
        val accumulator = StreamAccumulator()
        var completed = false

        fun finishWithDone() {
            if (completed) return
            completed = true
            trySend(accumulator.finish())
            close()
        }

        fun fail(error: LlmException) {
            if (completed) return
            completed = true
            close(error)
        }

        val listener = object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) {
                if (!response.isSuccessful) {
                    val code = response.code
                    val bodyText = runCatching { response.body.string() }.getOrDefault("")
                    val message = sanitize(extractErrorMessage(bodyText), prepared.apiKey)
                    val text = if (message.isNotEmpty()) "HTTP $code: $message" else "HTTP $code"
                    fail(LlmException(text, httpCode = code, retryable = code.isRetryableHttpCode()))
                }
            }

            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                if (completed) return
                if (data == "[DONE]") {
                    finishWithDone()
                    return
                }
                val chunk = try {
                    wireJson.decodeFromString(WireChunk.serializer(), data)
                } catch (e: Exception) {
                    fail(LlmException("Не удалось разобрать ответ модели: ${e.message}", retryable = false, cause = e))
                    return
                }
                chunk.error?.let { error ->
                    val message = error.message.ifBlank { "Ошибка модели" }
                    fail(LlmException(sanitize(message, prepared.apiKey), retryable = false))
                    return
                }
                val events = accumulator.accept(chunk)
                for (event in events) {
                    trySend(event)
                }
            }

            override fun onClosed(eventSource: EventSource) {
                if (completed) return
                val done = accumulator.finish()
                if (done.finishReason != null) {
                    completed = true
                    trySend(done)
                    close()
                } else {
                    fail(LlmException("Ответ модели оборвался", retryable = true))
                }
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                if (completed) return
                if (response != null && !response.isSuccessful) {
                    val code = response.code
                    val bodyText = runCatching { response.body.string() }.getOrDefault("")
                    val message = sanitize(extractErrorMessage(bodyText), prepared.apiKey)
                    val text = if (message.isNotEmpty()) "HTTP $code: $message" else "HTTP $code"
                    fail(LlmException(text, httpCode = code, retryable = code.isRetryableHttpCode(), cause = t))
                    return
                }
                val reason = t?.message?.takeIf { it.isNotBlank() } ?: "Сетевая ошибка"
                fail(LlmException(sanitize(reason, prepared.apiKey), retryable = true, cause = t))
            }
        }

        val factory = EventSources.createFactory(prepared.httpClient)
        val eventSource = factory.newEventSource(prepared.request, listener)

        awaitClose { eventSource.cancel() }
    }.buffer(Channel.UNLIMITED)

    private fun Int.isRetryableHttpCode(): Boolean {
        val code = this
        return code == 408 || code == 409 || code == 429 || code in 500..599
    }

    private fun extractErrorMessage(bodyText: String): String {
        val parsed = runCatching {
            val obj = wireJson.parseToJsonElement(bodyText).jsonObject
            val error = obj["error"]
            when (error) {
                is JsonObject -> error["message"]?.jsonPrimitive?.contentOrNull
                is JsonPrimitive -> error.contentOrNull
                else -> null
            }
        }.getOrNull()
        if (!parsed.isNullOrBlank()) return parsed
        return bodyText.take(500)
    }

    private fun sanitize(message: String, apiKey: String): String {
        if (apiKey.isEmpty()) return message
        return message.replace(apiKey, "***")
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
