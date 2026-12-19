package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoFontFamily

private sealed interface MdBlock {
    data class TextBlock(val text: String) : MdBlock
    data class CodeBlock(val language: String, val code: String) : MdBlock
}

@Composable
fun FormattedMarkdownText(
    markdown: String,
    textColor: Color,
    modifier: Modifier = Modifier,
    onCopyCode: (String) -> Unit = {},
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.CodeBlock -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(12.dp),
                            ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f))
                                .padding(start = 12.dp, end = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = block.language.uppercase().ifBlank { "CODE" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(block.code))
                                    onCopyCode(block.code)
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = "Copy code",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Text(
                            text = block.code,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = MonoFontFamily,
                                fontSize = 12.5.sp,
                                lineHeight = 19.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                        )
                    }
                }

                is MdBlock.TextBlock -> {
                    val lines = block.text.lines()
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        lines.forEach { rawLine ->
                            val line = rawLine.trimEnd()
                            when {
                                line.isBlank() -> Spacer(modifier = Modifier.height(4.dp))
                                line.startsWith("### ") -> Text(
                                    text = parseInlineStyles(line.removePrefix("### "), MaterialTheme.colorScheme.primary),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = textColor,
                                )
                                line.startsWith("## ") -> Text(
                                    text = parseInlineStyles(line.removePrefix("## "), MaterialTheme.colorScheme.primary),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = textColor,
                                )
                                line.startsWith("# ") -> Text(
                                    text = parseInlineStyles(line.removePrefix("# "), MaterialTheme.colorScheme.primary),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = textColor,
                                )
                                line.startsWith("- ") || line.startsWith("* ") -> Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "•",
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = parseInlineStyles(line.drop(2), MaterialTheme.colorScheme.primary),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = textColor,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                else -> Text(
                                    text = parseInlineStyles(line, MaterialTheme.colorScheme.primary),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = textColor,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun parseMarkdownBlocks(input: String): List<MdBlock> {
    val result = mutableListOf<MdBlock>()
    val lines = input.lines()
    var inCode = false
    var lang = ""
    val buffer = StringBuilder()

    for (line in lines) {
        if (line.trimStart().startsWith("```")) {
            if (inCode) {
                result.add(MdBlock.CodeBlock(lang, buffer.toString().trimEnd()))
                buffer.clear()
                lang = ""
                inCode = false
            } else {
                if (buffer.isNotEmpty()) {
                    result.add(MdBlock.TextBlock(buffer.toString().trimEnd()))
                    buffer.clear()
                }
                lang = line.trimStart().removePrefix("```").trim()
                inCode = true
            }
        } else {
            buffer.appendLine(line)
        }
    }
    if (buffer.isNotEmpty()) {
        if (inCode) {
            result.add(MdBlock.CodeBlock(lang, buffer.toString().trimEnd()))
        } else {
            result.add(MdBlock.TextBlock(buffer.toString().trimEnd()))
        }
    }
    return result
}

private fun parseInlineStyles(text: String, accentColor: Color): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end != -1) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                text.startsWith("`", i) -> {
                    val end = text.indexOf("`", i + 1)
                    if (end != -1) {
                        withStyle(
                            SpanStyle(
                                fontFamily = MonoFontFamily,
                                color = accentColor,
                                background = accentColor.copy(alpha = 0.14f),
                                fontSize = 13.sp,
                            ),
                        ) {
                            append(" ${text.substring(i + 1, end)} ")
                        }
                        i = end + 1
                    } else {
                        append("`")
                        i += 1
                    }
                }
                text.startsWith("_", i) && i + 1 < text.length && text[i + 1] != ' ' -> {
                    val end = text.indexOf("_", i + 1)
                    if (end != -1) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append("_")
                        i += 1
                    }
                }
                else -> {
                    append(text[i])
                    i += 1
                }
            }
        }
    }
}
