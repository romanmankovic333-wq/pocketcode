package dev.pocketcode.core.agent

import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SystemPromptTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val date = "2026-12-24"

    @Test
    fun includes_agents_md() {
        val ws = temp.newFolder("ws")
        File(ws, "AGENTS.md").writeText("Project rules: X")
        val prompt = buildSystemPrompt(ws, date)
        assertTrue(prompt.contains("Workspace: ${ws.absolutePath}"), prompt)
        assertTrue(prompt.contains("Today: $date."), prompt)
        assertTrue(prompt.contains("\n\nProject instructions (AGENTS.md):\nProject rules: X"), prompt)
    }

    @Test
    fun truncates_long_agents_md() {
        val ws = temp.newFolder("ws")
        File(ws, "AGENTS.md").writeText("A".repeat(25_000))
        val prompt = buildSystemPrompt(ws, date)
        val instructions = prompt.substringAfter("\n\nProject instructions (AGENTS.md):\n")
        assertEquals("A".repeat(20_000), instructions)
        assertFalse(prompt.contains("A".repeat(20_001)))
    }

    @Test
    fun same_input_same_output() {
        val ws = temp.newFolder("ws")
        assertEquals(buildSystemPrompt(ws, date), buildSystemPrompt(ws, date))
    }
}
