package dev.pocketcode.core.agent

import dev.pocketcode.core.model.ApprovalMode
import dev.pocketcode.core.tools.ToolRisk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class ApprovalPolicy {
    /** Повышает риск shell-команды с администрированием пакетов до TERMUX_ADMIN. */
    fun effectiveRisk(base: ToolRisk, argumentsJson: String): ToolRisk {
        if (base != ToolRisk.SHELL) return base
        val command = commandOf(argumentsJson)
        return if (PKG_ADMIN.containsMatchIn(command)) ToolRisk.TERMUX_ADMIN else base
    }

    fun requiresApproval(
        mode: ApprovalMode,
        maxAutoRisk: ToolRisk,
        baseRisk: ToolRisk,
        argumentsJson: String = "",
    ): Boolean {
        val risk = effectiveRisk(baseRisk, argumentsJson)
        if (risk == ToolRisk.READ_ONLY) return false
        if (risk == ToolRisk.TERMUX_ADMIN || risk == ToolRisk.SELF_MODIFY) return true
        return when (mode) {
            ApprovalMode.ASK -> true
            ApprovalMode.AUTO -> {
                val allowed = when (maxAutoRisk) {
                    ToolRisk.READ_ONLY, ToolRisk.WRITE, ToolRisk.SHELL -> maxAutoRisk
                    ToolRisk.TERMUX_ADMIN, ToolRisk.SELF_MODIFY -> ToolRisk.SHELL
                }
                risk.ordinal > allowed.ordinal
            }
        }
    }

    private fun commandOf(argumentsJson: String): String {
        val element = try {
            Json.parseToJsonElement(argumentsJson)
        } catch (e: Exception) {
            return argumentsJson
        }
        val command = (element as? JsonObject)?.get("command") as? JsonPrimitive
        return command?.contentOrNull ?: argumentsJson
    }

    private companion object {
        val PKG_ADMIN = Regex("\\bpkg\\s+(install|uninstall|upgrade|update|add)\\b", RegexOption.IGNORE_CASE)
    }
}
