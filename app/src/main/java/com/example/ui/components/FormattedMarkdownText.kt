package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BorderCyan
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private sealed interface MdBlock {
    data class TextBlock(val lines: List<String>) : MdBlock
    data class CodeBlock(val language: String, val code: String) : MdBlock
}

@Composable
fun FormattedMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.CodeBlock -> {
                    CodeSnippetCard(
                        language = block.language,
                        code = block.code,
                        onCopy = {
                            copyPlainTextToClipboard(context, block.code, "Code copied")
                        }
                    )
                }
                is MdBlock.TextBlock -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        block.lines.forEach { rawLine ->
                            val line = rawLine.trimEnd()
                            when {
                                line.startsWith("### ") -> {
                                    Text(
                                        text = parseInlineMarkdown(line.removePrefix("### ").trim()),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = CyanGlow,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                line.startsWith("## ") -> {
                                    Text(
                                        text = parseInlineMarkdown(line.removePrefix("## ").trim()),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }
                                line.startsWith("# ") -> {
                                    Text(
                                        text = parseInlineMarkdown(line.removePrefix("# ").trim()),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = CyanGlow,
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }
                                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                                    val bulletBody = line.trimStart().drop(2).trim()
                                    Row(modifier = Modifier.fillMaxWidth().padding(start = 4.dp)) {
                                        Text(
                                            text = "•",
                                            color = CyanGlow,
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.padding(end = 8.dp)
                                        )
                                        Text(
                                            text = parseInlineMarkdown(bulletBody),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = TextPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                                else -> {
                                    Text(
                                        text = parseInlineMarkdown(line),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeSnippetCard(
    language: String,
    code: String,
    onCopy: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF060B18),
        border = BorderStroke(1.dp, BorderCyan.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = language.ifBlank { "code" }.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanGlow
                )
                TextButton(onClick = onCopy) {
                    Icon(
                        Icons.Filled.ContentCopy,
                        contentDescription = "Copy code",
                        tint = CyanGlow,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Copy", style = MaterialTheme.typography.labelSmall, color = CyanGlow)
                }
            }
            Text(
                text = code,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                ),
                color = Color(0xFFD6F3FF),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
            )
        }
    }
}

private fun parseMarkdownBlocks(raw: String): List<MdBlock> {
    val lines = raw.replace("\r\n", "\n").split('\n')
    val blocks = mutableListOf<MdBlock>()
    val textAcc = mutableListOf<String>()
    var inCode = false
    var codeLang = ""
    val codeAcc = mutableListOf<String>()

    fun flushText() {
        val cleaned = textAcc.filter { it.isNotBlank() }
        if (cleaned.isNotEmpty()) {
            blocks.add(MdBlock.TextBlock(cleaned))
        }
        textAcc.clear()
    }

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            if (!inCode) {
                flushText()
                inCode = true
                codeLang = trimmed.removePrefix("```").trim()
                codeAcc.clear()
            } else {
                blocks.add(MdBlock.CodeBlock(codeLang, codeAcc.joinToString("\n")))
                inCode = false
                codeLang = ""
                codeAcc.clear()
            }
        } else if (inCode) {
            codeAcc.add(line)
        } else {
            textAcc.add(line)
        }
    }
    if (inCode && codeAcc.isNotEmpty()) {
        blocks.add(MdBlock.CodeBlock(codeLang, codeAcc.joinToString("\n")))
    }
    flushText()
    return blocks
}

private fun parseInlineMarkdown(line: String): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        while (i < line.length) {
            when {
                line.startsWith("**", i) -> {
                    val end = line.indexOf("**", i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = TextPrimary)) {
                            append(line.substring(i + 2, end))
                        }
                        i = end + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                line.startsWith("`", i) -> {
                    val end = line.indexOf('`', i + 1)
                    if (end > i + 1) {
                        withStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                color = CyanGlow,
                                background = ObsidianBlack.copy(alpha = 0.65f)
                            )
                        ) {
                            append(line.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append('`')
                        i++
                    }
                }
                line.startsWith("*", i) && !line.startsWith("* ", i) -> {
                    val end = line.indexOf('*', i + 1)
                    if (end > i + 1) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = TextSecondary)) {
                            append(line.substring(i + 1, end))
                        }
                        i = end + 1
                    } else {
                        append('*')
                        i++
                    }
                }
                else -> {
                    append(line[i])
                    i++
                }
            }
        }
    }
}

fun copyPlainTextToClipboard(context: Context, text: String, toastMessage: String = "Copied to clipboard") {
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("JARVIS", text))
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }
}
