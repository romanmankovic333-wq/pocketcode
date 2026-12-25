package dev.pocketcode.app.data.mcp

import dev.pocketcode.core.mcp.McpCallResult
import dev.pocketcode.core.mcp.McpClient
import dev.pocketcode.core.mcp.McpException
import dev.pocketcode.core.mcp.McpServerConfig
import dev.pocketcode.core.mcp.McpToolInfo
import dev.pocketcode.core.termux.TermuxExecutor
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

fun normalizeStdioCommand(raw: String?): String {
    val lines = raw.orEmpty().replace("\r", "").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) return ""
    val joined = StringBuilder(lines.first())
    for (i in 1 until lines.size) {
        val prev = lines[i - 1]
        val glue = prev.endsWith("/") || prev.endsWith("\\") || prev.endsWith("-") || prev.endsWith("=")
        if (!glue) joined.append(' ')
        joined.append(lines[i])
    }
    val out = StringBuilder()
    for (token in joined.toString().split(Regex("\\s+"))) {
        if (token.isEmpty()) continue
        if (out.isNotEmpty() && !out.endsWith(" ") && (out.endsWith("/") || out.endsWith("\\"))) {
            out.append(token)
        } else {
            if (out.isNotEmpty()) out.append(' ')
            out.append(token)
        }
    }
    return out.toString().trim()
}

class StdioMcpClient(
    private val config: McpServerConfig,
    private val executor: TermuxExecutor,
    private val bridgeDir: File,
) : McpClient {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
    private val nextId = AtomicInteger(1)
    private val initMutex = Mutex()
    private val requestMutex = Mutex()
    @Volatile
    private var initialized = false
    private var socket: Socket? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private var controlDir: File? = null
    private var port: Int = 0

    override suspend fun initialize() {
        initMutex.withLock {
            if (initialized) return
            val serverCommand = normalizeStdioCommand(config.command)
            if (serverCommand.isEmpty()) throw McpException("Не указана команда STDIO MCP-сервера")
            withContext(Dispatchers.IO) {
                if (!bridgeDir.exists() && !bridgeDir.mkdirs()) {
                    throw McpException("Не удалось создать папку моста Termux: ${bridgeDir.absolutePath}")
                }
                val script = File(bridgeDir, "bridge.py")
                script.writeText(BRIDGE_SCRIPT, Charsets.UTF_8)
                val probe = ServerSocket(0)
                port = probe.localPort
                probe.close()
                val dir = File(bridgeDir, "run-${config.id}")
                controlDir = dir
                val launch = "python3 ${shellQuote(script.absolutePath)} $port ${shellQuote(serverCommand)}"
                val error = executor.startDetached(launch, TERMUX_HOME, dir)
                if (error != null) {
                    throw McpException(error)
                }
            }
            try {
                connectWithRetry()
                val params = buildJsonObject {
                    put("protocolVersion", "2025-06-18")
                    putJsonObject("capabilities") {}
                    putJsonObject("clientInfo") {
                        put("name", "PocketCode")
                        put("version", "0.2.0")
                    }
                }
                request("initialize", params)
                sendNotification("notifications/initialized")
                initialized = true
            } catch (e: Exception) {
                withContext(Dispatchers.IO) {
                    runCatching { socket?.close() }
                    controlDir?.let { runCatching { executor.stopProcessGroup(it) } }
                }
                throw if (e is McpException) e else McpException(e.message ?: "Ошибка запуска stdio MCP")
            }
        }
    }

    private suspend fun connectWithRetry() = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + 10_000L
        var lastError: String? = null
        while (System.currentTimeMillis() < deadline) {
            var candidate: Socket? = null
            try {
                candidate = Socket()
                candidate.connect(InetSocketAddress("127.0.0.1", port), 300)
                candidate.soTimeout = config.timeoutSeconds.coerceIn(5, 300) * 1000
                socket = candidate
                writer = BufferedWriter(OutputStreamWriter(candidate.getOutputStream(), Charsets.UTF_8))
                reader = BufferedReader(InputStreamReader(candidate.getInputStream(), Charsets.UTF_8))
                return@withContext
            } catch (e: Exception) {
                lastError = e.message
                runCatching { candidate?.close() }
                delay(150)
            }
        }
        throw McpException(
            "Не удалось подключиться к stdio MCP через Termux: ${lastError ?: "таймаут"}. " +
                "Проверьте, что установлен python3 и выдано разрешение Termux.",
        )
    }

    override suspend fun listTools(): List<McpToolInfo> {
        ensureInitialized()
        val result = request("tools/list", JsonObject(emptyMap()))
        val tools = result["tools"] as? JsonArray ?: return emptyList()
        return tools.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val description = (obj["description"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val schema = obj["inputSchema"] as? JsonObject ?: buildJsonObject {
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
                "image" -> "[изображение]"
                "audio" -> "[аудио]"
                "resource" -> {
                    val resource = obj["resource"] as? JsonObject
                    (resource?.get("text") as? JsonPrimitive)?.contentOrNull ?: "[ресурс]"
                }
                else -> obj.toString()
            }
        }
        return McpCallResult(output = parts.joinToString("\n"), isError = isError)
    }

    private suspend fun ensureInitialized() {
        if (!initialized) initialize()
    }

    private suspend fun request(method: String, params: JsonObject): JsonObject {
        val id = nextId.getAndIncrement()
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }
        return sendAndWait(payload, id)
    }

    private suspend fun sendNotification(method: String) = withContext(Dispatchers.IO) {
        requestMutex.withLock {
            val payload = buildJsonObject {
                put("jsonrpc", "2.0")
                put("method", method)
            }
            val out = writer ?: throw McpException("Stdio MCP не подключён")
            try {
                out.write(payload.toString())
                out.newLine()
                out.flush()
            } catch (e: Exception) {
                throw McpException("Не удалось отправить $method в stdio MCP: ${e.message ?: "ошибка"}")
            }
        }
    }

    private suspend fun sendAndWait(payload: JsonObject, expectedId: Int): JsonObject = withContext(Dispatchers.IO) {
        requestMutex.withLock {
            val out = writer ?: throw McpException("Stdio MCP не подключён")
            val input = reader ?: throw McpException("Stdio MCP не подключён")
            try {
                out.write(payload.toString())
                out.newLine()
                out.flush()
                while (true) {
                    val line = input.readLine() ?: throw McpException(
                        "Stdio MCP закрыл соединение" + logTail(),
                    )
                    if (line.isBlank()) continue
                    val parsed = runCatching { json.parseToJsonElement(line) as? JsonObject }.getOrNull() ?: continue
                    val id = (parsed["id"] as? JsonPrimitive)?.intOrNull
                    if (id != expectedId) continue
                    val error = parsed["error"]
                    if (error != null && error !is JsonNull) {
                        val obj = error as? JsonObject
                        val message = (obj?.get("message") as? JsonPrimitive)?.contentOrNull ?: error.toString()
                        val code = (obj?.get("code") as? JsonPrimitive)?.intOrNull
                        throw McpException(if (code != null) "MCP error $code: $message" else "MCP error: $message")
                    }
                    return@withLock parsed["result"] as? JsonObject ?: JsonObject(emptyMap())
                }
                @Suppress("UNREACHABLE_CODE")
                throw McpException("MCP-сервер не вернул ответ")
            } catch (e: McpException) {
                throw e
            } catch (e: Exception) {
                throw McpException("Ошибка stdio MCP: ${e.message ?: e.javaClass.simpleName}", e)
            }
        }
    }

    override suspend fun close() {
        runCatching { writer?.close() }
        runCatching { reader?.close() }
        runCatching { socket?.close() }
        writer = null
        reader = null
        socket = null
        initialized = false
        controlDir?.let { dir ->
            withContext(Dispatchers.IO) {
                runCatching { executor.stopProcessGroup(dir) }
            }
        }
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun logTail(): String {
        val dir = controlDir ?: return ""
        val err = runCatching { File(dir, "err").readText(Charsets.UTF_8).takeLast(800).trim() }.getOrDefault("")
        return if (err.isBlank()) "" else ": $err"
    }

    private companion object {
        const val TERMUX_HOME = "/data/data/com.termux/files/home"
        val BRIDGE_SCRIPT = """
            import sys, socket, subprocess, threading, queue, json
            port = int(sys.argv[1])
            cmd = sys.argv[2]
            proc = subprocess.Popen(
                ["/data/data/com.termux/files/usr/bin/bash", "-lc", cmd],
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                stderr=sys.stderr,
            )
            q = queue.Queue()
            def reader():
                for raw in proc.stdout:
                    line = raw.decode("utf-8", "replace").strip()
                    if not line:
                        continue
                    try:
                        q.put(json.loads(line))
                    except Exception:
                        continue
            threading.Thread(target=reader, daemon=True).start()
            def handle(conn):
                f = conn.makefile("rwb", buffering=0)
                for raw in f:
                    line = raw.decode("utf-8", "replace").strip()
                    if not line:
                        continue
                    try:
                        req = json.loads(line)
                    except Exception:
                        continue
                    proc.stdin.write((json.dumps(req, ensure_ascii=False) + "\n").encode("utf-8"))
                    proc.stdin.flush()
                    if "id" not in req:
                        continue
                    want = req["id"]
                    while True:
                        try:
                            obj = q.get(timeout=0.5)
                        except queue.Empty:
                            if proc.poll() is not None:
                                conn.close()
                                raise SystemExit(1)
                            continue
                        if obj.get("id") == want:
                            f.write((json.dumps(obj, ensure_ascii=False) + "\n").encode("utf-8"))
                            break
                conn.close()
            server = socket.socket()
            server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            server.bind(("127.0.0.1", port))
            server.listen(1)
            while True:
                conn, _ = server.accept()
                handle(conn)
        """.trimIndent()
    }
}
