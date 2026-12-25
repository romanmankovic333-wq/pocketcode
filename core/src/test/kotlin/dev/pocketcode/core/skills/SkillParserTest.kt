package dev.pocketcode.core.skills

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SkillParserTest {
    @Test
    fun parses_valid_frontmatter_and_body() {
        val content = """
            ---
            name: svg-art
            description: When to use: рисование и генерация SVG.
            ---
            Полные инструкции для модели...
        """.trimIndent()
        val skill = SkillParser.parse("svg-art", content, "/ws/.pocketcode/skills/svg-art/SKILL.md")
        assertTrue(skill.isValid)
        assertEquals("svg-art", skill.name)
        assertEquals("When to use: рисование и генерация SVG.", skill.description)
        assertEquals("Полные инструкции для модели...", skill.body)
        assertEquals(64, skill.sha256.length)
        assertEquals(null, skill.error)
    }

    @Test
    fun broken_frontmatter_is_invalid_not_crash() {
        val skill = SkillParser.parse("broken", "just body without header", "/x/SKILL.md")
        assertFalse(skill.isValid)
        assertFalse(skill.error.isNullOrBlank())
        assertEquals("broken", skill.name)
    }

    @Test
    fun missing_description_is_invalid() {
        val content = "---\nname: no-desc\n---\ntext"
        val skill = SkillParser.parse("no-desc", content, "/x/SKILL.md")
        assertFalse(skill.isValid)
        assertTrue(skill.error.orEmpty().contains("description"))
    }

    @Test
    fun empty_body_is_invalid() {
        val content = "---\nname: empty\ndescription: desc\n---\n"
        val skill = SkillParser.parse("empty", content, "/x/SKILL.md")
        assertFalse(skill.isValid)
    }

    @Test
    fun sha256_is_stable_and_changes_with_content() {
        val a = SkillParser.sha256("same")
        val b = SkillParser.sha256("same")
        val c = SkillParser.sha256("same!")
        assertEquals(a, b)
        assertTrue(a != c)
    }

    @Test
    fun cyrillic_name_and_description() {
        val content = "---\nname: рисование\ndescription: Когда использовать: SVG.\n---\nТело"
        val skill = SkillParser.parse("рисование", content, "/x/SKILL.md")
        assertTrue(skill.isValid)
        assertEquals("рисование", skill.name)
        assertEquals("Тело", skill.body)
    }

    @Test
    fun parses_multiline_folded_description() {
        val content = """
            ---
            name: perplexity-search
            description: >-
              Perform AI-powered web searches with real-time information using
              Perplexity models via LiteLLM and OpenRouter.
            metadata:
              catalog: 'https://example.com'
            ---
            # Body
        """.trimIndent()
        val skill = SkillParser.parse("perplexity-search", content, "/x/SKILL.md")
        assertTrue(skill.isValid, skill.error.orEmpty())
        assertEquals(
            "Perform AI-powered web searches with real-time information using Perplexity models via LiteLLM and OpenRouter.",
            skill.description,
        )
        assertEquals("# Body", skill.body)
    }

    @Test
    fun parses_literal_multiline_description() {
        val content = "---\nname: lit\ndescription: |\n  line one\n  line two\n---\ntext"
        val skill = SkillParser.parse("lit", content, "/x/SKILL.md")
        assertTrue(skill.isValid)
        assertEquals("line one\nline two", skill.description)
    }
}
