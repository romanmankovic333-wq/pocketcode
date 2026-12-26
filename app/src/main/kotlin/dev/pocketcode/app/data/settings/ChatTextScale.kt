package dev.pocketcode.app.data.settings

const val CHAT_TEXT_SCALE_MIN = 0.75f
const val CHAT_TEXT_SCALE_MAX = 2.5f
const val CHAT_TEXT_SCALE_DEFAULT = 1f

/** Рабочий репозиторий PocketCode в Termux: подставляется по умолчанию для самосборки и отката. */
const val DEFAULT_REPO_PATH = "/data/data/com.termux/files/home/projects/pocketcode"

fun sanitizeChatTextScale(value: Float): Float {
    if (value.isNaN() || value.isInfinite()) return CHAT_TEXT_SCALE_DEFAULT
    return value.coerceIn(CHAT_TEXT_SCALE_MIN, CHAT_TEXT_SCALE_MAX)
}

fun formatChatTextScale(value: Float): String = "${Math.round(sanitizeChatTextScale(value) * 100)}%"

fun resolveRepoPath(stored: String?): String = stored?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_REPO_PATH
