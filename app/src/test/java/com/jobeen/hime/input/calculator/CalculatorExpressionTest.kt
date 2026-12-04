// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.calculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculatorExpressionTest {
    @Test fun simple() { assertEquals(80.0, CalculatorExpression.evaluate("12+34*2=")!!, 1e-9) }
    @Test fun paren() { assertEquals(92.0, CalculatorExpression.evaluate("(12+34)*2")!!, 1e-9) }
    @Test fun divide() { assertEquals(2.5, CalculatorExpression.evaluate("10/4")!!, 1e-9) }
    @Test fun negative() { assertEquals(-3.0, CalculatorExpression.evaluate("5-8")!!, 1e-9) }
    @Test fun decimal() { assertEquals(0.5, CalculatorExpression.evaluate("0.25+0.25")!!, 1e-9) }
    @Test fun divZeroNull() { assertNull(CalculatorExpression.evaluate("1/0")); assertNull(CalculatorExpression.evaluate("1/(2-2)")) }
    @Test fun invalidNull() { assertNull(CalculatorExpression.evaluate("12++")); assertNull(CalculatorExpression.evaluate("abc")); assertNull(CalculatorExpression.evaluate("(12")); assertNull(CalculatorExpression.evaluate("")) }
    @Test fun candidateFormat() { assertEquals("80", CalculatorExpression.resolveCandidate("12+34*2=")); assertEquals("2.5", CalculatorExpression.resolveCandidate("10/4")) }
    @Test fun likely() { assertTrue(CalculatorExpression.isLikelyExpression("12+34*2=")); assertTrue(!CalculatorExpression.isLikelyExpression("hello")) }
    @Test fun candidateBarAlias() { assertEquals("80", CalculatorExpression.candidateForCandidateBar("12+34*2=")); assertNull(CalculatorExpression.candidateForCandidateBar("abc")) }
    @Test fun bareNumberIsNotExpression() {
        // P0 打字卡住其二：九键原始输入恒为数字串，裸数字不是算式，
        // 不应被求值拼到候选首；真算式不受影响。
        assertTrue(!CalculatorExpression.isLikelyExpression("4"))
        assertTrue(!CalculatorExpression.isLikelyExpression("4826"))
        assertNull(CalculatorExpression.evaluate("4826"))
        assertNull(CalculatorExpression.resolveCandidate("4"))
        assertNull(CalculatorExpression.candidateForCandidateBar("4826"))
        assertEquals(46.0, CalculatorExpression.evaluate("12+34")!!, 1e-9)
    }
}
