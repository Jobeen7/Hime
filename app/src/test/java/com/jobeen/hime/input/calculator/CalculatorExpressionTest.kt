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

    // F15 数字键盘直送提交：落屏后前文尾部是算式时给结果 + 算式；
    // 否则 null。复现 Lee 2026-12-08 截图：数字键盘打 3+5 不出 8。
    @Test fun committedCandidate_numberKeyboard() {
        assertEquals(
            CalculatorExpression.CommittedCalculator("8", "3+5"),
            CalculatorExpression.resolveCommittedCandidate("3+5"),
        )
        assertEquals(
            CalculatorExpression.CommittedCalculator("46", "12+34"),
            CalculatorExpression.resolveCommittedCandidate("12+34"),
        )
        assertEquals(
            CalculatorExpression.CommittedCalculator("12", "3*4"),
            CalculatorExpression.resolveCommittedCandidate("3*4"),
        )
        assertEquals(
            CalculatorExpression.CommittedCalculator("20", "(2+3)*4"),
            CalculatorExpression.resolveCommittedCandidate("(2+3)*4"),
        )
        assertEquals(
            CalculatorExpression.CommittedCalculator("8", "3+5="),
            CalculatorExpression.resolveCommittedCandidate("3+5="),
        )
    }

    @Test fun committedCandidate_rejects() {
        assertNull(CalculatorExpression.resolveCommittedCandidate(""))
        assertNull(CalculatorExpression.resolveCommittedCandidate("4826")) // 纯数字不是算式
        assertNull(CalculatorExpression.resolveCommittedCandidate("abc"))
        assertNull(CalculatorExpression.resolveCommittedCandidate("1/0")) // 除零
        assertNull(CalculatorExpression.resolveCommittedCandidate("3+5 ")) // 末尾空白 = 已离开算式
        assertNull(CalculatorExpression.resolveCommittedCandidate("(2+3")) // 括号未闭合
        assertNull(CalculatorExpression.resolveCommittedCandidate("3+")) // 尾运算符
        // §3.1-4：中部 '=' 现为比较运算符，3=5 为合法比较（假值 0），不再拒。
        assertEquals(
            CalculatorExpression.CommittedCalculator("0", "3=5"),
            CalculatorExpression.resolveCommittedCandidate("3=5"),
        )
    }

    @Test fun committedCandidate_tailOnly() {
        // 前文有其他文字时只取尾部算式；分隔空格不计入算式。
        assertEquals(
            CalculatorExpression.CommittedCalculator("15", "12+3"),
            CalculatorExpression.resolveCommittedCandidate("hello 12+3"),
        )
        assertEquals(
            CalculatorExpression.CommittedCalculator("8", "3 + 5"),
            CalculatorExpression.resolveCommittedCandidate("3 + 5"),
        )
    }

    // §3.1-4 阶乘/幂/开方/大小比较扩展：先写测试（RED），再实现。
    @Test fun factorial() {
        assertEquals(120.0, CalculatorExpression.evaluate("5!")!!, 1e-9)
        assertEquals(1.0, CalculatorExpression.evaluate("0!")!!, 1e-9)
        assertEquals(120.0, CalculatorExpression.evaluate("(2+3)!")!!, 1e-9)
        assertEquals(12.0, CalculatorExpression.evaluate("2*3!")!!, 1e-9)
        assertEquals(720.0, CalculatorExpression.evaluate("3!!")!!, 1e-9)
        assertEquals(6.0, CalculatorExpression.evaluate("(√9)!")!!, 1e-9)
        assertEquals(123.0, CalculatorExpression.evaluate("5!+3")!!, 1e-9)
    }
    @Test fun factorialInvalidNull() {
        assertNull(CalculatorExpression.evaluate("5.5!"))
        assertNull(CalculatorExpression.evaluate("(-1)!"))
        assertNull(CalculatorExpression.evaluate("1001!"))
        // 171! 溢出 Double 上限，按既有口径返回 null；170! 仍有限。
        assertNull(CalculatorExpression.evaluate("171!"))
        assertTrue(CalculatorExpression.evaluate("170!")!!.isFinite())
    }
    @Test fun power() {
        assertEquals(1024.0, CalculatorExpression.evaluate("2^10")!!, 1e-9)
        // 右结合：2^(3^2)=512，不是 (2^3)^2=64。
        assertEquals(512.0, CalculatorExpression.evaluate("2^3^2")!!, 1e-9)
        assertEquals(0.25, CalculatorExpression.evaluate("2^-2")!!, 1e-9)
        assertEquals(3.0, CalculatorExpression.evaluate("9^0.5")!!, 1e-9)
        assertEquals(1.0, CalculatorExpression.evaluate("0^0")!!, 1e-9)
        // 一元负号绑在底数上：(-2)^2=4，与常见手机计算器一致。
        assertEquals(4.0, CalculatorExpression.evaluate("-2^2")!!, 1e-9)
        assertEquals(64.0, CalculatorExpression.evaluate("2^3!")!!, 1e-9)
        assertEquals("1024", CalculatorExpression.resolveCandidate("2^10"))
    }
    @Test fun powerCapNull() {
        assertNull(CalculatorExpression.evaluate("2^10001"))
        assertNull(CalculatorExpression.evaluate("2^-10001"))
        assertNull(CalculatorExpression.evaluate("10^400"))
        assertNull(CalculatorExpression.evaluate("(-8)^(1/3)"))
    }
    @Test fun sqrt() {
        assertEquals(3.0, CalculatorExpression.evaluate("√9")!!, 1e-9)
        assertEquals(5.0, CalculatorExpression.evaluate("√(16+9)")!!, 1e-9)
        assertEquals(6.0, CalculatorExpression.evaluate("2*√9")!!, 1e-9)
        assertEquals(2.0, CalculatorExpression.evaluate("√2^2")!!, 1e-9)
        assertNull(CalculatorExpression.evaluate("√-1"))
        assertNull(CalculatorExpression.evaluate("√(2-5)"))
    }
    @Test fun comparison() {
        assertEquals(1.0, CalculatorExpression.evaluate("3>2")!!, 1e-9)
        assertEquals(0.0, CalculatorExpression.evaluate("2>3")!!, 1e-9)
        assertEquals(1.0, CalculatorExpression.evaluate("3=3")!!, 1e-9)
        assertEquals(1.0, CalculatorExpression.evaluate("3==3")!!, 1e-9)
        assertEquals(0.0, CalculatorExpression.evaluate("3=4")!!, 1e-9)
        assertEquals(1.0, CalculatorExpression.evaluate("2<=2")!!, 1e-9)
        assertEquals(0.0, CalculatorExpression.evaluate("5>=6")!!, 1e-9)
        assertEquals(1.0, CalculatorExpression.evaluate("3+5>7")!!, 1e-9)
        assertEquals(1.0, CalculatorExpression.evaluate("1<2<3")!!, 1e-9)
        assertEquals("1", CalculatorExpression.resolveCandidate("3>2"))
        assertEquals("0", CalculatorExpression.resolveCandidate("2>3"))
        // 末尾 '=' 仍是原有“等于键”语义：先剥掉再按算术求值。
        assertEquals(8.0, CalculatorExpression.evaluate("3+5=")!!, 1e-9)
        assertNull(CalculatorExpression.evaluate("3>"))
        assertNull(CalculatorExpression.evaluate("!5"))
    }
    @Test fun likelyNewOperators() {
        assertTrue(CalculatorExpression.isLikelyExpression("5!"))
        assertTrue(CalculatorExpression.isLikelyExpression("2^3"))
        assertTrue(CalculatorExpression.isLikelyExpression("√9"))
        assertTrue(CalculatorExpression.isLikelyExpression("3>2"))
        assertTrue(!CalculatorExpression.isLikelyExpression("√"))
        assertTrue(!CalculatorExpression.isLikelyExpression("!"))
    }
    @Test fun scientificNotationNotMangled() {
        // 幂运算易得大结果：科学计数法尾部的 0 不得被当成小数尾零剥掉。
        assertEquals("1.0E20", CalculatorExpression.resolveCandidate("10^20"))
        assertEquals("10000000000", CalculatorExpression.resolveCandidate("10^10"))
    }

    // 百分号后缀、根号前缀与 ×÷− 字形归一：运算符恒半角上屏，
    // ×÷ 为显示兼上屏字形，计算侧同义认读。
    @Test fun sqrtPercentAndAliases() {
        assertEquals("99.1", CalculatorExpression.resolveCandidate("12×8+6-√9+10%"))
        assertEquals(3.0, CalculatorExpression.evaluate("√9")!!, 1e-9)
        assertEquals(4.0, CalculatorExpression.evaluate("√(9+7)")!!, 1e-9)
        assertEquals(0.5, CalculatorExpression.evaluate("50%")!!, 1e-9)
        assertEquals(2.5, CalculatorExpression.evaluate("10÷4")!!, 1e-9)
        assertEquals(2.0, CalculatorExpression.evaluate("5−3")!!, 1e-9)
        assertEquals(96.0, CalculatorExpression.evaluate("12×8")!!, 1e-9)
        assertNull(CalculatorExpression.evaluate("√-9"))
    }
    @Test fun percentSuffixSemantics() {
        // 后缀 % 即除以 100，不做“加百分之几”的相对口径。
        assertEquals(200.1, CalculatorExpression.evaluate("200+10%")!!, 1e-9)
        assertEquals(0.05, CalculatorExpression.evaluate("(2+3)%")!!, 1e-9)
        assertEquals(0.005, CalculatorExpression.evaluate("50%%")!!, 1e-9)
        // √ 只绑其后的主元，% 作用于开方结果。
        assertEquals(0.03, CalculatorExpression.evaluate("√9%")!!, 1e-9)
        assertNull(CalculatorExpression.evaluate("%"))
        assertNull(CalculatorExpression.evaluate("10%2"))
        assertTrue(CalculatorExpression.isLikelyExpression("50%"))
        assertTrue(CalculatorExpression.isLikelyExpression("12×8"))
        assertTrue(!CalculatorExpression.isLikelyExpression("%"))
    }
    @Test fun roundingSixDecimalsHalfUp() {
        assertEquals("0.3", CalculatorExpression.resolveCandidate("0.1+0.2"))
        assertEquals("0.333333", CalculatorExpression.resolveCandidate("1/3"))
        assertEquals("0.666667", CalculatorExpression.resolveCandidate("2/3"))
        // 舍入到 6 位会变 0 的极小结果保留原值，不报假 0。
        assertEquals("0.0000001", CalculatorExpression.resolveCandidate("1/10000000"))
    }
    @Test fun committedSqrtPercentAndAliases() {
        assertEquals(
            CalculatorExpression.CommittedCalculator("99.1", "12×8+6-√9+10%"),
            CalculatorExpression.resolveCommittedCandidate("算式 12×8+6-√9+10%"),
        )
        assertEquals(
            CalculatorExpression.CommittedCalculator("3", "√9"),
            CalculatorExpression.resolveCommittedCandidate("√9"),
        )
        assertEquals(
            CalculatorExpression.CommittedCalculator("0.5", "50%"),
            CalculatorExpression.resolveCommittedCandidate("50%"),
        )
        assertEquals(
            CalculatorExpression.CommittedCalculator("2.5", "10÷4"),
            CalculatorExpression.resolveCommittedCandidate("10÷4"),
        )
        assertEquals(
            CalculatorExpression.CommittedCalculator("2", "5−3"),
            CalculatorExpression.resolveCommittedCandidate("5−3"),
        )
        // 既有运算符直送尾部同口径：幂、阶乘、比较不被尾部截断。
        assertEquals(
            CalculatorExpression.CommittedCalculator("8", "2^3"),
            CalculatorExpression.resolveCommittedCandidate("2^3"),
        )
        assertEquals(
            CalculatorExpression.CommittedCalculator("120", "5!"),
            CalculatorExpression.resolveCommittedCandidate("5!"),
        )
        assertEquals(
            CalculatorExpression.CommittedCalculator("1", "3>2"),
            CalculatorExpression.resolveCommittedCandidate("3>2"),
        )
    }
    @Test fun halfWidthOperatorsAccepted() {
        // 数字栏运算符恒半角：+ - = % 以半角形进计算器即认读，
        // 不依赖全角标点换算。
        assertEquals("1.5", CalculatorExpression.resolveCandidate("50%+1"))
        assertEquals("8", CalculatorExpression.resolveCandidate("3+5="))
        assertEquals("-3", CalculatorExpression.resolveCandidate("5-8"))
    }
}
