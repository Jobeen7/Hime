// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine

import com.jobeen.hime.base.util.TextUtil
import kotlin.math.ln

/**
 * §3.2-16 整句重排：Kotlin 层落点（原生重排栈未移植时的最窄可行层）。
 *
 * 为什么是这一层：Hime 的句子候选在未改动的 librime 1.17.0 翻译器
 * 内形成（本树无 deps/librime 源码、无翻译器调用点可贴）；原生
 * 的 ParseLeftContext／BlendSentenceScore 至今无消费方
 * （GetLeftContext 全树零调用，T9RescoreNgram 无真实模型适配）。
 * 在原生栈落地前，上文重排先在 Kotlin 层做——候选还原漏斗
 * （RimeEngine.restoreCandidates）是每批候选必经的唯一汇合点，
 * 上文（peekTextBeforeCursor 读到的光标前文）与打分源在该处都
 * 已有，无需新模型文件、新 JNI、新配置。
 *
 * 打分源（真实可用模型）：已学搭配（UserCollocationStore，前一
 * 词段 → 后一词段的计数），全键盘布局的上屏都会学，不只九键。
 * 不用 gram 词组模型：它在 PredictionManager 内私有、且生产
 * 有意不进重排（2026-11-17 性能决定，每批省掉 gram 查询），
 * 本项不推翻该决定。
 *
 * 融合公式（与原生 BlendSentenceScore 同形，w = 0.5）：
 *   plain(i) = -ln(1+i)         // 名次先验：Rime 逐句 log 分在
 *                                // Kotlin 层不可见，以名次代之
 *   with(i)  = plain(i) + ln(1+c) // c = 该候选接上文的搭配计数
 *   blended  = plain + w * (with - plain)
 * 即有证据的候选向“接得上上文”的方向挪一半。弱证据（计数 1）
 * 推不动首位，强证据才能换首位——与来源“上文只在两句本来就
 * 差不多时才起决定作用”同向。
 *
 * 行为边界（与原生不同，如实记）：
 * - 只升不降：无搭配证据的候选 with := plain，不降分——没学过
 *   不等于不通顺；原生有上文分数时会双向移动。
 * - 前文取法：上文末尾至多 8 字内最长命中已学前文者胜出（搭配
 *   词段最长 8 字）；标点后的词段仍可作前文（双词模型无句首
 *   Bos 概念），原生层落地后按 Bos 口径。
 * - 整句的首词跟在前文后即算接得上（前缀匹配）；单字候选与
 *   整句同等对待。
 * - 声母输入、九键数字串、无上文、权重为 0、模型缺失时原样
 *   返回（恒等排列）；用户拖过的顺序（savedOrder）优先于本
 *   重排，由调用方把关。
 * - shortcut：Kotlin 层无 Rime 逐句分时以名次先验代 plain；
 *   原生重排栈落地后此处应退役，改由翻译器调用点消费
 *   ParseLeftContext／BlendSentenceScore。
 */
const val SENTENCE_CONTEXT_WEIGHT = 0.5

/**
 * 声母输入判定：组字串非空、全是字母、且不含任何韵母字母
 * （a/e/i/o/u/v）。数字串（九键）与空串返回 false——前者由
 * 调用方另行分流（自训提升），后者无组字、无重排可言。
 */
fun isInitialsOnlyInput(preedit: String): Boolean {
    var hasLetter = false
    for (raw in preedit) {
        val c = raw.lowercaseChar()
        if (c !in 'a'..'z') continue
        hasLetter = true
        if (c in "aeiouv") return false
    }
    return hasLetter
}

/**
 * 纯决策：返回候选应按什么顺序放出去的下标排列；不满足重排条件
 * 时返回恒等排列（调用方凭恒等判断本次是否动过顺序）。
 *
 * @param texts 候选文本（原始顺序）
 * @param preedit 本轮组字串（字母键的拼音码；九键数字串直接放行）
 * @param leftContext 光标前已上屏的文字（空串 = 未知／不读上文）
 * @param contextWeight 上文融合权重，0 = 不用
 * @param continuations 已学搭配查询：前一词段 →（后一词段 → 计数）
 */
fun rescoreSentenceOrder(
    texts: List<String>,
    preedit: String,
    leftContext: String,
    contextWeight: Double = SENTENCE_CONTEXT_WEIGHT,
    continuations: (String) -> List<Pair<String, Int>>,
): List<Int> {
    val identity = texts.indices.toList()
    if (texts.size < 2) return identity
    if (contextWeight <= 0.0) return identity
    if (leftContext.isEmpty()) return identity
    if (preedit.none { it in 'a'..'z' || it in 'A'..'Z' }) return identity
    if (isInitialsOnlyInput(preedit)) return identity
    // 最长命中者胜：上文末尾至多 8 字内逐个后缀查搭配表（与预测
    // 取 TextUtil.contextSubstrings 的口径一致），先命中先用。
    val table = runCatching {
        TextUtil.contextSubstrings(leftContext, last = 8)
            .firstNotNullOfOrNull { prev -> continuations(prev).takeIf { it.isNotEmpty() } }
    }.getOrNull() ?: return identity
    // 每条候选的上文证据：接得上的搭配里最大的计数。
    val counts = IntArray(texts.size)
    var anyEvidence = false
    for (i in texts.indices) {
        val text = texts[i]
        var best = 0
        for ((next, count) in table) {
            if (count > best && (text == next || text.startsWith(next))) best = count
        }
        counts[i] = best
        if (best > 0) anyEvidence = true
    }
    if (!anyEvidence) return identity
    // 融合：plain + w*(with - plain)，with - plain 即 ln(1+c)。
    val blended = DoubleArray(texts.size) { i ->
        -ln(1.0 + i) + contextWeight * ln(1.0 + counts[i])
    }
    val order = texts.indices.sortedByDescending { blended[it] }
    if (order == identity) return identity
    return order
}
