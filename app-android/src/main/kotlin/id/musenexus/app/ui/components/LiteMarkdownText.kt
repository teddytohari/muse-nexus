package id.musenexus.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import id.musenexus.app.R

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class BulletItem(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String?, val code: String) : MarkdownBlock
}

/**
 * Lightweight, bounded subset Markdown parser designed for 6 GB RAM Android devices:
 * supports headings (#/##/###), fenced code blocks (```), bullet lists (- / *),
 * inline **bold**, *italic*, and `code`.
 */
object LiteMarkdownParser {
    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isEmpty()) return emptyList()
        val blocks = mutableListOf<MarkdownBlock>()
        val lines = markdown.replace("\r\n", "\n").split('\n')

        var inCodeBlock = false
        var codeLang: String? = null
        val codeBuffer = StringBuilder()
        val paragraphBuffer = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraphBuffer.isNotEmpty()) {
                blocks.add(MarkdownBlock.Paragraph(paragraphBuffer.joinToString("\n")))
                paragraphBuffer.clear()
            }
        }

        for (line in lines) {
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```")) {
                if (inCodeBlock) {
                    blocks.add(MarkdownBlock.CodeBlock(codeLang, codeBuffer.toString().trimEnd('\n')))
                    codeBuffer.setLength(0)
                    codeLang = null
                    inCodeBlock = false
                } else {
                    flushParagraph()
                    codeLang = trimmed.removePrefix("```").trim().ifEmpty { null }
                    inCodeBlock = true
                }
                continue
            }

            if (inCodeBlock) {
                codeBuffer.append(line).append('\n')
                continue
            }

            when {
                trimmed.isEmpty() -> flushParagraph()
                trimmed.startsWith("### ") -> {
                    flushParagraph()
                    blocks.add(MarkdownBlock.Heading(3, trimmed.removePrefix("### ").trim()))
                }
                trimmed.startsWith("## ") -> {
                    flushParagraph()
                    blocks.add(MarkdownBlock.Heading(2, trimmed.removePrefix("## ").trim()))
                }
                trimmed.startsWith("# ") -> {
                    flushParagraph()
                    blocks.add(MarkdownBlock.Heading(1, trimmed.removePrefix("# ").trim()))
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    flushParagraph()
                    blocks.add(MarkdownBlock.BulletItem(trimmed.substring(2).trim()))
                }
                else -> paragraphBuffer.add(line)
            }
        }

        if (inCodeBlock) {
            blocks.add(MarkdownBlock.CodeBlock(codeLang, codeBuffer.toString().trimEnd('\n')))
        }
        flushParagraph()
        return blocks
    }
}

@Composable
fun LiteMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier
) {
    val blocks = remember(markdown) { LiteMarkdownParser.parse(markdown) }
    val clipboard = LocalClipboardManager.current
    val inlineCodeBg = MaterialTheme.colorScheme.surfaceVariant
    val codeBlockBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val codeBlockFg = MaterialTheme.colorScheme.onSurface

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleMedium
                        2 -> MaterialTheme.typography.titleSmall
                        else -> MaterialTheme.typography.labelLarge
                    }
                    Text(
                        text = buildInlineStyledText(block.text, inlineCodeBg),
                        style = style,
                        fontWeight = FontWeight.Bold
                    )
                }
                is MarkdownBlock.Paragraph -> {
                    Text(
                        text = buildInlineStyledText(block.text, inlineCodeBg),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                is MarkdownBlock.BulletItem -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("•", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = buildInlineStyledText(block.text, inlineCodeBg),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                is MarkdownBlock.CodeBlock -> {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = codeBlockBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = block.language ?: "code",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(
                                    onClick = { clipboard.setText(AnnotatedString(block.code)) }
                                ) {
                                    Text(
                                        text = stringResource(R.string.action_copy),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            Text(
                                text = block.code,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    color = codeBlockFg
                                ),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun buildInlineStyledText(
    source: String,
    inlineCodeBg: androidx.compose.ui.graphics.Color
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < source.length) {
        when {
            source.startsWith("**", i) -> {
                val end = source.indexOf("**", i + 2)
                if (end > i + 2) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(source.substring(i + 2, end))
                    pop()
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            source[i] == '`' -> {
                val end = source.indexOf('`', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = inlineCodeBg))
                    append(source.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append('`')
                    i += 1
                }
            }
            source[i] == '*' -> {
                val end = source.indexOf('*', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(source.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append('*')
                    i += 1
                }
            }
            else -> {
                append(source[i])
                i += 1
            }
        }
    }
}
