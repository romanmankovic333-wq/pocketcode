package dev.pocketcode.core.tools

import dev.pocketcode.core.skills.Skill
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class UseSkillToolTest {
    private val ws = File("/tmp/ws")

    private fun skill(name: String, body: String, sha: String = "abc", valid: Boolean = true) = Skill(
        name = name,
        description = "desc",
        body = body,
        sourcePath = "/x/SKILL.md",
        sha256 = sha,
        isValid = valid,
    )

    private fun context() = ToolContext(ws, MutableStateFlow(emptyList()))

    private fun args(name: String) = JsonObject(mapOf("name" to JsonPrimitive(name)))

    @Test
    fun returns_available_skill_body() = runTest {
        val tool = UseSkillTool { listOf(skill("svg-art", "full instructions")) }
        val result = tool.execute(args("svg-art"), context())
        assertFalse(result.isError)
        assertEquals("full instructions", result.output)
        assertTrue(tool.readOnly)
        assertEquals(ToolRisk.READ_ONLY, tool.risk)
    }

    @Test
    fun untrusted_or_disabled_skill_is_not_returned() = runTest {
        // Провайдер доступных скиллов не отдаёт недоверенные/выключенные.
        val tool = UseSkillTool { emptyList() }
        val result = tool.execute(args("secret"), context())
        assertTrue(result.isError)
        assertTrue(result.output.contains("недоступен"), result.output)
    }

    @Test
    fun invalid_skill_is_not_returned() = runTest {
        val tool = UseSkillTool { listOf(skill("broken", "body", valid = false)) }
        val result = tool.execute(args("broken"), context())
        assertTrue(result.isError)
    }

    @Test
    fun truncates_body_to_20000_chars() = runTest {
        val longBody = "я".repeat(25_000)
        val tool = UseSkillTool { listOf(skill("long", longBody)) }
        val result = tool.execute(args("long"), context())
        assertFalse(result.isError)
        assertEquals(UseSkillTool.MAX_CHARS, result.output.length)
        assertEquals(20_000, UseSkillTool.MAX_CHARS)
    }

    @Test
    fun lists_extra_files_of_skill() = runTest {
        val withFiles = skill("perplexity", "body").copy(
            files = listOf("SKILL.md", "scripts/search.py", "references/guide.md"),
        )
        val tool = UseSkillTool { listOf(withFiles) }
        val result = tool.execute(args("perplexity"), context())
        assertFalse(result.isError)
        assertTrue(result.output.contains("scripts/search.py"), result.output)
        assertTrue(result.output.contains("references/guide.md"), result.output)
        assertFalse(result.output.contains("SKILL.md"), result.output)
    }

    @Test
    fun missing_name_parameter_is_error() = runTest {
        val tool = UseSkillTool { emptyList() }
        assertFailsWith<ToolArgumentException> { tool.execute(JsonObject(emptyMap()), context()) }
    }
}
