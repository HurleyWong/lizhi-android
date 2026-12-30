package io.github.hurleywong.lizhi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Bullet(val indent: Int, val text: String) : MdBlock
    data class Ordered(val number: String, val indent: Int, val text: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class CodeBlock(val code: String) : MdBlock
    data object Divider : MdBlock
    data class Paragraph(val text: String) : MdBlock
}

sealed interface MdInline {
    data class Text(val value: String) : MdInline
    data class Bold(val value: String) : MdInline
    data class Italic(val value: String) : MdInline
    data class BoldItalic(val value: String) : MdInline
    data class Strike(val value: String) : MdInline
    data class Code(val value: String) : MdInline
    data class Link(val label: String, val url: String) : MdInline
}

private val headingRegex = Regex("""^(#{1,4})\s+(.+?)\s*#*$""")
private val bulletRegex = Regex("""^(\s*)[-*+]\s+(.+)$""")
private val orderedRegex = Regex("""^(\s*)(\d+)\.\s+(.+)$""")
private val dividerRegex = Regex("""^\s*([-*_])(?:\s*\1){2,}\s*$""")

fun parseMarkdownBlocks(raw: String): List<MdBlock> {
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val blocks = mutableListOf<MdBlock>()
    val paragraph = mutableListOf<String>()
    var i = 0

    fun flushParagraph() {
        if (paragraph.isNotEmpty()) {
            blocks += MdBlock.Paragraph(paragraph.joinToString("\n").trim())
            paragraph.clear()
        }
    }

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        if (trimmed.isEmpty()) {
            flushParagraph()
            i++
            continue
        }

        if (trimmed.startsWith("```")) {
            flushParagraph()
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                codeLines += lines[i]
                i++
            }
            if (i < lines.size) i++
            blocks += MdBlock.CodeBlock(codeLines.joinToString("\n"))
            continue
        }

        if (dividerRegex.matches(trimmed)) {
            flushParagraph()
            blocks += MdBlock.Divider
            i++
            continue
        }

        headingRegex.matchEntire(trimmed)?.let { m ->
            flushParagraph()
            blocks += MdBlock.Heading(m.groupValues[1].length, m.groupValues[2].trim())
            i++
            continue
        }

        if (trimmed.startsWith(">")) {
            flushParagraph()
            val quoteLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines += lines[i].trim().removePrefix(">").trimStart()
                i++
            }
            blocks += MdBlock.Quote(quoteLines.joinToString("\n"))
            continue
        }

        bulletRegex.matchEntire(line)?.let { m ->
            flushParagraph()
            val indent = (m.groupValues[1].replace("\t", "  ").length / 2).coerceAtMost(2)
            blocks += MdBlock.Bullet(indent, m.groupValues[2].trim())
            i++
            continue
        }

        orderedRegex.matchEntire(line)?.let { m ->
            flushParagraph()
            val indent = (m.groupValues[1].replace("\t", "  ").length / 2).coerceAtMost(2)
            blocks += MdBlock.Ordered(m.groupValues[2], indent, m.groupValues[3].trim())
            i++
            continue
        }

        paragraph += trimmed
        i++
    }
    flushParagraph()
    return blocks
}

private val inlineRegex = Regex(
    """`([^`]+)`|\[([^\]]+)]\((https?://[^)\s]+)\)|\*\*\*(.+?)\*\*\*|\*\*(.+?)\*\*|__(.+?)__|~~(.+?)~~|\*([^*]+)\*"""
)

fun parseMarkdownInline(text: String): List<MdInline> {
    val result = mutableListOf<MdInline>()
    var cursor = 0
    for (match in inlineRegex.findAll(text)) {
        if (match.range.first > cursor) {
            result += MdInline.Text(text.substring(cursor, match.range.first))
        }
        val g = match.groupValues
        result += when {
            g[1].isNotEmpty() -> MdInline.Code(g[1])
            g[2].isNotEmpty() -> MdInline.Link(g[2], g[3])
            g[4].isNotEmpty() -> MdInline.BoldItalic(g[4])
            g[5].isNotEmpty() -> MdInline.Bold(g[5])
            g[6].isNotEmpty() -> MdInline.Bold(g[6])
            g[7].isNotEmpty() -> MdInline.Strike(g[7])
            g[8].isNotEmpty() -> MdInline.Italic(g[8])
            else -> MdInline.Text(match.value)
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        result += MdInline.Text(text.substring(cursor))
    }
    return result
}

private fun buildMarkdownAnnotatedString(
    text: String,
    baseColor: Color = TgTextSecondary,
    onLinkClick: ((String) -> Unit)? = null,
): AnnotatedString = buildAnnotatedString {
    parseMarkdownInline(text).forEach { span ->
        when (span) {
            is MdInline.Text -> withStyle(SpanStyle(color = baseColor)) { append(span.value) }
            is MdInline.Bold -> withStyle(
                SpanStyle(color = TgTextPrimary, fontWeight = FontWeight.SemiBold)
            ) { append(span.value) }
            is MdInline.Italic -> withStyle(
                SpanStyle(color = baseColor, fontStyle = FontStyle.Italic)
            ) { append(span.value) }
            is MdInline.BoldItalic -> withStyle(
                SpanStyle(
                    color = TgTextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontStyle = FontStyle.Italic,
                )
            ) { append(span.value) }
            is MdInline.Strike -> withStyle(
                SpanStyle(color = TgTextTertiary, textDecoration = TextDecoration.LineThrough)
            ) { append(span.value) }
            is MdInline.Code -> withStyle(
                SpanStyle(
                    color = TgAccentSoft,
                    fontFamily = Mono,
                    fontSize = 12.sp,
                    background = Color(0x2B3390EC),
                )
            ) { append(" ${span.value} ") }
            is MdInline.Link -> {
                val linkStyle = TextLinkStyles(
                    style = SpanStyle(
                        color = TgAccentSoft,
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.Underline,
                    )
                )
                if (onLinkClick != null) {
                    withLink(LinkAnnotation.Clickable("url", linkStyle) { onLinkClick(span.url) }) {
                        append(span.label)
                    }
                } else {
                    withLink(LinkAnnotation.Url(span.url, linkStyle)) {
                        append(span.label)
                    }
                }
            }
        }
    }
}

@Composable
fun MarkdownNotes(
    markdown: String,
    modifier: Modifier = Modifier,
    onLinkClick: ((String) -> Unit)? = null,
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is MdBlock.Heading -> {
                    val topPad = if (index == 0) 0.dp else 4.dp
                    val fontSize = when (block.level) {
                        1 -> 15.5.sp
                        2 -> 14.5.sp
                        else -> 13.5.sp
                    }
                    Row(
                        modifier = Modifier.padding(top = topPad),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            Modifier
                                .width(3.dp)
                                .height(if (block.level <= 2) 14.dp else 11.dp)
                                .clip(CircleShape)
                                .background(TgAccentSoft)
                        )
                        Text(
                            text = buildMarkdownAnnotatedString(block.text, TgTextPrimary, onLinkClick),
                            fontSize = fontSize,
                            lineHeight = (fontSize.value + 5f).sp,
                            fontWeight = FontWeight.Bold,
                            color = TgTextPrimary,
                        )
                    }
                }

                is MdBlock.Bullet -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indent * 14).dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = if (block.indent == 0) "•" else "◦",
                            color = if (block.indent == 0) TgAccentSoft else TgTextTertiary,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(14.dp),
                        )
                        Text(
                            text = buildMarkdownAnnotatedString(block.text, TgTextSecondary, onLinkClick),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is MdBlock.Ordered -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indent * 14).dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "${block.number}.",
                            color = TgAccentSoft,
                            fontFamily = Mono,
                            fontSize = 12.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.widthIn(min = 20.dp).padding(end = 4.dp),
                        )
                        Text(
                            text = buildMarkdownAnnotatedString(block.text, TgTextSecondary, onLinkClick),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is MdBlock.Quote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x163390EC))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .width(2.5.dp)
                                .height(18.dp)
                                .clip(CircleShape)
                                .background(TgAccentSoft)
                        )
                        Text(
                            text = buildMarkdownAnnotatedString(block.text, TgTextSecondary, onLinkClick),
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is MdBlock.CodeBlock -> {
                    Text(
                        text = block.code,
                        color = TgAccentSoft,
                        fontFamily = Mono,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(TgCanvas)
                            .border(0.6.dp, TgBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }

                MdBlock.Divider -> HorizontalDivider(
                    modifier = Modifier.padding(vertical = 2.dp),
                    thickness = 0.6.dp,
                    color = TgDivider,
                )

                is MdBlock.Paragraph -> Text(
                    text = buildMarkdownAnnotatedString(block.text, TgTextSecondary, onLinkClick),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
        }
    }
}
