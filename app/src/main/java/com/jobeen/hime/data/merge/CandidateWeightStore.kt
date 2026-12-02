// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 候选降权计数持久化（纯函数编解码 + 偏好键约定）：
 * 计数以 `候选=次数` 逐项逗号连接。候选文本可含 `,`/`=`/`\`，
 * 故三者用反斜杠转义（`\,` `\=` `\\`）；非法输入只丢非法项，
 * 绝不抛异常。落盘与进程内加载由 [MergeWiring] 负责。
 *
 * 有界：最多存 [MAX_ENTRIES] 项（超了按计数降序取前 N 项），单项计数
 * 上限 [MAX_COUNT]（降权到顶不再增长，防偏好无限膨胀）。
 */
object CandidateWeightStore {

    const val MAX_ENTRIES = 512
    const val MAX_COUNT = 99

    fun encode(counts: Map<String, Int>): String {
        if (counts.isEmpty()) return ""
        return counts.entries
            .filter { (k, v) -> k.isNotEmpty() && v > 0 }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(MAX_ENTRIES)
            .joinToString(",") { (k, v) -> "${escape(k)}=${v.coerceAtMost(MAX_COUNT)}" }
    }

    fun decode(text: String?): Map<String, Int> {
        if (text.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Int>()
        for (item in splitEscaped(text)) {
            val eq = lastUnescapedEq(item) ?: continue
            val key = unescape(item.substring(0, eq))
            val count = item.substring(eq + 1).toIntOrNull() ?: continue
            if (key.isEmpty() || count <= 0) continue
            out[key] = count.coerceAtMost(MAX_COUNT)
            if (out.size >= MAX_ENTRIES) break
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
