// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Assistant.buildPrompt / parseIntent / cleanReply 边界刻画。
 * 基线（2026-11-29，main 43b6793）：
 * - buildPrompt 先 trim 再 take(3000) 作上下文，随后 (head + " " + ctx).take(MAX_PROMPT=4000)。
 * - head 按 Intent 固定模板，本测试只刻画不改措辞。
 * - parseIntent 严格表，落空为 UNKNOWN。
 * - cleanReply trim 后 take(MAX_REPLY=8000)。
 * 本文件只补边界单测，不改 Assistant 源码；如后续源码改了截断口径，
 * 以测试失败为信号回炉对齐，不要静默放宽断言。
 */
class AssistantBoundaryTest {

    private val heads = mapOf(
        Assistant.Intent.SUMMARIZE to "请把下面文本summarize:",
        Assistant.Intent.TRANSLATE to "请把下面文本translate:",
        Assistant.Intent.REWRITE to "请把下面文本rewrite:",
        Assistant.Intent.UNKNOWN to "请处理:",
    )

    @Test
    fun emptyContext_keepsHeadOnly() {
        val prompt = Assistant.buildPrompt(Assistant.Intent.SUMMARIZE, "")
        assertEquals("请把下面文本summarize: ", prompt)
    }

    @Test
    fun blankContext_trimmedLikeEmpty() {
        val prompt = Assistant.buildPrompt(Assistant.Intent.TRANSLATE, "   \n\t  ")
        assertEquals("请把下面文本translate: ", prompt)
    }

    @Test
    fun contextWhitespace_trimmed() {
        val prompt = Assistant.buildPrompt(Assistant.Intent.REWRITE, "  hello  ")
        assertEquals("请把下面文本rewrite: hello", prompt)
    }

    @Test
    fun contextExactly3000_keptFully() {
        val ctx = "a".repeat(3000)
        val prompt = Assistant.buildPrompt(Assistant.Intent.SUMMARIZE, ctx)
        assertEquals("请把下面文本summarize: ".length + 3000, prompt.length)
        assertTrue(prompt.endsWith(ctx))
        assertTrue(prompt.length <= Assistant.MAX_PROMPT)
    }

    @Test
    fun context3001_truncatedTo3000() {
        val ctx = "a".repeat(3001)
        val prompt = Assistant.buildPrompt(Assistant.Intent.SUMMARIZE, ctx)
        assertEquals("请把下面文本summarize: ".length + 3000, prompt.length)
        assertTrue(prompt.endsWith("a".repeat(3000)))
    }

    @Test
    fun longInjectedText_headPreservedAndCapped() {
        val ctx = "注".repeat(10000)
        val prompt = Assistant.buildPrompt(Assistant.Intent.UNKNOWN, ctx)
        assertTrue(prompt.startsWith("请处理: "))
        assertTrue(prompt.length <= Assistant.MAX_PROMPT)
        assertEquals("请处理: ".length + 3000, prompt.length)
        assertTrue(prompt.endsWith("注".repeat(3000)))
    }

    @Test
    fun heads_perIntent_unchanged() {
        for ((intent, head) in heads) {
            assertTrue(
                "intent $intent head 应原样保留",
                Assistant.buildPrompt(intent, "x").startsWith(head + " "),
            )
        }
    }

    @Test
    fun unknownIntent_blankContext() {
        assertEquals("请处理: ", Assistant.buildPrompt(Assistant.Intent.UNKNOWN, "  "))
    }

    @Test
    fun parseIntent_whitespaceAndCase() {
        assertEquals(Assistant.Intent.TRANSLATE, Assistant.parseIntent("  /TRANSLATE "))
        assertEquals(Assistant.Intent.SUMMARIZE, Assistant.parseIntent("总结"))
        assertEquals(Assistant.Intent.REWRITE, Assistant.parseIntent(" 改写 "))
        assertEquals(Assistant.Intent.UNKNOWN, Assistant.parseIntent(""))
        assertEquals(Assistant.Intent.UNKNOWN, Assistant.parseIntent("   "))
        assertEquals(Assistant.Intent.UNKNOWN, Assistant.parseIntent("/summarize now"))
    }

    @Test
    fun cleanReply_truncatesToMaxReply() {
        val reply = Assistant.cleanReply("a".repeat(10000))
        assertEquals(Assistant.MAX_REPLY, reply.length)
    }

    @Test
    fun cleanReply_blank_becomesEmpty() {
        assertEquals("", Assistant.cleanReply("   \n  "))
    }
}
