package dev.pocketcode.app.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.pocketcode.app.R

sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class ListItem(val text: String) : MdBlock
    data class Code(val lang: String, val text: String) : MdBlock
}

sealed interface MdInline {
    data class Text(val text: String) : MdInline
    data class Bold(val text: String) : MdInline
    data class Code(val text: String) : MdInline
}

fun parseInline(text: String): List<MdInline> {
    val result = mutableListOf<MdInline>()
    val plain = StringBuilder()
    fun flushPlain() {
        if (plain.isNotEmpty()) {
            result.add(MdInline.Text(plain.toString()))
            plain.clear()
        }
    }
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i) {
                flushPlain()
                result.add(MdInline.Code(text.substring(i + 1, end)))
                i = end + 1
                continue
            }
        }
        if (c == '*' && i + 1 < text.length && text[i + 1] == '*') {
            val end = text.indexOf("**", i + 2)
            if (end > i + 1) {
                flushPlain()
                result.add(MdInline.Bold(text.substring(i + 2, end)))
                i = end + 2
                continue
            }
        }
        plain.append(c)
        i++
    }
    flushPlain()
    return result
}

fun parseMarkdown(text: String): List<MdBlock> {
    val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
    val lines = normalized.split('\n')
    val blocks = mutableListOf<MdBlock>()
    val paragraph = StringBuilder()

    fun flushParagraph() {
        if (paragraph.isNotEmpty()) {
            val value = paragraph.toString().trim()
            if (value.isNotEmpty()) blocks.add(MdBlock.Paragraph(value))
            paragraph.clear()
        }
    }

    val headingRegex = Regex("^(#{1,6})\\s+(.*)$")
    val orderedItemRegex = Regex("^(\\d+)\\.\\s+(.*)$")
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        val trimmedStart = line.trimStart()
        if (trimmedStart.startsWith("```")) {
            flushParagraph()
            val lang = trimmedStart.removePrefix("```").trim()
            val code = StringBuilder()
            index++
            while (index < lines.size && lines[index].trim() != "```") {
                if (code.isNotEmpty()) code.append('\n')
                code.append(lines[index])
                index++
            }
            blocks.add(MdBlock.Code(lang = lang, text = code.toString()))
            index++
            continue
        }
        if (trimmedStart.isEmpty()) {
            flushParagraph()
            index++
            continue
        }
        val heading = headingRegex.matchEntire(trimmedStart)
        if (heading != null) {
            flushParagraph()
            blocks.add(MdBlock.Heading(heading.groupValues[1].length, heading.groupValues[2].trim()))
            index++
            continue
        }
        val trimmed = line.trim()
        if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ")) {
            flushParagraph()
            blocks.add(MdBlock.ListItem(trimmed.substring(2).trim()))
            index++
            continue
        }
        val ordered = orderedItemRegex.matchEntire(trimmed)
        if (ordered != null) {
            flushParagraph()
            blocks.add(MdBlock.ListItem(ordered.groupValues[2].trim()))
            index++
            continue
        }
        if (paragraph.isNotEmpty()) paragraph.append('\n')
        paragraph.append(line)
        index++
    }
    flushParagraph()
    return blocks
}

@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(text) { parseMarkdown(text) }
    SelectionContainer {
        Column(modifier = modifier) {
            blocks.forEach { block ->
                when (block) {
                    is MdBlock.Paragraph -> InlineText(
                        text = block.text,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                    is MdBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> MaterialTheme.typography.headlineSmall
                            2 -> MaterialTheme.typography.titleLarge
                            3 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        }
                        Text(
                            text = inlineAnnotatedString(block.text),
                            style = style,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        )
                    }
                    is MdBlock.ListItem -> Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    ) {
                        Text("•", modifier = Modifier.padding(end = 8.dp))
                        InlineText(
                            text = block.text,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    is MdBlock.Code -> CodeBlock(block)
                }
            }
        }
    }
}

@Composable
private fun InlineText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = inlineAnnotatedString(text),
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier,
    )
}

@Composable
private fun inlineAnnotatedString(text: String): AnnotatedString {
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant
    return remember(text, codeBackground) {
        buildAnnotatedString {
            parseInline(text).forEach { part ->
                when (part) {
                    is MdInline.Text -> append(part.text)
                    is MdInline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(part.text)
                    }
                    is MdInline.Code -> withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBackground,
                        ),
                    ) {
                        append(part.text)
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(block: MdBlock.Code) {
    val clipboard = LocalClipboardManager.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = block.lang.ifEmpty { "code" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { clipboard.setText(AnnotatedString(block.text)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.copy))
                    }
                }
                Spacer(Modifier.width(1.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = block.text,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = Color.Unspecified,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
