package dev.pocketcode.core.tools

enum class ToolRisk {
    READ_ONLY,
    WRITE,
    SHELL,
    TERMUX_ADMIN,
    SELF_MODIFY,
}
