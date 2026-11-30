// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 双拼邻近键纠错学习计数持久化（纯函数编解码 + 偏好键约定）：
 * 计数以 `wrong>intended=count` 逐项逗号连接（字母均为 a-z，永不含分隔符）。
 * 落盘与进程内加载由 [MergeWiring] 负责；本对象只做文本编解码，
 * 绝不抛异常、非法输入只丢非法项。
 *
 * 有界：最多存 [MAX_ENTRIES] 项（超了按计数降序取前 N 项），单项计数
 * 上限 [MAX_COUNT]（学习到顶不再增长，防偏好无限膨胀）。
 */
object NeighborLearnStore {

    const val MAX_ENTRIES = 512
    const val MAX_COUNT = 99

    fun encode(counts: Map<Pair<Char, Char>, Int>): String {
        if (counts.isEmpty()) return ""
        return counts.entries
            .filter { (k, v) -> k.first in 'a'..'z' && k.second in 'a'..'z' && v > 0 }
            .sortedWith(compareByDescending<Map.Entry<Pair<Char, Char>, Int>> { it.value }.thenBy { it.key.first }.thenBy { it.key.second })
            .take(MAX_ENTRIES)
            .joinToString(",") { (k, v) -> "${k.first}>${k.second}=${v.coerceAtMost(MAX_COUNT)}" }
    }

    fun decode(text: String?): Map<Pair<Char, Char>, Int> {
        if (text.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<Pair<Char, Char>, Int>()
        for (item in text.split(',')) {
            val t = item.trim()
            if (t.length < 5) continue
            val gt = t.indexOf('>')
            val eq = t.indexOf('=')
            if (gt != 1 || eq != 3) continue
            val wrong = t[0]
            val intended = t[2]
            if (wrong !in 'a'..'z' || intended !in 'a'..'z') continue
            val count = t.substring(4).toIntOrNull() ?: continue
            if (count <= 0) continue
            out[wrong to intended] = count.coerceAtMost(MAX_COUNT)
            if (out.size >= MAX_ENTRIES) break
        }
        return out
    }
}
