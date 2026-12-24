package dev.pocketcode.app.ui.chat

import kotlin.test.Test
import kotlin.test.assertEquals

class MarkdownTest {

    @Test
    fun code_block_with_language() {
        assertEquals(
            listOf(MdBlock.Code("kotlin", "val x = 1")),
            parseMarkdown("```kotlin\nval x = 1\n```"),
        )
    }

    @Test
    fun unclosed_code_block_is_code() {
        assertEquals(
            listOf(MdBlock.Code("python", "print(1)")),
            parseMarkdown("```python\nprint(1)"),
        )
    }

    @Test
    fun heading_and_list() {
        assertEquals(
            listOf(
                MdBlock.Heading(1, "Заголовок"),
                MdBlock.ListItem("один"),
                MdBlock.ListItem("два"),
            ),
            parseMarkdown("# Заголовок\n- один\n- два"),
        )
    }

    @Test
    fun plain_text_single_paragraph() {
        assertEquals(
            listOf(MdBlock.Paragraph("Привет мир")),
            parseMarkdown("Привет мир"),
        )
    }

    @Test
    fun inline_markers_inside_code_are_literal() {
        assertEquals(
            listOf(MdInline.Code("**не жирный**")),
            parseInline("`**не жирный**`"),
        )
        assertEquals(
            listOf(MdInline.Text("a "), MdInline.Bold("b"), MdInline.Text(" "), MdInline.Code("c")),
            parseInline("a **b** `c`"),
        )
    }
}
