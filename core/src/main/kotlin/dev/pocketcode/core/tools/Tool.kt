package dev.pocketcode.core.tools

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject

import dev.pocketcode.core.model.Attachment

data class ToolSpec(val name: String, val description: String, val parameters: JsonObject)

data class ToolResult(val output: String, val isError: Boolean = false)

enum class TodoStatus { PENDING, IN_PROGRESS, DONE }

data class TodoItem(val text: String, val status: TodoStatus)

data class ToolContext(
    val workspace: File,
    val todos: MutableStateFlow<List<TodoItem>>,
    /** ID текущей сессии: вложения доступны только в её пределах. */
    val sessionId: String = "",
    val visionEnabled: Boolean = false,
    /** Вложения только из истории текущей сессии (только чтение). */
    val sessionAttachments: List<Attachment> = emptyList(),
    /** Изображения, которые инструмент (read_image) добавляет к следующему запросу модели. */
    val pendingAttachments: MutableList<Attachment> = mutableListOf(),
)

/** Ошибка в аргументах модели. Её текст уходит модели как результат инструмента. */
class ToolArgumentException(message: String) : Exception(message)

interface Tool {
    val spec: ToolSpec

    /** true: не требует подтверждения и может идти параллельно с другими readOnly. */
    val readOnly: Boolean

    /** Уровень риска для политики подтверждений. */
    val risk: ToolRisk
        get() = if (readOnly) ToolRisk.READ_ONLY else ToolRisk.WRITE

    suspend fun execute(args: JsonObject, context: ToolContext): ToolResult
}
