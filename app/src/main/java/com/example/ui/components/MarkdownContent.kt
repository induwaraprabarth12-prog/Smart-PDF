package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFontFamily

private sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class BulletItem(val text: String, val indentLevel: Int) : MarkdownBlock
    data class NumberedItem(val marker: String, val text: String) : MarkdownBlock
    data class BlockQuote(val text: String) : MarkdownBlock
    data object Divider : MarkdownBlock
}

private val NUMBERED_ITEM_REGEX = Regex("^(\\d+\\.)\\s+(.*)$")
private val INLINE_TOKEN_REGEX = Regex("(\\*\\*[^*]+\\*\\*|__[^_]+__|`[^`]+`|\\*[^*\\s][^*]*\\*|(?<!\\w)_[^_\\s][^_]*_(?!\\w))")

@Composable
fun MarkdownContent(
    markdown: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant
    val onCodeColor = MaterialTheme.colorScheme.onSurface
    val bodyStyle = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge
    val itemSpacing = if (compact) 6.dp else 9.dp

    SelectionContainer(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(itemSpacing),
        ) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val headingStyle = when (block.level) {
                            1 -> if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall
                            2 -> if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge
                            else -> MaterialTheme.typography.titleMedium
                        }
                        val topSpace = when (block.level) {
                            1 -> if (compact) 4.dp else 10.dp
                            2 -> if (compact) 3.dp else 8.dp
                            else -> 4.dp
                        }
                        Spacer(modifier = Modifier.height(topSpace))
                        Text(
                            text = parseInlineMarkdown(
                                raw = block.text,
                                boldColor = MaterialTheme.colorScheme.onSurface,
                                codeBg = codeBackground,
                                codeColor = onCodeColor,
                            ),
                            style = headingStyle,
                            color = if (block.level <= 2) primaryColor else MaterialTheme.colorScheme.onSurface,
                        )
                        if (block.level == 1 && !compact) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                thickness = 1.dp,
                            )
                        }
                    }

                    is MarkdownBlock.Paragraph -> {
                        Text(
                            text = parseInlineMarkdown(
                                raw = block.text,
                                boldColor = MaterialTheme.colorScheme.onSurface,
                                codeBg = codeBackground,
                                codeColor = onCodeColor,
                            ),
                            style = bodyStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    is MarkdownBlock.BulletItem -> {
                        val startPadding = (block.indentLevel * 16).dp
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = startPadding),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = if (compact) 7.dp else 9.dp, end = 10.dp)
                                    .width(if (block.indentLevel > 0) 5.dp else 6.dp)
                                    .height(if (block.indentLevel > 0) 5.dp else 6.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (block.indentLevel > 0) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.secondary
                                        },
                                    ),
                            )
                            Text(
                                text = parseInlineMarkdown(
                                    raw = block.text,
                                    boldColor = MaterialTheme.colorScheme.onSurface,
                                    codeBg = codeBackground,
                                    codeColor = onCodeColor,
                                ),
                                style = bodyStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    is MarkdownBlock.NumberedItem -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = block.marker,
                                style = bodyStyle.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = primaryColor,
                                ),
                                modifier = Modifier.width(28.dp),
                            )
                            Text(
                                text = parseInlineMarkdown(
                                    raw = block.text,
                                    boldColor = MaterialTheme.colorScheme.onSurface,
                                    codeBg = codeBackground,
                                    codeColor = onCodeColor,
                                ),
                                style = bodyStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    is MarkdownBlock.BlockQuote -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .clip(RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.5.dp)
                                    .fillMaxHeight()
                                    .background(primaryColor),
                            )
                            Text(
                                text = parseInlineMarkdown(
                                    raw = block.text,
                                    boldColor = MaterialTheme.colorScheme.onSurface,
                                    codeBg = codeBackground,
                                    codeColor = onCodeColor,
                                ),
                                style = bodyStyle.copy(fontStyle = FontStyle.Italic),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }

                    MarkdownBlock.Divider -> {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            thickness = 1.dp,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun parseMarkdownBlocks(markdown: String): List<MarkdownBlock> {
    val lines = markdown.replace("\r\n", "\n").lines()
    val result = mutableListOf<MarkdownBlock>()
    val paragraphBuffer = StringBuilder()

    fun flushParagraph() {
        val text = paragraphBuffer.toString().trim()
        if (text.isNotEmpty()) {
            result.add(MarkdownBlock.Paragraph(text))
        }
        paragraphBuffer.clear()
    }

    for (rawLine in lines) {
        val trimmedStart = rawLine.trimStart()
        val leadingSpaces = rawLine.length - trimmedStart.length
        val trimmed = trimmedStart.trimEnd()

        if (trimmed.isEmpty()) {
            flushParagraph()
            continue
        }

        if (trimmed.matches(Regex("^(-{3,}|\\*{3,}|_{3,})$"))) {
            flushParagraph()
            result.add(MarkdownBlock.Divider)
            continue
        }

        when {
            trimmed.startsWith("### ") -> {
                flushParagraph()
                result.add(MarkdownBlock.Heading(3, trimmed.removePrefix("### ").trim()))
            }

            trimmed.startsWith("## ") -> {
                flushParagraph()
                result.add(MarkdownBlock.Heading(2, trimmed.removePrefix("## ").trim()))
            }

            trimmed.startsWith("# ") -> {
                flushParagraph()
                result.add(MarkdownBlock.Heading(1, trimmed.removePrefix("# ").trim()))
            }

            trimmed.startsWith("> ") -> {
                flushParagraph()
                result.add(MarkdownBlock.BlockQuote(trimmed.removePrefix("> ").trim()))
            }

            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                flushParagraph()
                val content = trimmed.drop(2).trim()
                val indentLevel = (leadingSpaces / 2).coerceIn(0, 2)
                result.add(MarkdownBlock.BulletItem(content, indentLevel))
            }

            else -> {
                val numbered = NUMBERED_ITEM_REGEX.matchEntire(trimmed)
                if (numbered != null) {
                    flushParagraph()
                    result.add(
                        MarkdownBlock.NumberedItem(
                            marker = numbered.groupValues[1],
                            text = numbered.groupValues[2].trim(),
                        ),
                    )
                } else {
                    if (paragraphBuffer.isNotEmpty()) paragraphBuffer.append(' ')
                    paragraphBuffer.append(trimmed)
                }
            }
        }
    }
    flushParagraph()
    return result
}

private fun parseInlineMarkdown(
    raw: String,
    boldColor: androidx.compose.ui.graphics.Color,
    codeBg: androidx.compose.ui.graphics.Color,
    codeColor: androidx.compose.ui.graphics.Color,
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    for (match in INLINE_TOKEN_REGEX.findAll(raw)) {
        if (match.range.first > cursor) {
            append(raw.substring(cursor, match.range.first))
        }
        val token = match.value
        when {
            (token.startsWith("**") && token.endsWith("**")) ||
                (token.startsWith("__") && token.endsWith("__")) -> {
                val inner = token.substring(2, token.length - 2)
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = boldColor))
                append(inner)
                pop()
            }

            token.startsWith("`") && token.endsWith("`") -> {
                val inner = token.substring(1, token.length - 1)
                pushStyle(
                    SpanStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        background = codeBg,
                        color = codeColor,
                    ),
                )
                append(" $inner ")
                pop()
            }

            (token.startsWith("*") && token.endsWith("*")) ||
                (token.startsWith("_") && token.endsWith("_")) -> {
                val inner = token.substring(1, token.length - 1)
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                append(inner)
                pop()
            }

            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < raw.length) {
        append(raw.substring(cursor))
    }
}
