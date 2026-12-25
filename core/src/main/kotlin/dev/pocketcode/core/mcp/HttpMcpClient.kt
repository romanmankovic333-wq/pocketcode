package dev.pocketcode.core.mcp

import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class HttpMcpClient(
    private val config: McpServerConfig,
    baseClient: OkHttpClient,
) : McpClient {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
    private val timeout = config.timeoutSeconds.coerceIn(5, 300)
    private val httpClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(timeout.toLong(), TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(timeout.toLong() + 5, TimeUnit.SECONDS)
        .build()
    private val nextId = AtomicInteger(1)
    private val initMutex = Mutex()
    @Volatile
    private var initialized = false
    @Volatile
    private var sessionId: String? = null
    @Volatile
    private var protocolVersion: String? = null

    override suspend fun initialize() {
        initMutex.withLock {
            if (initialized) return
            val params = buildJsonObject {
                put("protocolVersion", "2025-06-18")
                putJsonObject("capabilities") {}
                putJsonObject("clientInfo") {
                    put("name", "PocketCode")
                    put("version", "0.2.0")
                }
            }
            val result = request("initialize", params)
            protocolVersion = result["protocolVersion"]?.jsonPrimitive?.contentOrNull
            postNotification("notifications/initialized")
            initialized = true
        }
    }

    private suspend fun ensureInitialized() {
        if (!initialized) initialize()
    }

    override suspend fun listTools(): List<McpToolInfo> {
        ensureInitialized()
        val result = request("tools/list", JsonObject(emptyMap()))
        val tools = result["tools"] as? JsonArray ?: return emptyList()
        return tools.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val description = (obj["description"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val schema = obj["inputSchema"] as? JsonObject
                ?: buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {}
                }
            McpToolInfo(name = name, description = description, inputSchema = schema)
        }
    }

    override suspend fun callTool(name: String, arguments: JsonObject): McpCallResult {
        ensureInitialized()
        val params = buildJsonObject {
            put("name", name)
            put("arguments", arguments)
        }
        val result = request("tools/call", params)
        val isError = (result["isError"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: false
        val content = result["content"] as? JsonArray ?: JsonArray(emptyList())
        val parts = content.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            when ((obj["type"] as? JsonPrimitive)?.contentOrNull) {
                "text" -> (obj["text"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                "image" -> "[изображение${mimeSuffix(obj)}]"
                "audio" -> "[аудио${mimeSuffix(obj)}]"
                "resource" -> {
                    val resource = obj["resource"] as? JsonObject
                    val text = (resource?.get("text") as? JsonPrimitive)?.contentOrNull
                    text ?: "[ресурс]"
                }
                else -> JsonObject(obj).toString()
            }
        }
        return McpCallResult(output = parts.joinToString("\n"), isError = isError)
    }

    private fun mimeSuffix(obj: JsonObject): String {
        val mime = (obj["mimeType"] as? JsonPrimitive)?.contentOrNull
        return if (mime.isNullOrBlank()) "" else ", $mime"
    }

    private suspend fun request(method: String, params: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val id = nextId.getAndIncrement()
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }
        val body = postRaw(payload.toString(), id)
        body ?: throw McpException("MCP-сервер не вернул ответ на $method")
    }

    private suspend fun postNotification(method: String) = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("method", method)
        }
        val httpRequest = buildRequest(payload.toString())
        try {
            httpClient.newCall(httpRequest).execute().use { response ->
                if (!response.isSuccessful) {
                    throw McpException(sanitize("MCP уведомление $method отклонено: HTTP ${response.code}"))
                }
            }
        } catch (e: McpException) {
            throw e
        } catch (e: IOException) {
            throw McpException(sanitize("Сеть недоступна: ${e.message ?: "ошибка"}"), e)
        }
    }

    private fun postRaw(payload: String, expectedId: Int): JsonObject? {
        val httpRequest = buildRequest(payload)
        val response = try {
            httpClient.newCall(httpRequest).execute()
        } catch (e: IOException) {
            throw McpException(sanitize("Сеть недоступна: ${e.message ?: "ошибка"}"), e)
        }
        return response.use {
            sessionId = response.header("Mcp-Session-Id")?.takeIf { it.isNotBlank() } ?: sessionId
            if (!response.isSuccessful) {
                val bodyText = runCatching { response.body.string() }.getOrDefault("")
                val message = extractErrorMessage(bodyText)
                val text = if (message.isNotBlank()) "HTTP ${response.code}: $message" else "HTTP ${response.code}"
                throw McpException(sanitize(text))
            }
            val bodyText = try {
                response.body.string()
            } catch (e: IOException) {
                throw McpException(sanitize("Не удалось прочитать ответ MCP: ${e.message ?: "ошибка"}"), e)
            }
            val contentType = response.header("Content-Type").orEmpty()
            if (contentType.contains("text/event-stream", ignoreCase = true)) {
                parseSse(bodyText, expectedId)
            } else {
                parseResponse(bodyText, expectedId)
            }
        }
    }

    private fun buildRequest(payload: String): Request {
        val builder = Request.Builder()
            .url(config.url)
            .header("Accept", "application/json, text/event-stream")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
        val header = config.authHeader?.takeIf { it.isNotBlank() } ?: "Authorization"
        val token = config.authToken?.takeIf { it.isNotBlank() }
        if (token != null) {
            val value = if (header.equals("Authorization", ignoreCase = true) &&
                !token.startsWith("Bearer ", ignoreCase = true) &&
                !token.startsWith("Basic ", ignoreCase = true)
            ) {
                "Bearer $token"
            } else {
                token
            }
            builder.header(header, value)
        }
        sessionId?.let { builder.header("Mcp-Session-Id", it) }
        protocolVersion?.let { builder.header("MCP-Protocol-Version", it) }
        return builder.build()
    }

    private fun parseSse(body: String, expectedId: Int): JsonObject {
        val data = StringBuilder()
        val messages = mutableListOf<String>()
        fun flush() {
            if (data.isNotEmpty()) {
                messages.add(data.toString())
                data.setLength(0)
            }
        }
        for (rawLine in body.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            if (line.isBlank()) {
                flush()
            } else if (line.startsWith("data:")) {
                val chunk = line.removePrefix("data:").trimStart()
                if (data.isNotEmpty()) data.append('\n')
                data.append(chunk)
            }
        }
        flush()
        for (message in messages) {
            if (message == "[DONE]") continue
            val parsed = runCatching { json.parseToJsonElement(message) as? JsonObject }.getOrNull() ?: continue
            val response = resolveResponse(parsed, expectedId)
            if (response != null) return response
        }
        throw McpException("MCP-сервер вернул пустой SSE-поток")
    }

    private fun parseResponse(body: String, expectedId: Int): JsonObject {
        val parsed = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (e: Exception) {
            throw McpException(sanitize("Некорректный JSON от MCP-сервера: ${e.message ?: "ошибка"}"), e)
        } ?: throw McpException("MCP-сервер вернул не JSON-объект")
        return resolveResponse(parsed, expectedId)
            ?: throw McpException("MCP-сервер вернул ответ без id $expectedId")
    }

    private fun resolveResponse(parsed: JsonObject, expectedId: Int): JsonObject? {
        val id = (parsed["id"] as? JsonPrimitive)?.intOrNull
        if (id != null && id != expectedId) return null
        val error = parsed["error"]
        if (error != null && error !is JsonNull) {
            val obj = error as? JsonObject
            val message = (obj?.get("message") as? JsonPrimitive)?.contentOrNull ?: error.toString()
            val code = (obj?.get("code") as? JsonPrimitive)?.intOrNull
            throw McpException(sanitize(if (code != null) "MCP error $code: $message" else "MCP error: $message"))
        }
        if (id == null) return null // уведомление
        return parsed["result"] as? JsonObject ?: JsonObject(emptyMap())
    }

    private fun extractErrorMessage(bodyText: String): String {
        val parsed = runCatching { json.parseToJsonElement(bodyText) as? JsonObject }.getOrNull()
        val error = parsed?.get("error")
        val message = when (error) {
            is JsonObject -> (error["message"] as? JsonPrimitive)?.contentOrNull
            is JsonPrimitive -> error.contentOrNull
            else -> null
        }
        if (!message.isNullOrBlank()) return message
        return bodyText.take(500)
    }

    private fun sanitize(message: String): String {
        val token = config.authToken?.takeIf { it.isNotBlank() } ?: return message
        return message.replace(token, "***").replace("Bearer $token", "Bearer ***")
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
