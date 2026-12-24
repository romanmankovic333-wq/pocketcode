package dev.pocketcode.core.agent

import dev.pocketcode.core.model.ChatMessage
import dev.pocketcode.core.model.Role

private const val TRUNCATED_TOOL_OUTPUT = "[старый вывод удалён для экономии контекста]"

/** Для каждого tool_call без ответа вставляет сразу после него TOOL-сообщение "Прервано пользователем", isError = true. */
fun repairHistory(history: List<ChatMessage>): List<ChatMessage> {
    val result = mutableListOf<ChatMessage>()
    var changed = false
    var i = 0
    while (i < history.size) {
        val message = history[i]
        result.add(message)
        if (message.role == Role.ASSISTANT && message.toolCalls.isNotEmpty()) {
            val answered = mutableSetOf<String>()
            var j = i + 1
            while (j < history.size && history[j].role == Role.TOOL) {
                val toolMessage = history[j]
                result.add(toolMessage)
                toolMessage.toolCallId?.let { answered.add(it) }
                j++
            }
            for (call in message.toolCalls) {
                if (call.id !in answered) {
                    result.add(
                        ChatMessage(
                            id = "repair_${message.id}_${call.id}",
                            role = Role.TOOL,
                            content = "Прервано пользователем",
                            createdAt = message.createdAt,
                            toolCallId = call.id,
                            toolName = call.name,
                            isError = true,
                        ),
                    )
                    changed = true
                }
            }
            i = j
        } else {
            i++
        }
    }
    return if (changed) result else history
}

private fun messageCost(message: ChatMessage): Int {
    var cost = message.content.length
    cost += message.reasoning?.length ?: 0
    for (call in message.toolCalls) cost += call.argumentsJson.length
    return cost
}

private fun totalCost(history: List<ChatMessage>): Int {
    var total = 0
    for (message in history) total += messageCost(message)
    return total
}

/** Сжимает историю до maxChars. Последние keepLast сообщений не трогает. */
fun trimForContext(history: List<ChatMessage>, maxChars: Int, keepLast: Int = 6): List<ChatMessage> {
    if (totalCost(history) <= maxChars) return history

    val result = history.toMutableList()
    val protectedFrom = (result.size - keepLast).coerceAtLeast(0)
    for (index in 0 until protectedFrom) {
        if (totalCost(result) <= maxChars) break
        val message = result[index]
        if (message.role == Role.TOOL && message.content != TRUNCATED_TOOL_OUTPUT) {
            result[index] = message.copy(content = TRUNCATED_TOOL_OUTPUT)
        }
    }

    while (totalCost(result) > maxChars) {
        val turns = mutableListOf<Int>()
        for (index in result.indices) {
            if (result[index].role == Role.USER) turns.add(index)
        }
        if (turns.size <= 1) break
        val firstTurnStart = turns[0]
        val secondTurnStart = turns[1]
        result.subList(firstTurnStart, secondTurnStart).clear()
    }

    return result
}
