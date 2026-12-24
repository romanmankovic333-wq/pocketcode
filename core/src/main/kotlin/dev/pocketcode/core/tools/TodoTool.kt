package dev.pocketcode.core.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class TodoTool : Tool {
    override val spec = ToolSpec(
        name = "todo_write",
        description = "Replace the task plan with the given list. Use for tasks with three or more steps; at most one item may be in_progress.",
        parameters = objectSchema(
            listOf(
                "items" to buildJsonObject {
                    put("type", "array")
                    put("description", "The complete task list, replacing any previous plan.")
                    put(
                        "items",
                        buildJsonObject {
                            put("type", "object")
                            put(
                                "properties",
                                buildJsonObject {
                                    put("text", stringSchema("Task description."))
                                    put(
                                        "status",
                                        buildJsonObject {
                                            put("type", "string")
                                            put(
                                                "enum",
                                                buildJsonArray {
                                                    add(JsonPrimitive("pending"))
                                                    add(JsonPrimitive("in_progress"))
                                                    add(JsonPrimitive("done"))
                                                },
                                            )
                                            put("description", "Task status.")
                                        },
                                    )
                                },
                            )
                            put(
                                "required",
                                buildJsonArray {
                                    add(JsonPrimitive("text"))
                                    add(JsonPrimitive("status"))
                                },
                            )
                            put("additionalProperties", false)
                        },
                    )
                },
            ),
            required = listOf("items"),
        ),
    )

    override val readOnly = true

    override suspend fun execute(args: JsonObject, context: ToolContext): ToolResult {
        val items = args.requiredArray("items")
        val parsed = items.mapIndexed { index, element ->
            val obj = element.asObjectOrThrow("items")
            val text = obj.requiredString("text")
            val statusText = obj.requiredString("status")
            val status = when (statusText) {
                "pending" -> TodoStatus.PENDING
                "in_progress" -> TodoStatus.IN_PROGRESS
                "done" -> TodoStatus.DONE
                else -> throw ToolArgumentException("Неизвестный статус пункта $index: $statusText")
            }
            TodoItem(text = text, status = status)
        }
        val inProgress = parsed.count { it.status == TodoStatus.IN_PROGRESS }
        if (inProgress > 1) {
            throw ToolArgumentException("В плане может быть только один пункт со статусом in_progress, сейчас $inProgress")
        }
        context.todos.value = parsed
        return ToolResult("План обновлён: ${parsed.size} пунктов")
    }
}
