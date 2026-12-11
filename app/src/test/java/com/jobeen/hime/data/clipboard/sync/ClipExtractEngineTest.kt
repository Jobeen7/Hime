// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** F13 提取引擎：地址解析＋链接／邮箱＋自定义正则（匿名规则）。 */
class ClipExtractEngineTest {

    @Test
    fun chineseAddress_extracted() {
        val hits = ClipExtractEngine.extractBuiltin("请寄到北京市朝阳区望京街道阜通东大街 6 号，谢谢")
        val addr = hits.firstOrNull { it.kind == ClipExtractEngine.KIND_ADDRESS }
        assertTrue(addr != null)
        assertTrue(addr!!.text.contains("北京市朝阳区"))
        assertTrue(addr.text.contains("6 号"))
    }

    @Test
    fun linkAndEmail_extracted() {
        val hits = ClipExtractEngine.extractBuiltin(
            "官网 https://example.com/a?x=1 联系 a@b.com 即可",
        )
        assertTrue(hits.any { it.kind == ClipExtractEngine.KIND_LINK && it.text.startsWith("https://example.com") })
        assertTrue(hits.any { it.kind == ClipExtractEngine.KIND_EMAIL && it.text == "a@b.com" })
    }

    @Test
    fun noMatch_empty() {
        assertTrue(ClipExtractEngine.extractBuiltin("今天天气不错").isEmpty())
        assertTrue(ClipExtractEngine.extractBuiltin("").isEmpty())
    }

    @Test
    fun customRule_extractsAndInvalidSkipped() {
        val rules = listOf(
            ClipExtractRule("""订单号[:：]\s*([A-Za-z0-9]{6,})"""),
            ClipExtractRule("""([unclosed"""),
            ClipExtractRule("""SF\d{13}"""),
        )
        val hits = ClipExtractEngine.extractWithRules(
            "订单号：AB123456，快递 SF1234567890123 已发出",
            rules,
        )
        assertTrue(hits.all { it.kind == ClipExtractEngine.KIND_CUSTOM })
        assertTrue(hits.any { it.text.contains("AB123456") })
        assertTrue(hits.any { it.text == "SF1234567890123" })
        assertEquals(2, hits.size)
    }

    @Test
    fun customRule_limitsEnforced() {
        val many = (1..25).map { ClipExtractRule("x") }
        val hits = ClipExtractEngine.extractWithRules("x x x", many)
        // 最多 20 条规则生效：25 条规则只跑前 20 条，每条命中一个 "x"。
        assertEquals(20, hits.size)
        assertTrue(hits.all { it.text == "x" })
        val tooLong = listOf(ClipExtractRule("x".repeat(257)))
        assertTrue(ClipExtractEngine.extractWithRules("x", tooLong).isEmpty())
        // 256 字正好在上限内：仍生效。
        val atLimit = listOf(ClipExtractRule("x".repeat(255) + "y"))
        assertTrue(ClipExtractEngine.extractWithRules("x".repeat(255) + "y", atLimit).isNotEmpty())
    }

    @Test
    fun extractAll_dedupes() {
        val hits = ClipExtractEngine.extractAll(
            "见 https://example.com 详见 https://example.com",
            listOf(ClipExtractRule("""https?://\S+""")),
        )
        assertEquals(1, hits.count { it.text.startsWith("https://example.com") })
    }

    @Test
    fun rule_compiledNullOnInvalid() {
        assertEquals(null, ClipExtractRule("""([unclosed""").compiled())
        assertTrue(ClipExtractRule("""\d+""").compiled() != null)
    }

    @Test
    fun probePattern_okForNormalRule() {
        val probe = ClipExtractEngine.probePattern("""SF\d{13}""")
        assertTrue(probe is PatternProbe.Ok)
        assertEquals(1, (probe as PatternProbe.Ok).matchCount)
    }

    @Test
    fun probePattern_rejectsTooLongInvalidAndCatastrophic() {
        assertTrue(ClipExtractEngine.probePattern("x".repeat(257)) is PatternProbe.TooLong)
        assertTrue(ClipExtractEngine.probePattern("""([unclosed""") is PatternProbe.Invalid)
        // 嵌套量词 + 尾部不匹配字符：样本里的 8000 个 a 足以让回溯爆炸
        // （30 个 a 在本机 JVM 上只要 1ms，测不出来），
        // 试跑应在时限内判过慢，而不是跑完或卡住。
        val slow = ClipExtractEngine.probePattern("""(a+)+$""")
        assertTrue("expected TooSlow, got $slow", slow is PatternProbe.TooSlow)
    }

    @Test
    fun previewMatches_returnsNullForUnusablePattern() {
        assertEquals(null, ClipExtractEngine.previewMatches("""([unclosed""", "abc 123"))
        assertEquals(null, ClipExtractEngine.previewMatches("x".repeat(257), "abc 123"))
        assertEquals(listOf("123"), ClipExtractEngine.previewMatches("""\d+""", "abc 123"))
        assertEquals(emptyList<String>(), ClipExtractEngine.previewMatches("""\d+""", "abc"))
    }

    @Test
    fun extractBuiltin_beyondScanLimit_notExtracted() {
        val text = "x".repeat(ClipExtractEngine.MAX_SCAN_LENGTH) + " https://example.com/late"
        assertTrue(ClipExtractEngine.extractBuiltin(text).none { it.kind == ClipExtractEngine.KIND_LINK })
    }
}
