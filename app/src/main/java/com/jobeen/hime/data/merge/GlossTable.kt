// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * F04 释义查表（纯函数，不依赖 Android）：`词\t释义` TSV 排序表 + 二分查找。
 *
 * 机制取自候选注释释义的通用做法（只学机制，不复制数据）：查表只做在
 * 候选/查询显示层，每查一次二分查找，不进逐键解码；词典未加载时查不到
 * 不退回拼音、不虚构释义。值前缀 `~` 表示不可靠的单字释义（显示时去掉）、
 * `+` 表示预先翻好的常见短语（只显示，不拿来上屏）；两个前缀只作标记，
 * 解析后分别进 [Gloss.approximate] / [Gloss.phrase]。
 */
data class Gloss(
    val text: String,
    val approximate: Boolean = false,
    val phrase: Boolean = false,
)

class GlossTable private constructor(
    private val entries: List<Pair<String, String>>,
) {
    val size: Int get() = entries.size

    /** 精确查词：trim 后空串/查无一律 null，不做模糊、不做前缀匹配。 */
    fun lookup(term: String): Gloss? {
        val key = term.trim()
        if (key.isEmpty()) return null
        var lo = 0
        var hi = entries.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = entries[mid].first.compareTo(key)
            when {
                cmp < 0 -> lo = mid + 1
                cmp > 0 -> hi = mid - 1
                else -> return parseGloss(entries[mid].second)
            }
        }
        return null
    }

    companion object {
        /**
         * 解析 TSV 文本：每行 `词\t释义`；空行与 `#` 注释行跳过；缺 tab、
         * 词或释义为空的行跳过（不抛）；同词重复取首条；按词排序后建表，
         * 与 [lookup] 的二分比较口径一致。
         */
        fun fromTsv(text: String): GlossTable {
            val seen = LinkedHashMap<String, String>()
            for (rawLine in text.split('\n')) {
                val line = rawLine.trimEnd('\r')
                if (line.isBlank() || line.trimStart().startsWith("#")) continue
                val tab = line.indexOf('\t')
                if (tab < 0) continue
                val term = line.substring(0, tab).trim()
                val gloss = line.substring(tab + 1).trim()
                if (term.isEmpty() || gloss.isEmpty()) continue
                seen.putIfAbsent(term, gloss)
            }
            val sorted = seen.entries.sortedBy { it.key }.map { it.key to it.value }
            return GlossTable(sorted)
        }

        internal fun parseGloss(raw: String): Gloss {
            var text = raw
            var approximate = false
            var phrase = false
            if (text.startsWith("~")) {
                approximate = true
                text = text.removePrefix("~")
            }
            if (text.startsWith("+")) {
                phrase = true
                text = text.removePrefix("+")
            }
            return Gloss(text.trim(), approximate, phrase)
        }
    }
}
