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
 * 未配置不造请求、外部编解码往返。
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
            externalEnabled = false, multilangEnabled = false,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideCommit_aiEnabledHit_interceptsAssistant() {
        val d = InputPathRouter.decideCommit(
            "/translate hello", aiEnabled = true,
            externalEnabled = false, multilangEnabled = false,
        )
        assertEquals(InputPathRouter.RouteAction.ASSISTANT, d.action)
        assertEquals(Assistant.Intent.TRANSLATE, d.intent)
        assertEquals("hello", d.contextText)
    }

    @Test
    fun decideCommit_normalText_passThroughEvenWhenAllEnabled() {
        val d = InputPathRouter.decideCommit(
            "hello world", aiEnabled = true,
            externalEnabled = true, multilangEnabled = true,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideCommit_chineseNormalWord_passThrough() {
        // 普通中文词（未以触发词起首）不拦截
        val d = InputPathRouter.decideCommit(
            "你好世界", aiEnabled = true,
            externalEnabled = true, multilangEnabled = true,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideCommit_externalPrefix_hitsCodec() {
        val d = InputPathRouter.decideCommit(
            "/external hello", aiEnabled = false,
            externalEnabled = true, multilangEnabled = false,
        )
        assertEquals(InputPathRouter.RouteAction.EXTERNAL_CODEC, d.action)
        assertEquals("hello", d.payloadText)
    }

    @Test
    fun decideCommit_externalDisabled_passThrough() {
        val d = InputPathRouter.decideCommit(
            "/external hello", aiEnabled = false,
            externalEnabled = false, multilangEnabled = false,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideCommit_externalEmptyPayload_passThrough() {
        val d = InputPathRouter.decideCommit(
            "/external   ", aiEnabled = false,
            externalEnabled = true, multilangEnabled = false,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideCommit_multilangKana_passThrough() {
        // D S2：提交不再标记多语言（无第二引擎可切），一律透传。
        val d = InputPathRouter.decideCommit(
            "こんにちは", aiEnabled = false,
            externalEnabled = false, multilangEnabled = true,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideCommit_multilangLatin_passThrough() {
        val d = InputPathRouter.decideCommit(
            "hello", aiEnabled = false,
            externalEnabled = false, multilangEnabled = true,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideCommit_multilangDisabled_passThrough() {
        val d = InputPathRouter.decideCommit(
            "こんにちは", aiEnabled = false,
            externalEnabled = false, multilangEnabled = false,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    // ── 键序决策 ──

    @Test
    fun decideSequence_pinyin_passThrough() {
        val d = InputPathRouter.decideSequence("nihao", multilangEnabled = true)
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideSequence_hangul_flags() {
        val d = InputPathRouter.decideSequence("안녕", multilangEnabled = true)
        assertEquals(InputPathRouter.RouteAction.MULTILANG_FLAG, d.action)
        assertEquals("hangul", d.engineId)
    }

    @Test
    fun decideSequence_disabled_passThrough() {
        val d = InputPathRouter.decideSequence("안녕", multilangEnabled = false)
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideSequence_blank_passThrough() {
        val d = InputPathRouter.decideSequence("  ", multilangEnabled = true)
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideSequence_hangul_carriesSchemeHint() {
        // 键序命中时查 MultilangSchemes 附带布局提示（仅预览/打点，不切引擎）
        val d = InputPathRouter.decideSequence("안녕", multilangEnabled = true)
        assertEquals(InputPathRouter.RouteAction.MULTILANG_FLAG, d.action)
        assertEquals("ko-hangul", d.schemeId)
        assertEquals("european", d.layoutHint)
    }

    @Test
    fun decideSequence_kana_carriesKanaHint() {
        val d = InputPathRouter.decideSequence("こんにちは", multilangEnabled = true)
        assertEquals(InputPathRouter.RouteAction.MULTILANG_FLAG, d.action)
        assertEquals("ja-jaroomaji", d.schemeId)
        assertEquals("kana", d.layoutHint)
    }

    @Test
    fun decideSequence_jyutping_active_flags_not_passthrough() {
        // F04：粤语方案激活且已安装时，拉丁键序也不再透传，标记粤语引擎
        val d = InputPathRouter.decideSequence("nei5", multilangEnabled = true, activeSchemeId = "jyutping", activeSchemeInstalled = true)
        assertEquals(InputPathRouter.RouteAction.MULTILANG_FLAG, d.action)
        assertEquals("jyutping", d.engineId)
        assertEquals("jyutping", d.schemeId)
        assertEquals("jyutping", d.layoutHint)
        assertEquals("nei5", d.payloadText)
    }

    @Test
    fun decideSequence_jyutping_not_installed_passThrough() {
        // 粤语未安装：不标记粤语，拉丁键序仍透传，绝不假装已切
        val d = InputPathRouter.decideSequence("nei5", multilangEnabled = true, activeSchemeId = "jyutping", activeSchemeInstalled = false)
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideSequence_jyutping_not_active_passThrough() {
        val d = InputPathRouter.decideSequence("nei5", multilangEnabled = true, activeSchemeId = "wanxiang", activeSchemeInstalled = true)
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
        val d2 = InputPathRouter.decideSequence("nei5", multilangEnabled = true, activeSchemeId = null, activeSchemeInstalled = true)
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d2.action)
    }

    @Test
    fun decideSequence_jyutping_active_disabled_passThrough() {
        val d = InputPathRouter.decideSequence("nei5", multilangEnabled = false, activeSchemeId = "jyutping", activeSchemeInstalled = true)
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun decideSequence_passThrough_carriesNoHint() {
        val d = InputPathRouter.decideSequence("nihao", multilangEnabled = true)
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
        assertNull(d.schemeId)
        assertNull(d.layoutHint)
    }

    @Test
    fun decideSequence_disabled_carriesNoHint() {
        // 门控关闭零行为：不标记、不查方案表
        val d = InputPathRouter.decideSequence("안녕", multilangEnabled = false)
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
        assertNull(d.schemeId)
        assertNull(d.layoutHint)
    }

    @Test
    fun decideCommit_multilang_carriesNoHint() {
        // 提交路径永不附方案提示；未真切换引擎前提交一律透传（D S2）
        val d = InputPathRouter.decideCommit(
            "こんにちは", aiEnabled = false,
            externalEnabled = false, multilangEnabled = true,
        )
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
        assertNull(d.schemeId)
        assertNull(d.layoutHint)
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

    // ── 外部编解码 ──

    @Test
    fun codecEcho_preservesText() {
        assertEquals("hello 世界", InputPathRouter.codecEcho("hello 世界"))
    }

    @Test
    fun codecEcho_empty_staysEmpty() {
        assertEquals("", InputPathRouter.codecEcho(""))
    }

    @Test
    fun externalRoundTripAlias_matchesCodecEcho() {
        assertEquals(
            InputPathRouter.codecEcho("hello"),
            InputPathRouter.externalRoundTrip("hello"),
        )
    }
@Test
    fun externalIpc_nullTarget_echo() {
        assertEquals("hello", InputPathRouter.externalIpc("hello", null))
    }

    @Test
    fun externalIpc_unreachable_fallbackPayload() {
        val server = java.net.ServerSocket(0)
        val port = server.localPort
        server.close()
        val target = EngineLink.Target("127.0.0.1", port, null, 300)
        assertEquals("hello", InputPathRouter.externalIpc("hello", target))
    }

    @Test
    fun externalIpc_loopback_handshakeEcho() {
        val server = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 3000
        val port = server.localPort
        val t = Thread {
            server.use { s ->
                val client = s.accept()
                client.soTimeout = 3000
                val hello = EngineLink.readFrame(client.getInputStream())
                assertNotNull(hello)
                client.getOutputStream().write(ExternalEngine.encode("OK version=1 capabilities=engine"))
                client.getOutputStream().flush()
                val req = EngineLink.readFrame(client.getInputStream())
                assertNotNull(req)
                client.getOutputStream().write(ExternalEngine.encode("echo:" + req))
                client.getOutputStream().flush()
                client.close()
            }
        }
        t.start()
        val target = EngineLink.Target("127.0.0.1", port, "tok")
        assertEquals("echo:hi", InputPathRouter.externalIpc("hi", target))
        t.join(3000)
    }

    @Test
    fun parseExternalEndpoint_delegates() {
        assertNotNull(InputPathRouter.parseExternalEndpoint("127.0.0.1:19000"))
        assertNull(InputPathRouter.parseExternalEndpoint(""))
        assertNull(InputPathRouter.parseExternalEndpoint("127.0.0.1:80"))
    }
}
