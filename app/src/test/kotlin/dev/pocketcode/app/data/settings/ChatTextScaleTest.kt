package dev.pocketcode.app.data.settings

import kotlin.test.Test
import kotlin.test.assertEquals

class ChatTextScaleTest {

    @Test
    fun clamps_to_bounds() {
        assertEquals(CHAT_TEXT_SCALE_MIN, sanitizeChatTextScale(0.1f))
        assertEquals(CHAT_TEXT_SCALE_MAX, sanitizeChatTextScale(9f))
        assertEquals(1.25f, sanitizeChatTextScale(1.25f))
    }

    @Test
    fun handles_nan_and_infinity() {
        assertEquals(CHAT_TEXT_SCALE_DEFAULT, sanitizeChatTextScale(Float.NaN))
        assertEquals(CHAT_TEXT_SCALE_DEFAULT, sanitizeChatTextScale(Float.POSITIVE_INFINITY))
    }

    @Test
    fun formats_percent() {
        assertEquals("100%", formatChatTextScale(1f))
        assertEquals("150%", formatChatTextScale(1.5f))
        assertEquals("75%", formatChatTextScale(0.1f))
    }

    @Test
    fun repo_path_defaults_to_working_repo() {
        assertEquals("/data/data/com.termux/files/home/projects/pocketcode", DEFAULT_REPO_PATH)
        assertEquals(DEFAULT_REPO_PATH, resolveRepoPath(null))
        assertEquals(DEFAULT_REPO_PATH, resolveRepoPath(""))
        assertEquals(DEFAULT_REPO_PATH, resolveRepoPath("   "))
        assertEquals("/tmp/repo", resolveRepoPath(" /tmp/repo "))
    }
}
