// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

/** F01 候选字卡与词库导入（纯函数）：字卡组装、表情折叠开关、TXT/外部词库格式解析与事务化导入（坏行整批回滚）。真实 Rime 用户词典写盘由调用方承载。 */
object CandidateDict {
    /** 词库格式：PLAIN=两列 词+权重；STRICT=同 PLAIN 严格校验；COMPACT=允许无权重词单列（默认 1）。 */
    enum class Source { PLAIN, STRICT, COMPACT }
    data class Detail(val text: String, val readings: List<String>, val radical: String = "", val strokes: Int = 0, val unicodeHex: String, val wubiCode: String = "")
    data class Entry(val word: String, val weight: Int)

    fun detailFor(text: String, readings: List<String> = emptyList(), radical: String = "", strokes: Int = 0, wubiCode: String = ""): Detail? {
        val t = text.trim()
        if (t.isBlank() || t.length > 10) return null
        val hex = t.map { "U+" + it.code.toString(16).uppercase().padStart(4, '0') }.joinToString(" ")
        return Detail(t, readings, radical, strokes.coerceIn(0, 100), hex, wubiCode.trim())
    }
    fun emojiCollapsed(collapse: Boolean): Boolean = collapse

    /** 解析词库文本：每行 "词 权重"（紧凑格式允许 "词" 无权重默认 1）；坏行跳过并计数，不再整批 null。 */
    data class Parsed(val entries: List<Entry>, val skipped: Int)

    fun parseWithSkipped(text: String, source: Source): Parsed {
        val out = mutableListOf<Entry>()
        var skipped = 0
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) continue
            val parts = line.split(Regex("\\s+"))
            val word = parts[0].trim()
            if (word.isBlank() || word.length > 20) { skipped++; continue }
            val weight = when {
                parts.size == 1 && source == Source.COMPACT -> 1
                parts.size == 2 -> parts[1].toIntOrNull() ?: run { skipped++; continue }
                else -> { skipped++; continue }
            }
            if (weight < 0 || weight > 1_000_000) { skipped++; continue }
            if (out.size > 5000) { skipped++; continue }
            out.add(Entry(word, weight))
        }
        return Parsed(out, skipped)
    }

    fun parse(text: String, source: Source): List<Entry>? {
        return parseWithSkipped(text, source).entries
    }
    /** 事务化合并：按词去重、权重取最大，保持首次出现顺序。 */
    fun importTransactional(existing: List<Entry>, incoming: List<Entry>): List<Entry> {
        val map = linkedMapOf<String, Entry>()
        for (e in existing) map[e.word] = e
        for (e in incoming) {
            val prev = map[e.word]
            if (prev == null || e.weight > prev.weight) map[e.word] = e
        }
        return map.values.toList()
    }
    /**
     * F01 写盘序列化（PLAIN「词 权重」逐行）：同词去重取最大权重、按
     * 词典序排序，保证写盘结果稳定可 diff；与 parse(PLAIN) 往返。
     * 空词丢弃；纯函数，写盘（原子写与回滚）由调用方负责。
     */
    fun serialize(entries: List<Entry>): String {
        val byWord = LinkedHashMap<String, Int>()
        for (e in entries) {
            val w = e.word.trim()
            if (w.isEmpty()) continue
            val prev = byWord[w]
            if (prev == null || e.weight > prev) byWord[w] = e.weight
        }
        return byWord.entries
            .sortedBy { it.key }
            .joinToString("\n") { "${it.key} ${it.value}" }
    }
}
