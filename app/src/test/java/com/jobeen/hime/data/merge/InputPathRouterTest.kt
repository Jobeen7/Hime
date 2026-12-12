// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 输入路径路由决策单测（纯函数）：
 * 门控关闭透传、触发命中拦截、未命中透传、异常回退透传、
 * 未配置不造请求。
 */
class InputPathRouterTest {

    // ── 助手触发解析 ──

    @Test
    fun assistant_slashTriggerWithContext_hits() {
        val hit = InputPathRouter.parseAssistantTrigger("/summarize hello world")
        assertNotNull(hit)
        assertEquals(Assistant.Intent.SUMMARIZE, hit!!.first)
        assertEquals("hello world", hit.second)
    }

    @Test
    fun assistant_chineseTriggerWithContext_hits() {
        val hit = InputPathRouter.parseAssistantTrigger("翻译 hello")
        assertNotNull(hit)
        assertEquals(Assistant.Intent.TRANSLATE, hit!!.first)
        assertEquals("hello", hit.second)
    }

    @Test
    fun assistant_chineseTriggerNoSpace_hits() {
        val hit = InputPathRouter.parseAssistantTrigger("总结今天的会议要点")
        assertNotNull(hit)
        assertEquals(Assistant.Intent.SUMMARIZE, hit!!.first)
        assertEquals("今天的会议要点", hit.second)
    }

    @Test
    fun assistant_rewriteTrigger_hits() {
        val hit = InputPathRouter.parseAssistantTrigger("/rewrite make it shorter")
        assertNotNull(hit)
        assertEquals(Assistant.Intent.REWRITE, hit!!.first)
    }

    @Test
    fun assistant_triggerWithoutContext_noHit() {
        assertNull(InputPathRouter.parseAssistantTrigger("/summarize"))
        assertNull(InputPathRouter.parseAssistantTrigger("总结"))
        assertNull(InputPathRouter.parseAssistantTrigger("翻译   "))
    }

    @Test
    fun assistant_slashPrefixGlued_noHit() {
        // /summarizeX 不是命令，避免误吞正常输入
        assertNull(InputPathRouter.parseAssistantTrigger("/summarizeX hello"))
    }

    @Test
    fun assistant_normalText_noHit() {
        assertNull(InputPathRouter.parseAssistantTrigger("hello world"))
        assertNull(InputPathRouter.parseAssistantTrigger(""))
        assertNull(InputPathRouter.parseAssistantTrigger("   "))
    }

    @Test
    fun assistant_promptTruncation_kept() {
        // #88 边界保持：超长上下文仍被 buildPrompt 截断到上限内
        val req = InputPathRouter.buildAssistantRequest(
            Assistant.Intent.SUMMARIZE,
            "注".repeat(10000),
            "https://example.com/ai",
        )
        assertNotNull(req)
        assertTrue(req!!.prompt.length <= Assistant.MAX_PROMPT)
        assertTrue(req.prompt.startsWith("请把下面文本总结如下："))
    }

    // ── 提交决策：门控与透传 ──

    @Test
    fun decideCommit_aiDisabled_passThrough() {
        val d = InputPathRouter.decideCommit(
            "/summarize hello", aiEnabled = false,
            scriptEnabled = false,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideCommit_aiEnabledHit_interceptsAssistant() {
        val d = InputPathRouter.decideCommit(
            "/translate hello", aiEnabled = true,
            scriptEnabled = false,
        )
        assertEquals(InputPathRouter.RouteAction.ASSISTANT, d.action)
        assertEquals(Assistant.Intent.TRANSLATE, d.intent)
        assertEquals("hello", d.contextText)
    }

    @Test
    fun decideCommit_normalText_passThroughEvenWhenAllEnabled() {
        val d = InputPathRouter.decideCommit(
            "hello world", aiEnabled = true,
            scriptEnabled = false,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideCommit_chineseNormalWord_passThrough() {
        // 普通中文词（未以触发词起首）不拦截
        val d = InputPathRouter.decideCommit(
            "你好世界", aiEnabled = true,
            scriptEnabled = false,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    // ── 请求构造：未配置绝不造请求 ──

    @Test
    fun buildRequest_blankEndpoint_null() {
        assertNull(
            InputPathRouter.buildAssistantRequest(
                Assistant.Intent.SUMMARIZE, "hello", "",
            )
        )
        assertNull(
            InputPathRouter.buildAssistantRequest(
                Assistant.Intent.SUMMARIZE, "hello", "   ",
            )
        )
    }

    @Test
    fun buildRequest_httpEndpoint_null() {
        assertNull(
            InputPathRouter.buildAssistantRequest(
                Assistant.Intent.SUMMARIZE, "hello", "http://example.com/ai",
            )
        )
    }

    @Test
    fun buildRequest_httpsEndpoint_buildsValidatedRequest() {
        val req = InputPathRouter.buildAssistantRequest(
            Assistant.Intent.TRANSLATE, "hello", "https://example.com/ai",
        )
        assertNotNull(req)
        assertEquals("https://example.com/ai", req!!.endpoint)
        assertNull(AiHttp.validate(req))
        assertTrue(req.prompt.contains("hello"))
    }

}
