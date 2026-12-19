// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 常用句学习存储编码（纯函数编解码）：整句以 `句子=时间戳.时间戳,…`
 * 逐项逗号连接。句子可含 `,`/`=`/`\`，故三者用反斜杠转义；
 * 时间戳为上屏时刻（epoch ms）。非法输入只丢非法项，绝不抛异常。
 * 落盘与进程内加载由 [MergeWiring] 负责；学习判定见 [SentenceLearner]。
 *
 * 有界：最多存 [MAX_SENTENCES] 句，每句最多 [MAX_TIMESTAMPS_PER_SENTENCE]
 * 个时间戳（只须数到门槛 3 次，多余的旧戳在记录时剪掉）。
 */
object SentenceLearnStore {

    const val MAX_SENTENCES = 512
    const val MAX_TIMESTAMPS_PER_SENTENCE = 10
    /** 单句长度上限：整句上屏的合理量级，超长不学、不存。 */
    const val MAX_SENTENCE_CHARS = 512
    /** 编码文本总长上限（512 句 × 单句上限 + 时间戳余量）。 */
    const val MAX_ENCODED_CHARS = 512 * 1024

    fun encode(entries: Map<String, List<Long>>): String {
        if (entries.isEmpty()) return ""
        return entries.entries
            .filter { (k, v) -> k.isNotEmpty() && k.length <= MAX_SENTENCE_CHARS && v.isNotEmpty() }
            .sortedWith(compareByDescending<Map.Entry<String, List<Long>>> { it.value.size }.thenBy { it.key })
            .take(MAX_SENTENCES)
            .joinToString(",") { (k, v) ->
                "${escape(k)}=${v.take(MAX_TIMESTAMPS_PER_SENTENCE).joinToString(".")}"
            }
    }

    fun decode(text: String?): Map<String, List<Long>> {
        if (text.isNullOrBlank() || text.length > MAX_ENCODED_CHARS) return emptyMap()
        val out = LinkedHashMap<String, List<Long>>()
        for (item in splitEscaped(text)) {
            val eq = lastUnescapedEq(item) ?: continue
            val key = unescape(item.substring(0, eq))
            val stamps = item.substring(eq + 1).split('.')
                .mapNotNull { it.toLongOrNull() }
                .filter { it > 0 }
                .take(MAX_TIMESTAMPS_PER_SENTENCE)
            if (key.isEmpty() || key.length > MAX_SENTENCE_CHARS || stamps.isEmpty()) continue
            out[key] = stamps
            if (out.size >= MAX_SENTENCES) break
        }
        return out
    }

    private fun escape(s: String): String {
        val out = StringBuilder(s.length)
        for (c in s) {
            when (c) {
                '\\', ',', '=' -> out.append('\\').append(c)
                else -> out.append(c)
            }
        }
        return out.toString()
    }

    private fun unescape(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                out.append(s[i + 1])
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    /** 按未转义逗号切分（`\,` 不切）。 */
    private fun splitEscaped(text: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                cur.append(c).append(text[i + 1])
                i += 2
            } else if (c == ',') {
                out.add(cur.toString())
                cur.clear()
                i++
            } else {
                cur.append(c)
                i++
            }
        }
        out.add(cur.toString())
        return out
    }

    /** 最后一个未转义 `=` 的下标；无则 null。 */
    private fun lastUnescapedEq(item: String): Int? {
        var i = item.length - 1
        while (i >= 0) {
            if (item[i] == '=') {
                var slashes = 0
                var j = i - 1
                while (j >= 0 && item[j] == '\\') {
                    slashes++
                    j--
                }
                if (slashes % 2 == 0) return i
            }
            i--
        }
        return null
    }
}
