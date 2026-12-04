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
}
