package dev.pocketcode.core.agent

import dev.pocketcode.core.skills.Skill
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

    private fun skill(name: String, description: String, body: String) = Skill(
        name = name,
        description = description,
        body = body,
        sourcePath = "/x/SKILL.md",
        sha256 = "abc",
    )

    @Test
    fun skills_include_only_name_and_description_not_body() {
        val ws = temp.newFolder("ws")
        val prompt = buildSystemPrompt(
            ws,
            date,
            listOf(skill("svg-art", "рисование SVG", "СЕКРЕТНОЕ ТЕЛО ИНСТРУКЦИИ")),
        )
        assertTrue(prompt.contains("- svg-art: рисование SVG"), prompt)
        assertFalse(prompt.contains("СЕКРЕТНОЕ ТЕЛО ИНСТРУКЦИИ"), prompt)
        assertTrue(prompt.contains("use_skill"), prompt)
    }

    @Test
    fun skills_skip_invalid() {
        val ws = temp.newFolder("ws")
        val bad = skill("broken", "desc", "body").copy(isValid = false)
        val prompt = buildSystemPrompt(ws, date, listOf(bad))
        assertFalse(prompt.contains("- broken:"), prompt)
    }

    @Test
    fun skills_block_is_limited_to_4000_chars() {
        val ws = temp.newFolder("ws")
        val many = (1..100).map { i ->
            skill("skill-$i", "о".repeat(200), "body")
        }
        val prompt = buildSystemPrompt(ws, date, many)
        val start = prompt.indexOf("Available skills")
        assertTrue(start >= 0)
        val end = prompt.indexOf("\n\nProject instructions", start)
        val block = prompt.substring(start, if (end < 0) prompt.length else end)
        assertTrue(block.length <= 4200, "block length=${block.length}")
        assertFalse(prompt.contains("- skill-100:"), prompt)
    }
}
