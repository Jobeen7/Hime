// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.neural

/**
 * 长句重排的纯决策逻辑（E07，Hime 原生实现）。
 *
 * 规则逐条对齐参照实现的 lua 重排（归属见
 * THIRD_PARTY_NOTICES.md“长句重排”一节），只做一件事：在前 N
 * 条候选里按语言模型分数把最通顺的一条挪到第一位，其余保持原
 * 相对顺序；不增删候选、不改文本、不改候选自带分数。
 *
 * 规则（用户定，见参照实现）：
 * - 只算汉字，标点/字母/数字不参与；
 * - 尺子 = 第一条候选的汉字数 L0；L0 < K 直接原样放行；
 * - 无上文时短句不重排：门槛 K 不足 5 时按 5 算；
 * - 只给「汉字数 == L0」的候选打分（词条不参与，它们本来就在前面）；
 * - 最高分那条挪到第一位，其余保持原顺序；第一条本身就是最高分则不动；
 * - 两道护栏：领先幅度（margin，默认 8 nats）决定是否换位；再按
 *   候选自带 quality 加权，只有总分超过第一名才换位；
 * - 任何一步出错 → 原顺序全部放行，绝不吞候选。
 *
 * 本对象是纯函数，不读偏好、不读文件、不做打分：打分由调用方
 * 经 [Scorer] 注入（无打分器时传 null，即原样放行）。
 */
object NeuralRerankOrder {

    /** 领先幅度的 quality 加权系数（与参照实现一致）。 */
    const val QUALITY_WEIGHT: Float = 1.5f

    /** 无上文时的最低门槛字数（与参照实现一致）。 */
    const val NO_CONTEXT_MIN_CHARS: Int = 5

    /**
     * 打分器：给同一段上文下的多条候选打分，返回与 [texts] 等长的
     * 分数（越大越通顺）；不可用时返回 null，调用方原样放行。
     */
    fun interface Scorer {
        fun score(texts: List<String>, context: String, kind: String): List<Float>?
    }

    data class Config(
        /** 取样个数 N：只在前 N 个候选里挑。 */
        val maxSentences: Int = NeuralRerankModelPack.DEFAULT_MAX_SENTENCES,
        /** 门槛字数 K：首条少于 K 个汉字就不重排。 */
        val minChars: Int = NeuralRerankModelPack.DEFAULT_MIN_CHARS,
        /** 换位门槛（nats）：领先不到它就不换位。 */
        val margin: Int = NeuralRerankModelPack.DEFAULT_MARGIN,
    )

    /**
     * 决策结果：[order] 为 0..n-1 的全排列（原样放行时即恒等排列）；
     * [movedFrom] 为挪到首位的那条的原下标（未挪动时为 null）；
     * [reason] 为决策摘要（`moved` / `skip=<原因>`），供设置页
     * “上次运行结果”展示。
     */
    data class Outcome(
        val order: List<Int>,
        val movedFrom: Int?,
        val reason: String,
    )

    /** 取候选的中文字数（CJK 基本区 + 扩展 A + 兼容区 + 扩展 B 以上）。 */
    fun hanziCount(text: String): Int {
        var n = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (cp in 0x4E00..0x9FFF ||
                cp in 0x3400..0x4DBF ||
                cp in 0xF900..0xFAFF ||
                cp in 0x20000..0x3FFFF
            ) {
                n++
            }
            i += Character.charCount(cp)
        }
        return n
    }

    /** 取末尾 n 个码点（按码点切不断 UTF-8）；n <= 0 返回空串。 */
    fun tailCodePoints(text: String, n: Int): String {
        if (n <= 0 || text.isEmpty()) return ""
        val total = text.codePointCount(0, text.length)
        if (total <= n) return text
        val start = text.offsetByCodePoints(0, total - n)
        return text.substring(start)
    }

    /**
     * 应打分的下标：前 N 条里「汉字数 == 首条汉字数 L0」的候选。
     * 不满足重排条件时返回 null，并给出与 [Outcome.reason]
     * 同口径的跳过原因；调用方凭它决定要不要调打分器（避免
     * 白跑一次模型推理）。
     */
    fun scoredIndices(
        texts: List<String>,
        context: String,
        config: Config,
    ): Pair<List<Int>?, String?> {
        if (texts.isEmpty()) return null to "skip=empty"
        val l0 = hanziCount(texts[0])
        var need = config.minChars
        if (context.isEmpty() && need < NO_CONTEXT_MIN_CHARS) need = NO_CONTEXT_MIN_CHARS
        if (l0 < need) return null to "skip=l0<need($need)"
        val window = config.maxSentences.coerceIn(1, texts.size)
        val idx = (0 until window).filter { hanziCount(texts[it]) == l0 }
        if (idx.size < 2) return null to "skip=same<2"
        return idx to null
    }

    /**
     * 纯计算：返回应该按什么顺序放出去的下标排列。
     *
     * @param texts 候选文本（原始顺序）
     * @param qualities 候选自带 quality（与 [texts] 等长，缺失按 0 计）
     * @param scores 打分结果（只对应“汉字数 == L0”的候选子集，
     *   与该子集等长；null 表示打分不可用）
     * @param context 上文（调用方已按档位截尾；空串即无上文）
     */
    fun reorder(
        texts: List<String>,
        qualities: List<Float>,
        scores: List<Float>?,
        context: String,
        config: Config,
    ): Outcome {
        val identity = Outcome(texts.indices.toList(), null, "skip=empty")
        if (texts.isEmpty()) return identity
        val (idx, skipReason) = scoredIndices(texts, context, config)
        if (idx == null) return identity.copy(reason = skipReason ?: "skip=empty")
        if (scores == null) return identity.copy(reason = "skip=no-scores")
        if (scores.size != idx.size) return identity.copy(reason = "skip=score-mismatch")
        var best = 0
        for (k in 1 until scores.size) {
            if (scores[k] > scores[best]) best = k
        }
        if (best == 0) return identity.copy(reason = "skip=best-is-first")
        val lead = scores[best] - scores[0]
        if (lead < config.margin) return identity.copy(reason = "skip=lead<margin")
        val qFirst = qualities.getOrElse(idx[0]) { 0f }
        val qBest = qualities.getOrElse(idx[best]) { 0f }
        val gain = (qBest - qFirst) + QUALITY_WEIGHT * lead
        if (gain <= 0f) return identity.copy(reason = "skip=gain<=0")
        val winner = idx[best]
        val order = buildList {
            add(winner)
            for (i in texts.indices) if (i != winner) add(i)
        }
        return Outcome(order, winner, "moved=1 from=$winner")
    }
}
