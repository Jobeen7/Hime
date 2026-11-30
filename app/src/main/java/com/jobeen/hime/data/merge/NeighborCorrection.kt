// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.util.concurrent.ConcurrentHashMap

/**
 * 双拼邻近键纠错（纯函数）：统计“按错邻键又纠回目标键”的次数，
 * 达到阈值后把邻键映射到目标键。不入热路径，学习只在设置里触发。
 *
 * A3 收尾说明（纠错范围）：仅单键纠错，不做多键/整串推断。
 * - [correct] 只纠单个已学键；未达阈值或未学过原样返回。
 * - [distance] 距离门限：0 同键、1 直接邻居、2 非邻居（无纠错）。
 * - 多键连错（相邻两键都错）无法仅靠单键表确定目标，须由上层
 *   [alternativesFor] 给备选并由用户手选，不得强行整串改写。
 */
object NeighborCorrection {

    private const val THRESHOLD = 3
    private val counts = ConcurrentHashMap<Pair<Char, Char>, Int>()

    fun recordMistake(wrongKey: Char, intendedKey: Char) {
        val k = Character.toLowerCase(wrongKey) to Character.toLowerCase(intendedKey)
        counts.compute(k) { _, v -> (v ?: 0) + 1 }
    }

    /**
     * 单键纠错：仅当该错键已学达阈值时返回目标键，否则原样返回。
     * 不处理多键连错；多键场景见 [alternativesFor] 手选。
     */
    fun correct(wrongKey: Char): Char {
        val w = Character.toLowerCase(wrongKey)
        for ((pair, c) in counts) {
            if (pair.first == w && c >= THRESHOLD) return pair.second
        }
        return w
    }

    fun learnedMappings(): Map<Char, Char> = counts
        .entries
        .filter { it.value >= THRESHOLD }
        .associate { it.key.first to it.key.second }

    fun clearAll() = counts.clear()

    /**
     * F02 持久化：进程内计数的快照／恢复（重启后仍在）。
     * 快照只含正计数；恢复时整表替换（调用方须先加载再记录，
     * 否则后加载会盖掉已记的计数，见 MergeWiring 的顺序）。
     */
    fun snapshot(): Map<Pair<Char, Char>, Int> = counts.toMap()

    fun restore(snapshot: Map<Pair<Char, Char>, Int>) {
        counts.clear()
        for ((k, v) in snapshot) {
            if (k.first in 'a'..'z' && k.second in 'a'..'z' && v > 0) {
                counts[k] = v.coerceAtMost(NeighborLearnStore.MAX_COUNT)
            }
        }
    }

    // ---- F02 新增：邻近距离、按方案学习、音节条与韵母提示（纯函数） ----
    private val NEIGHBORS: Map<Char, String> = mapOf(
        'q' to "wa", 'w' to "qea", 'e' to "wrs", 'r' to "etd", 't' to "ryf",
        'y' to "tug", 'u' to "yih", 'i' to "uok", 'o' to "ipj", 'p' to "ol",
        'a' to "qwsz", 's' to "awedxz", 'd' to "serfcx", 'f' to "drtgcv",
        'g' to "ftyhvb", 'h' to "gyujnb", 'j' to "huiknm", 'k' to "jiolm",
        'l' to "kop", 'z' to "asx", 'x' to "zsdc", 'c' to "xdfv",
        'v' to "cfgb", 'b' to "vghn", 'n' to "bhjm", 'm' to "njk"
    )
    private val schemeCounts = ConcurrentHashMap<Triple<String, Char, Char>, Int>()

    fun recordMistake(schemeId: String, wrongKey: Char, intendedKey: Char) {
        val k = Triple(schemeId, Character.toLowerCase(wrongKey), Character.toLowerCase(intendedKey))
        schemeCounts.compute(k) { _, v -> (v ?: 0) + 1 }
    }

    /**
     * 邻近距离：0 同键、1 直接邻居、2 步长非邻居。
     * 仅距离 1 的邻键才进入单键纠错候选；距离 2 不纠。
     */
    fun distance(a: Char, b: Char): Int {
        val x = Character.toLowerCase(a); val y = Character.toLowerCase(b)
        if (x == y) return 0
        val n = NEIGHBORS[x] ?: ""
        if (n.indexOf(y) >= 0) return 1
        return 2
    }

    /**
     * librime 候选为空/未命中时的备选（按距离升序，同距离学习次数降序）。占第二槽位。
     * 多键连错时逐键各取备选，由用户手选；本函数不做整串推断。
     */
    fun alternativesFor(wrongKey: Char, schemeId: String): List<Char> {
        val w = Character.toLowerCase(wrongKey)
        val cand = (NEIGHBORS[w] ?: "").toList()
        val boosted = cand.sortedWith(compareBy(
            { c: Char -> distance(w, c) },
            { c: Char -> -(schemeCounts[Triple(schemeId, w, c)] ?: 0) }
        ))
        return boosted
    }

    fun learnedForScheme(schemeId: String): Map<Char, Char> {
        val out = mutableMapOf<Char, Char>()
        for ((key, c) in schemeCounts) {
            if (key.first == schemeId && c >= THRESHOLD) out[key.second] = key.third
        }
        return out
    }

    fun clearScheme(schemeId: String) {
        // 并发安全快照删除：避免遍历中修改（热路径 alternativesFor 可能并发读）
        val stale = schemeCounts.keys.filter { it.first == schemeId }
        for (k in stale) schemeCounts.remove(k)
    }

    /**
     * 将编码切为音节：F02 起走真实音节切分（标准音节表最长匹配，
     * 见 [SyllableSegmenter]）；旧 5 字符截断已废弃（切出的段不是
     * 音节，音节条不能用它）。
     */
    fun splitSyllables(code: String): List<String> =
        SyllableSegmenter.segment(
            code.lowercase().filter { it in 'a'..'z' || it == 'ü' }
                .map { if (it == 'ü') 'v' else it }.joinToString("")
        )

    /** 音节条是否需要展开（>2）。 */
    fun needsExpand(syllables: List<String>): Boolean = syllables.size > 2

    /** 长编码横向滚动的可见窗口。 */
    fun syllableWindow(syllables: List<String>, start: Int, size: Int = 3): List<String> {
        if (start < 0 || start >= syllables.size || size <= 0) return emptyList()
        val end = if (start + size < syllables.size) start + size else syllables.size
        return syllables.subList(start, end)
    }

    /** 韵母提示：自定义优先，否则系统默认映射。 */
    fun rhymeTip(key: Char, custom: Map<Char, String>): String? {
        val k = Character.toLowerCase(key)
        return custom[k] ?: when (k) {
            'a' -> "ɑ"
            'o' -> "ɔ"
            'e' -> "ɤ"
            'i' -> "i"
            'u' -> "u"
            'v' -> "ü"
            'n' -> "n"
            'g' -> "ng"
            'r' -> "r"
            else -> null
        }
    }
}
