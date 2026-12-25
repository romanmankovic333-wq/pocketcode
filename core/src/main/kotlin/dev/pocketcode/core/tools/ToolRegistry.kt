package dev.pocketcode.core.tools

import dev.pocketcode.core.model.ToolCall
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class ToolRegistry(tools: List<Tool>) {
    private val byName = tools.associateBy { it.spec.name }
    val specs: List<ToolSpec> = tools.map { it.spec }

    fun isReadOnly(name: String): Boolean = byName[name]?.readOnly ?: true

    fun riskOf(call: ToolCall): ToolRisk = byName[call.name]?.risk ?: ToolRisk.READ_ONLY

    suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val tool = byName[call.name] ?: return ToolResult(
            output = "Неизвестный инструмент: ${call.name}. Доступные: ${byName.keys.sorted().joinToString(", ")}",
            isError = true,
        )
        val args = parseObject(call.argumentsJson) ?: return ToolResult(
            output = "Аргументы не являются JSON-объектом: ${call.argumentsJson}",
            isError = true,
        )
        return try {
            tool.execute(args, context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ToolArgumentException) {
            ToolResult(e.message ?: "Ошибка аргументов", isError = true)
        } catch (e: IOException) {
            ToolResult(e.message ?: "Ошибка ввода-вывода", isError = true)
        } catch (e: Exception) {
            ToolResult(e.message ?: e.javaClass.simpleName, isError = true)
        }
    }

    private fun parseObject(json: String): JsonObject? {
        val element = try {
            Json.parseToJsonElement(json)
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        return element as? JsonObject
    }

    companion object {
        fun default(extra: List<Tool> = emptyList()): ToolRegistry = ToolRegistry(
            listOf(
                ReadFileTool(),
                WriteFileTool(),
                EditFileTool(),
                ListFilesTool(),
                SearchFilesTool(),
                ShellTool(),
                TodoTool(),
            ) + extra,
        )
    }
}

internal fun objectSchema(
    properties: List<Pair<String, JsonObject>>,
    required: List<String>,
): JsonObject = buildJsonObject {
    put("type", "object")
    putJsonObject("properties") {
        for ((name, schema) in properties) put(name, schema)
    }
    put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
    put("additionalProperties", false)
}

internal fun stringSchema(description: String): JsonObject = buildJsonObject {
    put("type", "string")
    put("description", description)
}

internal fun intSchema(description: String): JsonObject = buildJsonObject {
    put("type", "integer")
    put("description", description)
}

internal fun boolSchema(description: String): JsonObject = buildJsonObject {
    put("type", "boolean")
    put("description", description)
}

internal fun JsonObject.requiredString(name: String): String {
    val element = this[name] ?: throw ToolArgumentException("Не указан обязательный параметр: $name")
    if (element is JsonNull) throw ToolArgumentException("Не указан обязательный параметр: $name")
    val primitive = element as? JsonPrimitive ?: throw ToolArgumentException("Параметр $name должен быть строкой")
    if (!primitive.isString) throw ToolArgumentException("Параметр $name должен быть строкой")
    return primitive.content
}

internal fun JsonObject.optionalString(name: String): String? {
    val element = this[name] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: throw ToolArgumentException("Параметр $name должен быть строкой")
    if (!primitive.isString) throw ToolArgumentException("Параметр $name должен быть строкой")
    return primitive.content
}

internal fun JsonObject.optionalInt(name: String): Int? {
    val element = this[name] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: throw ToolArgumentException("Параметр $name должен быть числом")
    return primitive.intOrNull ?: throw ToolArgumentException("Параметр $name должен быть целым числом")
}

internal fun JsonObject.optionalBool(name: String): Boolean? {
    val element = this[name] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: throw ToolArgumentException("Параметр $name должен быть логическим значением")
    return primitive.contentOrNull?.toBooleanStrictOrNull()
        ?: throw ToolArgumentException("Параметр $name должен быть true или false")
}

internal fun JsonObject.requiredArray(name: String): JsonArray {
    val element = this[name] ?: throw ToolArgumentException("Не указан обязательный параметр: $name")
    if (element is JsonNull) throw ToolArgumentException("Не указан обязательный параметр: $name")
    return element as? JsonArray ?: throw ToolArgumentException("Параметр $name должен быть массивом")
}

internal fun JsonElement?.asObjectOrThrow(name: String): JsonObject =
    this as? JsonObject ?: throw ToolArgumentException("Элемент параметра $name должен быть объектом")
