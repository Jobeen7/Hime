// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine.manager

import android.content.ContextWrapper
import com.jobeen.hime.engine.data.EngineMessage.Candidate
import com.jobeen.hime.input.neural.NeuralRerankContext
import com.jobeen.hime.input.neural.NeuralRerankModelPack
import com.jobeen.hime.input.neural.NeuralRerankOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 神经长句重排接线单测：门控短路、假打分器换位、失败原样放行。
 *
 * 与 [CandidateRerankWindowTest] 同口径：CandidateRerankManager
 * 的构造 Context 在重排路径上不被调用，用 ContextWrapper(null)
 * 占位。
 */
class NeuralRerankManagerTest {

    private fun manager() = CandidateRerankManager(ContextWrapper(null))

    private fun candidates(vararg texts: String): List<Candidate> =
        texts.mapIndexed { i, t -> Candidate(index = i, text = t) }

    private val enabledSettings = NeuralRerankModelPack.Settings(
        enabled = true,
        maxSentences = 6,
        minChars = 3,
        margin = 8,
        contextChars = 24,
        modelKind = "auto",
    )

    @Before fun resetContext() {
        NeuralRerankContext.resetForTest()
    }

    @Test fun noScorerPassthroughAndRecordsStatus() {
        val input = candidates("今天天气很好", "今天天气不错")
        val result = manager().rerankNeural(
            input, "上文", enabledSettings, modelInstalled = true, scorer = null,
        )
        assertEquals(listOf("今天天气很好", "今天天气不错"), result.candidates.map { it.text })
        assertFalse(result.moved)
        assertEquals("skip=no-scorer", NeuralRerankContext.recentStatus())
    }

    @Test fun disabledSwitchPassthrough() {
        val input = candidates("今天天气很好", "今天天气不错")
        val scorer = NeuralRerankOrder.Scorer { _, _, _ -> listOf(1f, 9f) }
        val result = manager().rerankNeural(
            input, "上文", enabledSettings.copy(enabled = false),
            modelInstalled = true, scorer = scorer,
        )
        assertEquals(listOf("今天天气很好", "今天天气不错"), result.candidates.map { it.text })
        assertFalse(result.moved)
    }

    @Test fun modelNotInstalledPassthrough() {
        val input = candidates("今天天气很好", "今天天气不错")
        val scorer = NeuralRerankOrder.Scorer { _, _, _ -> listOf(1f, 9f) }
        val result = manager().rerankNeural(
            input, "上文", enabledSettings, modelInstalled = false, scorer = scorer,
        )
        assertEquals(listOf("今天天气很好", "今天天气不错"), result.candidates.map { it.text })
        assertFalse(result.moved)
    }

    @Test fun fakeScorerMovesBestToFirstPreservingCandidates() {
        val input = candidates("今天天气很好", "今天天气不错", "今天天气真好")
        val scorer = NeuralRerankOrder.Scorer { texts, context, kind ->
            assertEquals(listOf("今天天气很好", "今天天气不错", "今天天气真好"), texts)
            assertEquals("上文", context)
            assertEquals("auto", kind)
            listOf(1f, 20f, 5f)
        }
        val result = manager().rerankNeural(
            input, "上文", enabledSettings, modelInstalled = true, scorer = scorer,
            input = "tianqi",
        )
        assertTrue(result.moved)
        assertEquals(listOf("今天天气不错", "今天天气很好", "今天天气真好"), result.candidates.map { it.text })
        // 原候选对象原样保留（index 不变，选词/删词仍按它定位）。
        assertEquals(listOf(1, 0, 2), result.candidates.map { it.index })
        assertEquals("moved=1 from=1", NeuralRerankContext.recentStatus())
        assertEquals("tianqi", NeuralRerankContext.lastInput())
        assertEquals("上文", NeuralRerankContext.lastContext())
    }

    @Test fun scorerThrowingPassthrough() {
        val input = candidates("今天天气很好", "今天天气不错")
        val scorer = NeuralRerankOrder.Scorer { _, _, _ -> throw IllegalStateException("boom") }
        val result = manager().rerankNeural(
            input, "上文", enabledSettings, modelInstalled = true, scorer = scorer,
        )
        assertEquals(listOf("今天天气很好", "今天天气不错"), result.candidates.map { it.text })
        assertFalse(result.moved)
    }

    @Test fun noContextRaisesThreshold() {
        // contextChars=0 → 不读上文；首条 4 字 < 无上文门槛 5，不重排。
        val input = candidates("今天天气", "明天天气")
        val scorer = NeuralRerankOrder.Scorer { _, _, _ -> listOf(1f, 9f) }
        val result = manager().rerankNeural(
            input, "", enabledSettings.copy(contextChars = 0),
            modelInstalled = true, scorer = scorer,
        )
        assertEquals(listOf("今天天气", "明天天气"), result.candidates.map { it.text })
        assertFalse(result.moved)
        assertEquals("skip=l0<need(5)", NeuralRerankContext.recentStatus())
    }
}
