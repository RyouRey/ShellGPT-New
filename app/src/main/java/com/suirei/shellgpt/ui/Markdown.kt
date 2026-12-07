package com.suirei.shellgpt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------
// Markdown untuk jawaban ChatGPT: dipecah per blok (paragraf, heading, daftar, kutipan,
// blok kode, tabel, garis), lalu teks di dalamnya diberi gaya inline (tebal, miring, kode, link).
// ---------------------------------------------------------------------------

private sealed interface Block {
    data class Paragraph(val text: String) : Block
    data class Heading(val level: Int, val text: String) : Block
    data class Item(val marker: String, val text: String, val depth: Int) : Block
    data class Quote(val text: String) : Block
    data class Code(val lang: String, val code: String) : Block
    data class Table(val header: List<String>, val rows: List<List<String>>) : Block
    data object Rule : Block
}

private val headingRe = Regex("^(#{1,6})\\s+(.*)$")
private val ruleRe = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
private val itemRe = Regex("^(\\s*)([-*+]|\\d{1,3}[.)])\\s+(.*)$")
private val tableSepRe = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")

private fun parse(source: String): List<Block> {
    val lines = source.replace("\r\n", "\n").lines()
    val blocks = mutableListOf<Block>()
    val para = mutableListOf<String>()
    fun flush() {
        if (para.isNotEmpty()) blocks += Block.Paragraph(para.joinToString("\n"))
        para.clear()
    }
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.startsWith("```") || trimmed.startsWith("~~~") -> {
                flush()
                val fenceChar = trimmed[0]
                val fenceLen = trimmed.takeWhile { it == fenceChar }.length
                val lang = trimmed.drop(fenceLen).trim()
                val body = mutableListOf<String>()
                // Blok kode bisa berisi blok kode lain (misalnya file Markdown berisi ```json).
                // Pagar dengan nama bahasa membuka blok di dalam; pagar polos menutup yang terakhir dibuka.
                var depth = 0
                i++
                while (i < lines.size) {
                    val t = lines[i].trim()
                    val run = t.takeWhile { it == fenceChar }.length
                    if (run >= 3) {
                        val info = t.drop(run).trim()
                        if (info.isNotEmpty()) depth++
                        else if (depth > 0) depth--
                        else if (run >= fenceLen) break
                    }
                    body += lines[i++]
                }
                blocks += Block.Code(lang, body.joinToString("\n").trimEnd())
            }
            trimmed.isEmpty() -> flush()
            trimmed.startsWith("|") && i + 1 < lines.size && tableSepRe.matches(lines[i + 1]) -> {
                flush()
                val header = cells(trimmed)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trim().startsWith("|")) rows += cells(lines[i++].trim())
                i--
                blocks += Block.Table(header, rows.map { r -> List(header.size) { r.getOrElse(it) { "" } } })
            }
            ruleRe.matches(line) -> { flush(); blocks += Block.Rule }
            headingRe.matches(trimmed) -> {
                flush()
                val m = headingRe.find(trimmed)!!
                blocks += Block.Heading(m.groupValues[1].length, m.groupValues[2])
            }
            itemRe.matches(line) -> {
                flush()
                val m = itemRe.find(line)!!
                val marker = m.groupValues[2].let { if (it[0].isDigit()) it.replace(')', '.') else "•" }
                blocks += Block.Item(marker, m.groupValues[3], m.groupValues[1].length / 2)
            }
            trimmed.startsWith(">") -> {
                flush()
                val quote = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) quote += lines[i++].trim().removePrefix(">").trimStart()
                i--
                blocks += Block.Quote(quote.joinToString("\n"))
            }
            else -> para += line
        }
        i++
    }
    flush()
    return blocks
}

private fun cells(row: String): List<String> =
    row.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }

// ---- Inline ----

private val codeStyle = SpanStyle(fontFamily = Mono, background = Chip, color = TextMain)
private val linkStyle = TextLinkStyles(SpanStyle(color = Accent, textDecoration = TextDecoration.Underline))
private val inlineRe = Regex(
    "`([^`]+)`" +                                    // 1 kode
        "|\\[([^\\]]+)\\]\\((https?://[^\\s)]+)\\)" +   // 2,3 link
        "|\\*\\*(.+?)\\*\\*" +                          // 4 tebal
        "|(?<![\\w*])\\*([^*\\s](?:[^*]*[^*\\s])?)\\*(?![\\w*])" + // 5 miring
        "|(https?://[^\\s)\\]>]+)"                      // 6 URL polos
)

fun inlineMarkdown(text: String): AnnotatedString = buildAnnotatedString { appendInline(text) }

private fun AnnotatedString.Builder.appendInline(text: String) {
    var cursor = 0
    for (m in inlineRe.findAll(text)) {
        append(text.substring(cursor, m.range.first))
        val g = m.groupValues
        when {
            g[1].isNotEmpty() -> withStyle(codeStyle) { append(g[1]) }
            g[2].isNotEmpty() -> withLink(LinkAnnotation.Url(g[3], linkStyle)) { appendInline(g[2]) }
            g[4].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(g[4]) }
            g[5].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInline(g[5]) }
            else -> {
                val url = g[6].trimEnd('.', ',', ';', ':')
                withLink(LinkAnnotation.Url(url, linkStyle)) { append(url) }
                append(g[6].removePrefix(url))
            }
        }
        cursor = m.range.last + 1
    }
    append(text.substring(cursor))
}

// ---- Tampilan ----

/** Menampilkan Markdown sebagai blok-blok Compose. Teks bisa dipilih; link bisa diketuk. */
@Composable
fun MarkdownView(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { parse(text) }
    val body = MaterialTheme.typography.bodyLarge
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.sm + 2.dp)) {
        blocks.forEach { block ->
            when (block) {
                is Block.Paragraph -> SelectionContainer {
                    Text(inlineMarkdown(block.text), style = body, color = TextMain)
                }
                is Block.Heading -> SelectionContainer {
                    Text(
                        inlineMarkdown(block.text),
                        style = if (block.level <= 2) MaterialTheme.typography.titleMedium else body.copy(fontWeight = FontWeight.SemiBold),
                        color = TextMain, modifier = Modifier.padding(top = Space.xs)
                    )
                }
                is Block.Item -> Row(Modifier.padding(start = (block.depth * 16).dp)) {
                    Text(
                        block.marker, style = body, color = if (block.marker == "•") Accent else Muted,
                        modifier = Modifier.widthIn(min = 22.dp)
                    )
                    SelectionContainer(Modifier.weight(1f)) {
                        Text(inlineMarkdown(block.text), style = body, color = TextMain)
                    }
                }
                is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(Accent.copy(alpha = 0.6f)))
                    Spacer(Modifier.width(Space.md))
                    SelectionContainer { Text(inlineMarkdown(block.text), style = body, color = Muted) }
                }
                is Block.Code -> CodeBlock(block.lang, block.code)
                is Block.Table -> TableBlock(block)
                Block.Rule -> HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = Space.xs))
            }
        }
    }
}

@Composable
private fun CodeBlock(lang: String, code: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    val shape = RoundedCornerShape(Radius.sm)
    Column(Modifier.fillMaxWidth().clip(shape).background(Bg).border(1.dp, Line, shape)) {
        Row(
            Modifier.fillMaxWidth().background(Chip.copy(alpha = 0.5f)).padding(start = Space.md, end = Space.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(lang.ifBlank { "kode" }, style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(Radius.sm))
                    .clickable(role = Role.Button) { clipboard.setText(AnnotatedString(code)); copied = true }
                    .padding(horizontal = Space.sm, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy, null,
                    tint = if (copied) Accent else Muted, modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(Space.xs))
                Text(
                    if (copied) "Disalin" else "Salin", style = MaterialTheme.typography.labelSmall,
                    color = if (copied) Accent else Muted
                )
            }
        }
        SelectionContainer {
            Text(
                code, style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono), color = TextMain, softWrap = false,
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(Space.md)
            )
        }
    }
}

@Composable
private fun TableBlock(table: Block.Table) {
    // Lebar kolom dari teks terpanjang, dibatasi supaya tabel lebar tetap bisa digeser.
    val widths = remember(table) {
        table.header.indices.map { c ->
            val longest = (listOf(table.header[c]) + table.rows.map { it[c] }).maxOf { it.length }
            (longest * 8 + 24).coerceIn(64, 260).dp
        }
    }
    val shape = RoundedCornerShape(Radius.sm)
    Box(Modifier.fillMaxWidth().clip(shape).border(1.dp, Line, shape).horizontalScroll(rememberScrollState())) {
        SelectionContainer {
            Column {
                TableRow(table.header, widths, header = true)
                table.rows.forEach { row ->
                    HorizontalDivider(color = Line, modifier = Modifier.width(widths.fold(0.dp) { a, b -> a + b }))
                    TableRow(row, widths, header = false)
                }
            }
        }
    }
}

@Composable
private fun TableRow(cells: List<String>, widths: List<androidx.compose.ui.unit.Dp>, header: Boolean) {
    Row(Modifier.background(if (header) Chip.copy(alpha = 0.6f) else androidx.compose.ui.graphics.Color.Transparent)) {
        cells.forEachIndexed { i, cell ->
            Text(
                inlineMarkdown(cell),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal),
                color = TextMain,
                modifier = Modifier.width(widths[i]).padding(horizontal = Space.md, vertical = Space.sm)
            )
        }
    }
}
