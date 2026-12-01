// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import java.text.BreakIterator
import java.util.Locale

/**
 * F13 剪贴板按块分词（纯函数）：
 *
 * 参照来源的分词口径——粗切分（汉字串／字母数字串／符号）后再把汉字串
 * 按词切开；搜索用 [matchesAll]：查询按同样口径分词后逐词匹配，
 * 全部词命中才算命中（多词按与算，不按整串包含算）。
 *
 * 用 [java.text.BreakIterator] 而不用 Android ICU：JVM 单测与真机同一口径。
 */
data class ClipToken(
    val text: String,
    val start: Int,
    val end: Int,
)

object ClipTokenizer {

    private val coarseTokenPattern = Regex(
        """\p{IsHan}+|[A-Za-z0-9]+(?:[._-][A-Za-z0-9]+)*|[~\\/]+|[^\s]""",
    )
    private val hanPattern = Regex("""^\p{IsHan}+$""")

    fun tokenize(text: String): List<ClipToken> {
        if (text.isBlank()) return emptyList()
        val normalized = text.replace("\r\n", "\n")
        val tokens = mutableListOf<ClipToken>()
        coarseTokenPattern.findAll(normalized).forEach { match ->
            val chunk = match.value
            val start = match.range.first
            if (hanPattern.matches(chunk)) {
                appendHanTokens(tokens, chunk, start)
            } else {
                tokens += ClipToken(chunk, start, start + chunk.length)
            }
        }
        return tokens
    }

    private fun appendHanTokens(out: MutableList<ClipToken>, chunk: String, base: Int) {
        val breaker = BreakIterator.getWordInstance(Locale.CHINESE)
        breaker.setText(chunk)
        var start = breaker.first()
        var end = breaker.next()
        while (end != BreakIterator.DONE) {
            val piece = chunk.substring(start, end)
            if (piece.isNotBlank()) out += ClipToken(piece, base + start, base + end)
            start = end
            end = breaker.next()
        }
        // 分词器无产出时（如单字）整串作一词，不丢内容。
        if (out.none { it.start >= base && it.end <= base + chunk.length }) {
            out += ClipToken(chunk, base, base + chunk.length)
        }
    }

    /** 查询分词后逐词匹配：全部词都在正文里（忽略大小写）才命中；空查询恒命中。 */
    fun matchesAll(text: String, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val terms = tokenize(q).map { it.text }.filter { it.isNotBlank() }
        if (terms.isEmpty()) return text.contains(q, ignoreCase = true)
        return terms.all { text.contains(it, ignoreCase = true) }
    }
}
