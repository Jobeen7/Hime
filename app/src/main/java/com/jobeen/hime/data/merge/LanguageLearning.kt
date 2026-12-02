// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 外语学习条目模型（E04，纯函数，不依赖 Android）：给定当前一屏候选，
 * 算出学习条该显示的条目。机制取自源实现（只学机制，不复制数据）。
 *
 * 一行一个候选，中文在前、英文释义在后。词库里查不到的词在“全部显示”
 * 模式下仍然占一行（只显示中文），这样“第几行 = 高亮往后第几个候选”，
 * 点哪行心里有数；开了“只显示命中项”（缺省）才整条跳过。
 *
 * 查词先精确匹配，再试全小写（候选首字母大写时仍能命中，如 `Hello`→`hello`）；
 * 两种都查不到才算未命中，不做模糊、不做前缀匹配、不虚构释义。
 */
object LanguageLearning {

    /** 往后看几个候选位置（含高亮那个）。 */
    const val SCAN_WINDOW = 6

    /** 一条都别太长，超过这个长度的候选根本不去查（诗词整句之类）。 */
    const val MAX_CANDIDATE_LEN = 8

    /** 学习条最多显示几行（超出部分不显示，不滚动）。 */
    const val MAX_ROWS = 4

    /** 每个义项最多显示几条（其余由行内 maxLines 裁）。 */
    const val SENSE_COUNT = 2

    /** 数据层不截断，交给渲染层按行数裁；这里只给个足够大的上限。 */
    const val FULL_CHARS = 9999

    /** 一条学习行：词 + 释义 + 它在候选表里的下标（点行上屏用）。 */
    data class Entry(
        val word: String,
        /** 格式化后的释义；未命中时为 null（行只显示中文）。 */
        val definition: String?,
        val candidateIndex: Int,
        val highlighted: Boolean,
        val unmatched: Boolean,
    )

    /**
     * 这一屏该显示的条目。
     *
     * 窗口从高亮那个候选开始往后数 [SCAN_WINDOW] 个位置（走到末尾截断、
     * 不绕回）；[hitsOnly] 为真时没命中的整条不出现。
     *
     * @param candidates 当前一屏候选文本（按显示顺序）。
     * @param highlighted 高亮候选下标；越界时从 0 开始。
     * @param lookup 词 → 义项表；查不到返回空表。
     */
    fun entries(
        candidates: List<String>,
        highlighted: Int,
        hitsOnly: Boolean,
        lookup: (String) -> List<GlossaryPack.Sense>,
    ): List<Entry> = entries(candidates, highlighted, hitsOnly, SENSE_COUNT, lookup)

    fun entries(
        candidates: List<String>,
        highlighted: Int,
        hitsOnly: Boolean,
        senseCount: Int,
        lookup: (String) -> List<GlossaryPack.Sense>,
    ): List<Entry> {
        if (candidates.isEmpty()) return emptyList()
        val start = if (highlighted in candidates.indices) highlighted else 0
        val end = (start + SCAN_WINDOW).coerceAtMost(candidates.size)
        val out = ArrayList<Entry>(end - start)
        for (i in start until end) {
            if (out.size >= MAX_ROWS) break
            val text = candidates[i]
            if (text.isEmpty() || text.length > MAX_CANDIDATE_LEN) continue
            val senses = lookupExactOrLower(text, lookup)
            val definition = GlossaryFormatter.format(senses, senseCount, FULL_CHARS)
                ?.takeIf { it.isNotEmpty() }
            // 「只显示命中项」：没命中的整条不出现
            if (hitsOnly && definition == null) continue
            out.add(
                Entry(
                    word = text,
                    definition = definition,
                    candidateIndex = i,
                    highlighted = i == highlighted,
                    unmatched = definition == null,
                ),
            )
        }
        return out
    }

    /** 先精确查，再试全小写；两次都空才算未命中。 */
    fun lookupExactOrLower(
        word: String,
        lookup: (String) -> List<GlossaryPack.Sense>,
    ): List<GlossaryPack.Sense> {
        val exact = lookup(word)
        if (exact.isNotEmpty()) return exact
        val lower = word.lowercase()
        if (lower != word) {
            val folded = lookup(lower)
            if (folded.isNotEmpty()) return folded
        }
        return emptyList()
    }
}
