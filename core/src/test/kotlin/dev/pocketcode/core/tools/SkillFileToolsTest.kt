package dev.pocketcode.core.tools

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class SkillFileToolsTest {
    private val ws = File("/tmp/ws")
    private fun context() = ToolContext(ws, MutableStateFlow(emptyList()))

    @Test
    fun read_tool_delegates_and_is_readonly() = runTest {
        val tool = ReadSkillFileTool { _, skill, path ->
            ToolResult("$skill/$path")
        }
        assertTrue(tool.readOnly)
        assertEquals(ToolRisk.READ_ONLY, tool.risk)
        val result = tool.execute(
            JsonObject(
                mapOf(
                    "skill" to JsonPrimitive("alpha"),
                    "path" to JsonPrimitive("references/guide.md"),
                ),
            ),
            context(),
        )
        assertFalse(result.isError)
        assertEquals("alpha/references/guide.md", result.output)
    }

    @Test
    fun run_tool_delegates_args_and_requires_manual_approval() = runTest {
        var captured: List<String> = emptyList()
        val tool = RunSkillScriptTool { _, skill, path, args ->
            captured = listOf(skill, path) + args
            ToolResult("ok")
        }
        assertFalse(tool.readOnly)
        assertEquals(ToolRisk.TERMUX_ADMIN, tool.risk)
        val result = tool.execute(
            JsonObject(
                mapOf(
                    "skill" to JsonPrimitive("alpha"),
                    "path" to JsonPrimitive("scripts/a.sh"),
                    "args" to JsonArray(listOf(JsonPrimitive("one"), JsonPrimitive("two"))),
                ),
            ),
            context(),
        )
        assertFalse(result.isError)
        assertEquals(listOf("alpha", "scripts/a.sh", "one", "two"), captured)
    }

    @Test
    fun run_tool_rejects_non_string_arg() = runTest {
        val tool = RunSkillScriptTool { _, _, _, _ -> ToolResult("ok") }
        try {
            tool.execute(
                JsonObject(
                    mapOf(
                        "skill" to JsonPrimitive("alpha"),
                        "path" to JsonPrimitive("scripts/a.sh"),
                        "args" to JsonArray(listOf(JsonPrimitive(1))),
                    ),
                ),
                context(),
            )
            error("expected ToolArgumentException")
        } catch (e: ToolArgumentException) {
            assertTrue(e.message.orEmpty().contains("args"))
        }
    }
}
