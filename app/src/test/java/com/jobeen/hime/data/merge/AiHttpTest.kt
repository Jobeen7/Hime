// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class AiHttpTest {
    private class Ok : AiHttp.Client { override fun send(r: AiHttp.Request) = AiHttp.Response(true, " ok ", 200) }
    private class Flaky(var n: Int = 0) : AiHttp.Client { override fun send(r: AiHttp.Request) = if (++n < 2) AiHttp.Response(false, "", 503) else AiHttp.Response(true, "ok", 200) }
    private class NotFound(var calls: Int = 0) : AiHttp.Client { override fun send(r: AiHttp.Request) = AiHttp.Response(false, "", 404).also { calls++ } }
    private class AlwaysFail(var calls: Int = 0) : AiHttp.Client { override fun send(r: AiHttp.Request) = AiHttp.Response(false, "", 503).also { calls++ } }
    @Test fun validate() { assertNotNull(AiHttp.validate(AiHttp.Request("http://x", "hi", 64))); assertNull(AiHttp.validate(AiHttp.Request("https://x", "hi", 64))) }
    @Test fun lanAllowed() {
        assertNull(AiHttp.validate(AiHttp.Request("http://localhost:8000", "hi", 64)))
        assertNull(AiHttp.validate(AiHttp.Request("http://127.0.0.1:11434", "hi", 64)))
        assertNull(AiHttp.validate(AiHttp.Request("http://192.168.1.8/v1", "hi", 64), cleartextAllowed = true))
        assertNotNull(AiHttp.validate(AiHttp.Request("http://192.168.1.8/v1", "hi", 64)))
        assertNull(AiHttp.validate(AiHttp.Request("http://10.0.0.5", "hi", 64), cleartextAllowed = true))
        assertNotNull(AiHttp.validate(AiHttp.Request("http://10.0.0.5", "hi", 64)))
        assertNull(AiHttp.validate(AiHttp.Request("http://172.16.9.9", "hi", 64), cleartextAllowed = true))
        assertNotNull(AiHttp.validate(AiHttp.Request("http://172.16.9.9", "hi", 64)))
        assertNull(AiHttp.validate(AiHttp.Request("http://172.31.255.1", "hi", 64), cleartextAllowed = true))
        assertNotNull(AiHttp.validate(AiHttp.Request("http://172.31.255.1", "hi", 64)))
    }
    @Test fun lanRejected() {
        assertNotNull(AiHttp.validate(AiHttp.Request("http://172.32.0.1", "hi", 64)))
        assertNotNull(AiHttp.validate(AiHttp.Request("http://8.8.8.8", "hi", 64)))
        assertNotNull(AiHttp.validate(AiHttp.Request("http://example.com", "hi", 64)))
        assertNotNull(AiHttp.validate(AiHttp.Request("ftp://127.0.0.1", "hi", 64)))
    }
    @Test fun retry() { assertTrue(AiHttp.withRetry(Flaky(), AiHttp.Request("https://x", "hi", 64)).ok) }
    @Test fun fourxxNoRetry() {
        val c = NotFound()
        val r = AiHttp.withRetry(c, AiHttp.Request("https://x", "hi", 64))
        assertFalse(r.ok); assertEquals(1, c.calls)
    }
    @Test fun ok() { assertTrue(AiHttp.withRetry(Ok(), AiHttp.Request("https://x", "hi", 64)).ok) }

    /** w5-bangbang G4-P3-3：始终失败时打满重试、返回最后一次失败响应（末尾 return last!! 处）。 */
    @Test fun alwaysFailsReturnsLastAfterExhaustingRetries() {
        val c = AlwaysFail()
        val r = AiHttp.withRetry(c, AiHttp.Request("https://x", "hi", 64))
        assertFalse(r.ok)
        assertEquals(503, r.code)
        assertEquals(AiHttp.MAX_RETRY + 1, c.calls)
    }

    /** w5-http G2-D7：AiHttp 版是 data.ai 版的委托，两实现逐 URL 一致。 */
    @Test fun isAllowedBaseUrlMatchesAiVersion() {
        val urls = listOf(
            "https://api.deepseek.com",
            "https://api.example.com:8443/v1",
            "http://api.deepseek.com",
            "http://8.8.8.8",
            "http://localhost:8080",
            "http://127.0.0.1:8080",
            "http://10.0.0.5",
            "http://192.168.1.100",
            "http://172.16.0.1",
            "http://172.31.255.255",
            "http://172.32.0.1",
            "http://172.15.0.1",
            "ftp://192.168.1.1",
            "api.deepseek.com",
            "",
            "  https://api.example.com  ",
        )
        for (url in urls) {
            assertEquals(
                "isAllowedBaseUrl($url)",
                com.jobeen.hime.data.ai.isAllowedBaseUrl(url),
                AiHttp.isAllowedBaseUrl(url),
            )
        }
    }

    /** w5-http G2-C11：parseReply 走共享 SSE 解析（delta 抽取＋[DONE]＋整包 message）。 */
    @Test fun parseReplySseExtractsDelta() {
        assertEquals(
            "你好世界",
            AiHttp.parseReply(
                "data: {\"choices\":[{\"delta\":{\"content\":\"你好\"}}]}\n\n" +
                    "data: {\"choices\":[{\"delta\":{\"content\":\"世界\"}}]}\n\n" +
                    "data: [DONE]\n",
            ),
        )
    }

    @Test fun parseReplyNonStreamingMessage() {
        assertEquals(
            "hello",
            AiHttp.parseReply("{\"choices\":[{\"message\":{\"content\":\"hello\"}}]}"),
        )
    }

    @Test fun parseReplyIgnoresDirtySseLines() {
        assertEquals(
            "ok",
            AiHttp.parseReply("data: {not json}\ndata: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n"),
        )
    }
}
