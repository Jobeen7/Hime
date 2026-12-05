// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** F15 计算器候选注入：九键裸数字不出首候选，真算式仍注入。 */
class CalculatorPrefixCandidatesTest {

    @Test fun t9BareDigitsProduceNoCalculatorCandidate() {
        // 九键原始输入是按键码不是算式："4"、"4826" 都不应拼到候选首。
        assertTrue(calculatorPrefixCandidates("4", "huan").isEmpty())
        assertTrue(calculatorPrefixCandidates("4826", "huan").isEmpty())
    }

    @Test fun realExpressionStillProducesCandidate() {
        val out = calculatorPrefixCandidates("12+34", "12+34")
        assertEquals(1, out.size)
        assertEquals("46", out[0].text)
    }

    @Test fun multiSyllableExpressionWithSegmentSymbolProducesCandidate() {
        // P2-3：多音节算式在分段处可带用户分词符 '（如 "12'+34"）：
        // 须按完整算式求值出 46、comment 为去分词符后的表达式；
        // 只取首音节 "12'" 或不去分词符时静默不触发。
        val out = calculatorPrefixCandidates("12'+34", "12+34")
        assertEquals(1, out.size)
        assertEquals("46", out[0].text)
        assertEquals("12+34", out[0].comment)
    }

    @Test fun multiSyllableExpressionWithoutOperatorProducesNoCandidate() {
        // 对照：多音节纯数字（无运算符）仍不是算式，不注入。
        assertTrue(calculatorPrefixCandidates("12'34", "12'34").isEmpty())
    }
}
