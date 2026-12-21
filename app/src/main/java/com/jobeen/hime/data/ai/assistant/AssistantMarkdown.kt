/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import java.net.URI

/**
 * 只读 Markdown 解析（来源：配置助手移植 S1）。
 *
 * 去重：Hime 此前没有 Markdown 渲染器（LicenseScreen 明确纯文本
 * 原样展示，不做 Markdown 渲染），这是唯一一套。来源是 View
 * （AssistantMarkdownView），Hime 面板是 Compose：解析抽成纯
 * Kotlin 块模型＋[AnnotatedString]，渲染见
 * `input/panel/AssistantMarkdownContent.kt`，不双份 UI。
 * 不解释 HTML、不取网络媒体；链接只认 http／https，且只在用户
 * 点按时由渲染层打开。
 */
data class AssistantMarkdownStyle(
    /** 正文色（ARGB）。 */
    val bodyText: Int,
    /** 行内代码／代码块底色（ARGB）。 */
    val codeSurface: Int,
    /** 链接色（ARGB）。 */
    val link: Int,
)

/** 解析出的一块内容；渲染层按类型画，不再二次解析。 */
sealed interface AssistantMarkdownBlock {
    data class Paragraph(val text: AnnotatedString) : AssistantMarkdownBlock
    data class Heading(val level: Int, val text: AnnotatedString) : AssistantMarkdownBlock
    data class ListItem(val indent: Int, val marker: String, val text: AnnotatedString) : AssistantMarkdownBlock
    data class Quote(val text: AnnotatedString) : AssistantMarkdownBlock
    data class Code(val lines: List<AssistantCodeLine>, val label: String) : AssistantMarkdownBlock
    data class Table(
        val header: List<AnnotatedString>,
        val aligns: List<AssistantTableAlign>,
        val rows: List<List<AnnotatedString>>,
    ) : AssistantMarkdownBlock
}

enum class AssistantTableAlign { START, CENTER, END }

/** 代码块的一行：前景高亮在 [text] 里，整行底色（diff 行）走 [background]。 */
data class AssistantCodeLine(val text: AnnotatedString, val background: Int? = null)

object AssistantMarkdownParser {
    // 网络回复另有 2 MiB 上限；格式化到预算后降级为可选中原文，
    // 保住界内全部来源，不藏 diff 尾巴。
    const val MAX_SOURCE_CHARS = 2 * 1024 * 1024
    const val MAX_FORMATTED_CHARS = 64 * 1024
    const val MAX_BLOCKS = 96
    const val MAX_CELLS = 256
    const val MAX_PARSED_LINES = 4096
    const val MAX_TABLE_COLUMNS = 8
    const val MAX_TABLE_ROWS = 24
    const val MAX_INLINE_TOKENS = 1024
    const val MAX_INLINE_WINDOW = 4096
    const val MAX_NESTING = 6

    fun parseMarkdown(source: String, style: AssistantMarkdownStyle): List<AssistantMarkdownBlock> {
        val palette = AssistantSyntaxPalette(style.codeSurface, style.bodyText)
        val blocks = ArrayList<AssistantMarkdownBlock>()
        val lines = Lines(bounded(source))
        var cells = 0
        fun addBlock(block: AssistantMarkdownBlock) {
            if (blocks.size < MAX_BLOCKS) blocks += block
        }
        while (lines.peek() != null) {
            if (blocks.size >= MAX_BLOCKS - 1 || lines.position >= MAX_FORMATTED_CHARS ||
                lines.taken >= MAX_PARSED_LINES
            ) {
                addBlock(AssistantMarkdownBlock.Paragraph(plain(lines.remaining(), style)))
                break
            }
            val line = lines.peek() ?: break
            if (line.isBlank()) {
                lines.take()
                continue
            }
            // 单个超大行不得反复进内联／块搜索。
            if (line.length > MAX_FORMATTED_CHARS) {
                addBlock(AssistantMarkdownBlock.Paragraph(plain(lines.remaining(), style)))
                break
            }
            val fence = fenceStart.find(line)
            val heading = headingStart.find(line)
            val list = listStart.find(line)
            val tableHeader = tableCells(line)
            val tableSeparator = lines.peek(1)?.let(::tableCells)
            when {
                fence != null -> {
                    lines.take()
                    val marker = fence.groupValues[1]
                    val language = fence.groupValues[2].trim()
                    val code = StringBuilder()
                    var codeLines = 0
                    while (lines.peek() != null) {
                        val candidate = lines.peek() ?: break
                        val trimmed = candidate.trim()
                        if (trimmed.length >= marker.length && trimmed.all { it == marker[0] }) {
                            lines.take()
                            break
                        }
                        if (lines.taken >= MAX_PARSED_LINES || code.length >= MAX_FORMATTED_CHARS) {
                            if (codeLines > 0) code.append('\n')
                            code.append(lines.remaining())
                            lines.finish()
                            break
                        }
                        if (codeLines++ > 0) code.append('\n')
                        code.append(lines.take())
                    }
                    addBlock(codeBlock(code.toString(), language, style, palette))
                }
                heading != null -> {
                    lines.take()
                    val level = heading.groupValues[1].length
                    val value = heading.groupValues[2].replace(trailingHeading, "")
                    addBlock(AssistantMarkdownBlock.Heading(level, inline(value, style)))
                }
                list != null -> {
                    lines.take()
                    val indent = list.groupValues[1].fold(0) { total, char -> total + if (char == '\t') 4 else 1 } / 2
                    val marker = list.groupValues[2].let { if (it.first().isDigit()) it else "•" }
                    val value = inline("$marker " + list.groupValues[3], style)
                    addBlock(AssistantMarkdownBlock.ListItem(indent.coerceAtMost(MAX_NESTING), marker, value))
                }
                quoteStart.containsMatchIn(line) -> {
                    val quote = StringBuilder()
                    while (lines.peek()?.let(quoteStart::containsMatchIn) == true &&
                        lines.taken < MAX_PARSED_LINES && quote.length < MAX_FORMATTED_CHARS
                    ) {
                        if (quote.isNotEmpty()) quote.append('\n')
                        quote.append(requireNotNull(lines.take()).replaceFirst(quoteStart, ""))
                    }
                    addBlock(AssistantMarkdownBlock.Quote(inline(quote.toString(), style)))
                }
                tableHeader != null && tableSeparator != null &&
                    tableHeader.size == tableSeparator.size && cells + tableHeader.size < MAX_CELLS - 1 &&
                    tableSeparator.all { tableDivider.matches(it) } -> {
                    lines.take(); lines.take()
                    cells += tableHeader.size
                    val aligns = tableSeparator.map {
                        when {
                            it.startsWith(':') && it.endsWith(':') -> AssistantTableAlign.CENTER
                            it.endsWith(':') -> AssistantTableAlign.END
                            else -> AssistantTableAlign.START
                        }
                    }
                    val rows = ArrayList<List<AnnotatedString>>()
                    while (rows.size < MAX_TABLE_ROWS && lines.taken < MAX_PARSED_LINES &&
                        lines.position < MAX_FORMATTED_CHARS && cells + tableHeader.size < MAX_CELLS - 1
                    ) {
                        val values = lines.peek()?.let(::tableCells) ?: break
                        if (values.size != tableHeader.size) break
                        lines.take()
                        cells += tableHeader.size
                        rows += values.map { inline(it, style) }
                    }
                    addBlock(AssistantMarkdownBlock.Table(
                        header = tableHeader.map { inline(it, style) },
                        aligns = aligns,
                        rows = rows,
                    ))
                }
                else -> {
                    val paragraph = StringBuilder(requireNotNull(lines.take()))
                    while (lines.peek()?.let { !it.isBlank() && !startsBlock(it, lines.peek(1)) } == true &&
                        lines.taken < MAX_PARSED_LINES && paragraph.length < MAX_FORMATTED_CHARS
                    ) {
                        paragraph.append('\n').append(lines.take())
                    }
                    addBlock(AssistantMarkdownBlock.Paragraph(inline(paragraph.toString(), style)))
                }
            }
        }
        return blocks
    }

    fun parseCode(source: String, language: String, style: AssistantMarkdownStyle): List<AssistantMarkdownBlock> {
        val palette = AssistantSyntaxPalette(style.codeSurface, style.bodyText)
        return listOf(codeBlock(bounded(source), language, style, palette))
    }

    fun parseDiff(source: String, language: String, style: AssistantMarkdownStyle): List<AssistantMarkdownBlock> {
        val palette = AssistantSyntaxPalette(style.codeSurface, style.bodyText)
        return listOf(codeBlock(bounded(source), language, style, palette, diff = true))
    }

    private fun bounded(source: String): String {
        if (source.length <= MAX_SOURCE_CHARS) return source
        val end = if (source[MAX_SOURCE_CHARS - 1].isHighSurrogate()) MAX_SOURCE_CHARS - 1 else MAX_SOURCE_CHARS
        return source.substring(0, end) + "\n…"
    }

    private fun plain(text: String, style: AssistantMarkdownStyle): AnnotatedString =
        AnnotatedString(text, SpanStyle(color = androidx.compose.ui.graphics.Color(style.bodyText)))

    private fun codeBlock(
        source: String,
        language: String,
        style: AssistantMarkdownStyle,
        palette: AssistantSyntaxPalette,
        diff: Boolean = language.trim().equals("diff", ignoreCase = true),
    ): AssistantMarkdownBlock.Code {
        val label = if (diff) "diff" else language.trim().take(32)
        return AssistantMarkdownBlock.Code(highlighted(source, language, diff, style, palette), label)
    }

    private fun highlighted(
        source: String,
        language: String,
        diff: Boolean,
        style: AssistantMarkdownStyle,
        palette: AssistantSyntaxPalette,
    ): List<AssistantCodeLine> {
        val plan = AssistantSyntaxHighlighter.scan(source, language, diff)
        val mono = SpanStyle(
            fontFamily = FontFamily.Monospace,
            color = androidx.compose.ui.graphics.Color(style.bodyText),
        )
        // 行数封顶：至多物化 MAX_PARSED_LINES 行，余下整段作
        // 一个纯文本行保留（不丢内容）。不限行数时，数十万行
        // 的短行代码/diff 会逐行建对象冻住或撑爆进程。
        val parts = source.split('\n', limit = MAX_PARSED_LINES + 1)
        if (plan.tokens.isEmpty()) {
            return parts.map {
                AssistantCodeLine(AnnotatedString(it, mono))
            }
        }
        // 按行切 token：行底色（diff 行）与前景高亮分开给渲染层。
        var offset = 0
        return parts.map { text ->
            val start = offset
            val end = start + text.length
            offset = end + 1
            if ('\n' in text) {
                // 封顶后的余段：整段纯文本，不再逐行高亮。
                return@map AssistantCodeLine(AnnotatedString(text, mono))
            }
            val builder = AnnotatedString.Builder()
            builder.pushStyle(mono)
            builder.append(text)
            builder.pop()
            var background: Int? = null
            for (token in plan.tokens) {
                if (token.end <= start || token.start >= end) continue
                val from = (token.start - start).coerceIn(0, text.length)
                val to = (token.end - start).coerceIn(0, text.length)
                if (from >= to) continue
                if (token.kind == AssistantSyntaxHighlighter.Kind.ADDED_LINE ||
                    token.kind == AssistantSyntaxHighlighter.Kind.REMOVED_LINE
                ) {
                    background = palette.background(token.tone)
                }
                builder.addStyle(
                    SpanStyle(color = androidx.compose.ui.graphics.Color(palette.foreground(token.kind, token.tone))),
                    from, to,
                )
            }
            AssistantCodeLine(builder.toAnnotatedString(), background)
        }
    }

    private fun startsBlock(line: String, next: String?): Boolean =
        fenceStart.containsMatchIn(line) || headingStart.containsMatchIn(line) ||
            listStart.containsMatchIn(line) || quoteStart.containsMatchIn(line) ||
            (tableCells(line)?.let { header ->
                next?.let(::tableCells)?.let { divider ->
                    header.size == divider.size && divider.all { tableDivider.matches(it) }
                }
            } == true)

    /** 管道号在代码与转义之外才分列，列数有上限。 */
    private fun tableCells(line: String): List<String>? {
        if (line.length > MAX_FORMATTED_CHARS || !line.contains('|')) return null
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var ticks = 0
        var index = 0
        while (index < line.length) {
            val char = line[index]
            when {
                char == '\\' && index + 1 < line.length -> {
                    cell.append(char).append(line[index + 1]); index += 2
                }
                char == 96.toChar() -> {
                    val start = index
                    while (index < line.length && line[index] == char) index++
                    val count = index - start
                    if (ticks == 0) ticks = count else if (ticks == count) ticks = 0
                    cell.append(line, start, index)
                }
                char == '|' && ticks == 0 -> {
                    cells.add(cell.toString().trim()); cell.setLength(0); index++
                    if (cells.size > MAX_TABLE_COLUMNS + 1) return null
                }
                else -> {
                    cell.append(char); index++
                }
            }
        }
        cells.add(cell.toString().trim())
        if (cells.firstOrNull().isNullOrEmpty() && line.trimStart().startsWith('|')) cells.removeAt(0)
        if (cells.lastOrNull().isNullOrEmpty() && line.trimEnd().endsWith('|')) cells.removeAt(cells.lastIndex)
        return cells.takeIf { it.size in 1..MAX_TABLE_COLUMNS }
    }

    private fun inline(source: String, style: AssistantMarkdownStyle): AnnotatedString {
        val builder = AnnotatedString.Builder()
        builder.pushStyle(SpanStyle(color = androidx.compose.ui.graphics.Color(style.bodyText)))
        appendInline(builder, source, 0, source.length, 0, true, style, IntArray(1))
        builder.pop()
        return builder.toAnnotatedString()
    }

    private fun appendInline(
        out: AnnotatedString.Builder,
        source: String,
        start: Int,
        end: Int,
        depth: Int,
        links: Boolean,
        style: AssistantMarkdownStyle,
        tokens: IntArray,
    ) {
        if (depth >= MAX_NESTING || end - start > MAX_FORMATTED_CHARS) {
            out.append(source.substring(start, end))
            return
        }
        var index = start
        while (index < end) {
            if (tokens[0] >= MAX_INLINE_TOKENS) {
                out.append(source.substring(index, end))
                break
            }
            val char = source[index]
            if (char == '\\' && index + 1 < end && source[index + 1] in escapable) {
                out.append(source[index + 1].toString()); index += 2; continue
            }
            if (char == '[' || (char == '!' && index + 1 < end && source[index + 1] == '[')) {
                tokens[0]++
                val image = char == '!'
                val labelStart = index + if (image) 2 else 1
                val labelEnd = closing(source, "]", labelStart, end)
                if (labelEnd >= 0 && labelEnd + 1 < end && source[labelEnd + 1] == '(') {
                    val destinationEnd = destinationEnd(source, labelEnd + 2, end)
                    if (destinationEnd >= 0) {
                        val destination = source.substring(labelEnd + 2, destinationEnd).trim()
                            .removeSurrounding("<", ">")
                        if (!image && links && safeHttp(destination)) {
                            val spanStart = out.length
                            appendInline(out, source, labelStart, labelEnd, depth + 1, false, style, tokens)
                            if (out.length > spanStart) {
                                out.addStyle(
                                    SpanStyle(
                                        color = androidx.compose.ui.graphics.Color(style.link),
                                        textDecoration = TextDecoration.Underline,
                                    ),
                                    spanStart, out.length,
                                )
                                out.addStringAnnotation("URL", destination, spanStart, out.length)
                            }
                        } else out.append(source.substring(index, destinationEnd + 1))
                        index = destinationEnd + 1
                        continue
                    }
                }
            }
            if (char == 96.toChar() || char == '*' || char == '_') {
                tokens[0]++
                var length = 1
                if (char == 96.toChar()) {
                    while (index + length < end && source[index + length] == char && length < 16) length++
                } else if (index + 1 < end && source[index + 1] == char) length = 2
                val delimiter = source.substring(index, index + length)
                val close = closing(source, delimiter, index + length, end)
                val intraword = char == '_' && index > start && source[index - 1].isLetterOrDigit() &&
                    index + length < end && source[index + length].isLetterOrDigit()
                if (close > index + length && !intraword) {
                    val spanStart = out.length
                    if (char == 96.toChar()) out.append(source.substring(index + length, close))
                    else appendInline(out, source, index + length, close, depth + 1, links, style, tokens)
                    if (char == 96.toChar()) {
                        out.addStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = androidx.compose.ui.graphics.Color(style.codeSurface),
                                color = androidx.compose.ui.graphics.Color(style.bodyText),
                            ),
                            spanStart, out.length,
                        )
                    } else {
                        out.addStyle(
                            SpanStyle(
                                fontWeight = if (length == 2) FontWeight.Bold else null,
                                fontStyle = if (length == 2) null else FontStyle.Italic,
                            ),
                            spanStart, out.length,
                        )
                    }
                    index = close + length
                    continue
                }
            }
            out.append(char.toString())
            index++
        }
    }

    private fun closing(source: String, marker: String, start: Int, end: Int): Int {
        val limit = minOf(end, start + MAX_INLINE_WINDOW)
        var cursor = start
        while (cursor + marker.length <= limit) {
            if (!source.regionMatches(cursor, marker, 0, marker.length)) {
                cursor++; continue
            }
            val match = cursor
            var backslashes = 0
            var previous = match - 1
            while (previous >= start && source[previous--] == '\\') backslashes++
            if (backslashes % 2 == 0) return match
            cursor = match + marker.length
        }
        return -1
    }

    private fun destinationEnd(source: String, start: Int, end: Int): Int {
        var nesting = 0
        var cursor = start
        val limit = minOf(end, start + MAX_INLINE_WINDOW)
        while (cursor < limit) {
            when (source[cursor]) {
                '\\' -> cursor++
                '(' -> {
                    if (++nesting > MAX_NESTING) return -1
                }
                ')' -> if (nesting-- == 0) return cursor
            }
            cursor++
        }
        return -1
    }

    private class Lines(private val source: String) {
        var position = 0
            private set
        var taken = 0
            private set
        fun peek(ahead: Int = 0): String? {
            var start = position
            repeat(ahead) {
                val end = source.indexOf('\n', start)
                if (end < 0) return null
                start = end + 1
            }
            if (start >= source.length) return null
            val end = source.indexOf('\n', start).let { if (it < 0) source.length else it }
            return source.substring(start, end).removeSuffix("\r")
        }
        fun take(): String? = peek()?.also {
            val end = source.indexOf('\n', position)
            position = if (end < 0) source.length else end + 1
            taken++
        }
        fun remaining() = source.substring(position)
        fun finish() {
            position = source.length
        }
    }

    private val fenceStart = Regex("^ {0,3}(`{3,}|~{3,})(.*)$")
    private val headingStart = Regex("^ {0,3}(#{1,6})[ \t]+(.*)$")
    private val trailingHeading = Regex("[ \t]+#+[ \t]*$")
    private val listStart = Regex("^([ \t]{0,24})([-+*]|[0-9]{1,9}[.)])[ \t]+(.*)$")
    private val quoteStart = Regex("^ {0,3}> ?")
    private val tableDivider = Regex(":?-{3,}:?")
    private const val escapable = """!"#$%&'()*+,-./:;<=>?@[\]^_`{|}~"""
    fun safeHttp(value: String): Boolean {
        if (value.length > 2048 || value.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
        val uri = try {
            URI(value)
        } catch (_: Exception) {
            return false
        }
        return (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) &&
            !uri.host.isNullOrBlank() && uri.rawUserInfo == null && (uri.port == -1 || uri.port in 1..65535)
    }
}
