// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** F13 提取引擎：地址解析＋链接／邮箱＋自定义正则。 */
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
            ClipExtractRule("订单号", """订单号[:：]\s*([A-Za-z0-9]{6,})"""),
            ClipExtractRule("坏规则", """([unclosed"""),
            ClipExtractRule("快递单号", """SF\d{13}"""),
        )
        val hits = ClipExtractEngine.extractWithRules(
            "订单号：AB123456，快递 SF1234567890123 已发出",
            rules,
        )
        assertTrue(hits.any { it.kind == "订单号" && it.text.contains("AB123456") })
        assertTrue(hits.any { it.kind == "快递单号" && it.text == "SF1234567890123" })
        assertTrue(hits.none { it.kind == "坏规则" })
    }

    @Test
    fun customRule_limitsEnforced() {
        val many = (1..25).map { ClipExtractRule("r$it", "x") }
        val hits = ClipExtractEngine.extractWithRules("x x x", many)
        // 最多 20 条规则生效：25 条规则只跑前 20 条，每条命中一个 "x"。
        assertEquals(20, hits.size)
        assertTrue(hits.all { it.text == "x" })
        val tooLong = listOf(ClipExtractRule("long", "x".repeat(2001)))
        assertTrue(ClipExtractEngine.extractWithRules("x", tooLong).isEmpty())
    }

    @Test
    fun extractAll_dedupes() {
        val hits = ClipExtractEngine.extractAll(
            "见 https://example.com 详见 https://example.com",
            listOf(ClipExtractRule("链接", """https?://\S+""")),
        )
        assertEquals(1, hits.count { it.text.startsWith("https://example.com") })
    }

    @Test
    fun rule_compiledNullOnInvalid() {
        assertEquals(null, ClipExtractRule("bad", """([unclosed""").compiled())
        assertTrue(ClipExtractRule("ok", """\d+""").compiled() != null)
    }
}
