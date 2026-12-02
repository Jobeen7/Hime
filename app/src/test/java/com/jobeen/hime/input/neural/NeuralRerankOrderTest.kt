// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.neural

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 长句重排纯决策逻辑单测：逐条覆盖 lua 重排规则。 */
class NeuralRerankOrderTest {

    private val config = NeuralRerankOrder.Config(maxSentences = 6, minChars = 3, margin = 8)

    private fun qualities(n: Int, value: Float = 0f): List<Float> = List(n) { value }

    @Test fun hanziCount_countsOnlyHanzi() {
        assertEquals(0, NeuralRerankOrder.hanziCount(""))
        assertEquals(2, NeuralRerankOrder.hanziCount("你好a1，。"))
        assertEquals(1, NeuralRerankOrder.hanziCount("𠮷"))
        assertEquals(0, NeuralRerankOrder.hanziCount("abc123😀"))
    }

    @Test fun tailCodePoints_keepsLastCodePointsWithoutSplittingSurrogates() {
        assertEquals("", NeuralRerankOrder.tailCodePoints("你好世界", 0))
        assertEquals("世界", NeuralRerankOrder.tailCodePoints("你好世界", 2))
        assertEquals("你好世界", NeuralRerankOrder.tailCodePoints("你好世界", 99))
        assertEquals("b😀", NeuralRerankOrder.tailCodePoints("a😀b😀", 2))
    }

    @Test fun reorder_emptyPassthrough() {
        val outcome = NeuralRerankOrder.reorder(
            emptyList(), emptyList(), null, "", config,
        )
        assertTrue(outcome.order.isEmpty())
        assertNull(outcome.movedFrom)
        assertEquals("skip=empty", outcome.reason)
    }

    @Test fun reorder_shortFirstCandidatePassthrough() {
        // 首条 2 字 < K=3，有上文也不重排。
        val outcome = NeuralRerankOrder.reorder(
            listOf("今天", "明天", "后天"), qualities(3),
            listOf(1f, 9f, 5f), "上文", config,
        )
        assertEquals(listOf(0, 1, 2), outcome.order)
        assertEquals("skip=l0<need(3)", outcome.reason)
    }

    @Test fun reorder_noContextRaisesThresholdToFive() {
        // 首条 4 字：有上文时 K=3 可排，无上文时门槛提到 5，不排。
        val texts = listOf("今天天气", "明天天气", "后天天气")
        val withContext = NeuralRerankOrder.reorder(
            texts, qualities(3), listOf(1f, 9f, 5f), "上文", config,
        )
        assertEquals(1, withContext.movedFrom)
        val withoutContext = NeuralRerankOrder.reorder(
            texts, qualities(3), listOf(1f, 9f, 5f), "", config,
        )
        assertEquals(listOf(0, 1, 2), withoutContext.order)
        assertEquals("skip=l0<need(5)", withoutContext.reason)
    }

    @Test fun reorder_singleSameLengthCandidatePassthrough() {
        // 只有首条是 6 字，其余字数不同：可打分的不足 2 条。
        val outcome = NeuralRerankOrder.reorder(
            listOf("今天天气很好", "今天", "好"), qualities(3),
            listOf(9f), "上文", config,
        )
        assertEquals(listOf(0, 1, 2), outcome.order)
        assertEquals("skip=same<2", outcome.reason)
    }

    @Test fun reorder_noScoresPassthrough() {
        val outcome = NeuralRerankOrder.reorder(
            listOf("今天天气很好", "今天天气不错"), qualities(2), null, "上文", config,
        )
        assertEquals(listOf(0, 1), outcome.order)
        assertEquals("skip=no-scores", outcome.reason)
    }

    @Test fun reorder_scoreLengthMismatchPassthrough() {
        val outcome = NeuralRerankOrder.reorder(
            listOf("今天天气很好", "今天天气不错"), qualities(2),
            listOf(1f), "上文", config,
        )
        assertEquals(listOf(0, 1), outcome.order)
        assertEquals("skip=score-mismatch", outcome.reason)
    }

    @Test fun reorder_bestIsFirstDoesNotMove() {
        val outcome = NeuralRerankOrder.reorder(
            listOf("今天天气很好", "今天天气不错"), qualities(2),
            listOf(9f, 1f), "上文", config,
        )
        assertEquals(listOf(0, 1), outcome.order)
        assertEquals("skip=best-is-first", outcome.reason)
    }

    @Test fun reorder_leadBelowMarginDoesNotMove() {
        // 领先 3 < 门槛 8，不换位。
        val outcome = NeuralRerankOrder.reorder(
            listOf("今天天气很好", "今天天气不错"), qualities(2),
            listOf(1f, 4f), "上文", config,
        )
        assertEquals(listOf(0, 1), outcome.order)
        assertEquals("skip=lead<margin", outcome.reason)
    }

    @Test fun reorder_negativeGainDoesNotMove() {
        // 领先 10 ≥ 8，但 quality 低 20：gain = -20 + 1.5*10 = -5，不换位。
        val outcome = NeuralRerankOrder.reorder(
            listOf("今天天气很好", "今天天气不错"), listOf(20f, 0f),
            listOf(1f, 11f), "上文", config,
        )
        assertEquals(listOf(0, 1), outcome.order)
        assertEquals("skip=gain<=0", outcome.reason)
    }

    @Test fun reorder_bestMovesToFirstAndOthersKeepOrder() {
        // 领先恰为门槛 8：换位；其余（字数不同的第 3、4 条）保持原相对序。
        val outcome = NeuralRerankOrder.reorder(
            listOf("今天天气很好", "今天天气不错", "今天", "好"),
            qualities(4),
            listOf(1f, 9f), "上文", config,
        )
        assertEquals(listOf(1, 0, 2, 3), outcome.order)
        assertEquals(1, outcome.movedFrom)
        assertEquals("moved=1 from=1", outcome.reason)
    }

    @Test fun reorder_windowOnlyScoresFirstN() {
        // N=2：窗外的第 3 条分数再高也不参与。
        val outcome = NeuralRerankOrder.reorder(
            listOf("今天天气很好", "今天天气不错", "今天天气真好"),
            qualities(3),
            listOf(1f, 9f), "上文", config.copy(maxSentences = 2),
        )
        assertEquals(listOf(1, 0, 2), outcome.order)
        assertEquals(1, outcome.movedFrom)
    }

    @Test fun reorder_tieKeepsFirst() {
        // 分数并列时先出现的胜出（首条即最高分，不动）。
        val outcome = NeuralRerankOrder.reorder(
            listOf("今天天气很好", "今天天气不错"), qualities(2),
            listOf(9f, 9f), "上文", config,
        )
        assertEquals(listOf(0, 1), outcome.order)
        assertEquals("skip=best-is-first", outcome.reason)
    }

    @Test fun scoredIndices_returnsSkipReasonWithoutScoring() {
        val (idx, reason) = NeuralRerankOrder.scoredIndices(
            listOf("今天", "明天"), "上文", config,
        )
        assertNull(idx)
        assertEquals("skip=l0<need(3)", reason)
        val (idx2, reason2) = NeuralRerankOrder.scoredIndices(
            listOf("今天天气很好", "今天天气不错"), "上文", config,
        )
        assertEquals(listOf(0, 1), idx2)
        assertNull(reason2)
    }
}
