// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** E10 窄链适配单测：主线模式源（当前恒 null、默认模式须门控＋端点双备）与调用器（请求形状、超时透传、失败口径）。 */
class VoiceAiNarrowChainTest {

    private class CapturingClient(
        private val response: AiHttp.Response,
    ) : AiHttp.Client {
        var lastRequest: AiHttp.Request? = null
        var lastTimeoutMs: Int? = null
        override fun send(r: AiHttp.Request): AiHttp.Response {
            lastRequest = r
            return response
        }
    }

    // ---- 模式源 ----

    @Test
    fun modes_currentIsAlwaysNullOnMainline() {
        val modes = VoiceAiNarrowChain.NarrowChainVoiceAiModes(
            aiEnabled = true,
            endpointConfigured = true,
        )
        assertNull(modes.currentMode())
    }

    @Test
    fun modes_defaultExistsOnlyWhenGateOnAndEndpointConfigured() {
        val both = VoiceAiNarrowChain.NarrowChainVoiceAiModes(true, true)
        val default = both.defaultMode()
        assertTrue(default != null)
        assertEquals(VoiceAiNarrowChain.DEFAULT_MODE_CODE, default?.code)
        assertEquals(VoiceAiNarrowChain.DEFAULT_MODE_PROMPT, default?.systemPrompt)

        assertNull(VoiceAiNarrowChain.NarrowChainVoiceAiModes(false, true).defaultMode())
        assertNull(VoiceAiNarrowChain.NarrowChainVoiceAiModes(true, false).defaultMode())
        assertNull(VoiceAiNarrowChain.NarrowChainVoiceAiModes(false, false).defaultMode())
    }

    // ---- 请求构造 ----

    @Test
    fun buildRequest_validSeparatesSystemPromptAndUserText() {
        val req = VoiceAiNarrowChain.buildRequest(
            endpoint = "https://api.example.com/v1",
            systemPrompt = "先纠错。\n\n请处理下面文本：",
            userText = "你好世界",
        )
        assertTrue(req != null)
        assertEquals("https://api.example.com/v1", req?.endpoint)
        assertEquals("你好世界", req?.prompt)
        assertEquals("先纠错。\n\n请处理下面文本：", req?.systemPrompt)
    }

    @Test
    fun buildRequest_blankEndpointOrText_returnsNull() {
        assertNull(
            VoiceAiNarrowChain.buildRequest("", "提示词", "你好"),
        )
        assertNull(
            VoiceAiNarrowChain.buildRequest("https://api.example.com/v1", "提示词", "   "),
        )
    }

    @Test
    fun buildRequest_disallowedUrl_returnsNull() {
        // 公网 http 与非 http(s) 端点不放行（与 AiHttp 准入同口径）。
        assertNull(
            VoiceAiNarrowChain.buildRequest("http://api.example.com/v1", "提示词", "你好"),
        )
        assertNull(
            VoiceAiNarrowChain.buildRequest("ftp://api.example.com/v1", "提示词", "你好"),
        )
    }

    // ---- 调用器 ----

    @Test
    fun caller_success_returnsCleanedReply() = runBlocking {
        val client = CapturingClient(AiHttp.Response(true, "  处理结果 \n", 200))
        var seenTimeout: Int? = null
        val caller = VoiceAiNarrowChain.NarrowChainVoiceAiCaller(
            endpoint = "https://api.example.com/v1",
            clientFactory = { timeoutMs ->
                seenTimeout = timeoutMs
                client
            },
        )
        val result = caller.chat("先纠错。", "你好世界", 20_000)
        assertEquals(Result.success("处理结果"), result)
        assertEquals(20_000, seenTimeout)
        assertEquals("你好世界", client.lastRequest?.prompt)
        assertEquals("先纠错。", client.lastRequest?.systemPrompt)
    }

    @Test
    fun caller_httpFailure_reportsCode() = runBlocking {
        val client = CapturingClient(AiHttp.Response(false, "err", 500))
        val caller = VoiceAiNarrowChain.NarrowChainVoiceAiCaller(
            endpoint = "https://api.example.com/v1",
            clientFactory = { client },
        )
        val result = caller.chat("提示词", "你好", 20_000)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("500") == true)
    }

    @Test
    fun caller_networkFailure_reportsNetworkError() = runBlocking {
        val client = CapturingClient(AiHttp.Response(false, "", 0))
        val caller = VoiceAiNarrowChain.NarrowChainVoiceAiCaller(
            endpoint = "https://api.example.com/v1",
            clientFactory = { client },
        )
        val result = caller.chat("提示词", "你好", 20_000)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("网络错误") == true)
    }

    @Test
    fun caller_blankEndpoint_neverCallsClient() = runBlocking {
        var called = false
        val caller = VoiceAiNarrowChain.NarrowChainVoiceAiCaller(
            endpoint = "   ",
            clientFactory = {
                called = true
                CapturingClient(AiHttp.Response(true, "x", 200))
            },
        )
        val result = caller.chat("提示词", "你好", 20_000)
        assertTrue(result.isFailure)
        assertTrue(!called)
    }

    @Test
    fun caller_clientThrows_returnsFailure() = runBlocking {
        val throwing = object : AiHttp.Client {
            override fun send(r: AiHttp.Request): AiHttp.Response =
                throw IllegalStateException("socket closed")
        }
        val caller = VoiceAiNarrowChain.NarrowChainVoiceAiCaller(
            endpoint = "https://api.example.com/v1",
            clientFactory = { throwing },
        )
        val result = caller.chat("提示词", "你好", 20_000)
        assertTrue(result.isFailure)
        assertEquals("socket closed", result.exceptionOrNull()?.message)
    }
}
