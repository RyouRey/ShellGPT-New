package com.suirei.shellgpt.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

private val code = SpanStyle(fontFamily = FontFamily.Monospace, background = Chip, color = TextMain)
private val bold = SpanStyle(fontWeight = FontWeight.Bold)
private val heading = Regex("^#{1,6}\\s+")
private val inline = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`|\\*([^*\\s][^*]*)\\*")

/** Markdown ringan: heading, bullet, tebal, miring, kode inline dan blok. */
fun markdown(source: String): AnnotatedString = buildAnnotatedString {
    var inCode = false
    var first = true
    for (line in source.lines()) {
        if (line.trimStart().startsWith("```")) {
            inCode = !inCode
            continue
        }
        if (!first) append('\n')
        first = false
        val title = heading.find(line)
        when {
            inCode -> withStyle(code) { append(line) }
            title != null -> withStyle(bold) { appendInline(line.substring(title.value.length)) }
            line.startsWith("- ") || line.startsWith("* ") -> {
                append("• ")
                appendInline(line.drop(2))
            }
            else -> appendInline(line)
        }
    }
}

private fun AnnotatedString.Builder.appendInline(text: String) {
    var cursor = 0
    for (match in inline.findAll(text)) {
        append(text.substring(cursor, match.range.first))
        val (strong, mono, italic) = match.destructured
        when {
            strong.isNotEmpty() -> withStyle(bold) { append(strong) }
            mono.isNotEmpty() -> withStyle(code) { append(mono) }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
        }
        cursor = match.range.last + 1
    }
    append(text.substring(cursor))
}
