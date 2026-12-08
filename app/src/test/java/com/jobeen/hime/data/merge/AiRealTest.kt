// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class AiRealTest {
    @Test fun httpRejectedLocally() { val c = AiRealClient.UrlClient(); val r = c.send(AiHttp.Request("http://insecure", "hi", 64)); assertFalse(r.ok); assertEquals(0, r.code) }
    @Test fun budgetFixed() { assertEquals(8000L, AiRealClient.budgetMs(64, 8000L)); assertEquals(8000L, AiRealClient.budgetMs(4096, 8000L)) }
    @Test fun parseTrims() { assertEquals("ok", AiHttp.parseReply("ok")) }
    @Test fun chatUrlAppendsSuffix() {
        assertEquals("https://example.com/chat/completions", AiRealClient.chatUrl("https://example.com"))
        assertEquals("https://example.com/api/chat/completions", AiRealClient.chatUrl("https://example.com/api/"))
        assertEquals("https://example.com/chat/completions", AiRealClient.chatUrl("https://example.com/chat/completions"))
    }
    @Test fun chatBodyShape() {
        val body = AiRealClient.buildChatBody("hello", 128, model = "m1", systemPrompt = "sys")
        assertTrue(body.contains("\"model\":\"m1\""))
        assertTrue(body.contains("\"messages\":[{\"role\":\"system\",\"content\":\"sys\"},{\"role\":\"user\",\"content\":\"hello\"}]"))
        assertTrue(body.contains("\"stream\":true"))
        assertTrue(body.contains("\"include_usage\":true"))
        assertTrue(body.contains("\"max_tokens\":128"))
    }
    @Test fun chatBodyOmitsBlankModel() {
        val body = AiRealClient.buildChatBody("hello", 64)
        assertFalse(body.contains("\"model\""))
    }
    @Test fun chatBodyEscapes() {
        val body = AiRealClient.buildChatBody("a\"b\nc\\d", 64)
        assertTrue(body.contains("a\\\"b\\nc\\\\d"))
    }

    /** §4-F4：推理参数分支——默认不发 thinking/reasoning 参数（与旧请求体字节等价）。 */
    @Test fun chatBodyOmitsReasoningByDefault() {
        val body = AiRealClient.buildChatBody("hello", 64, model = "m1")
        assertFalse(body.contains("reasoning_effort"))
        assertFalse(body.contains("enable_thinking"))
    }
    @Test fun chatBodyReasoningEffort() {
        val body = AiRealClient.buildChatBody("hello", 64, reasoningEffort = "high")
        assertTrue(body.contains("\"reasoning_effort\":\"high\""))
    }
    @Test fun chatBodyReasoningEffortInvalidDropped() {
        val body = AiRealClient.buildChatBody("hello", 64, reasoningEffort = "bogus")
        assertFalse(body.contains("reasoning_effort"))
    }
    @Test fun chatBodyEnableThinking() {
        assertTrue(AiRealClient.buildChatBody("hello", 64, enableThinking = true).contains("\"enable_thinking\":true"))
        assertTrue(AiRealClient.buildChatBody("hello", 64, enableThinking = false).contains("\"enable_thinking\":false"))
    }
    @Test fun chatBodyReasoningAndThinkingTogether() {
        val body = AiRealClient.buildChatBody("hello", 64, reasoningEffort = "low", enableThinking = true)
        assertTrue(body.contains("\"reasoning_effort\":\"low\""))
        assertTrue(body.contains("\"enable_thinking\":true"))
    }

    /** §4-F4：Request → send → 请求体，推理参数真正随请求发出（非仅 buildChatBody 拼串）。 */
    @Test fun sendForwardsReasoningParams() {
        var captured = ""
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/chat/completions") { exchange ->
            captured = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
            val body = "data: {\"choices\":[{\"delta\":{\"content\":\"hi\"}}]}\n\ndata: [DONE]\n\n".toByteArray()
            exchange.responseHeaders.set("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.write(body)
            exchange.responseBody.close()
        }
        server.start()
        try {
            val port = server.address.port
            val r = AiRealClient.UrlClient().send(
                AiHttp.Request("http://127.0.0.1:$port", "hi", 64, reasoningEffort = "medium", enableThinking = true)
            )
            assertTrue(r.ok)
            assertTrue(captured.contains("\"reasoning_effort\":\"medium\""))
            assertTrue(captured.contains("\"enable_thinking\":true"))
        } finally {
            server.stop(0)
        }
    }

    /** w5-http G2-D9：OkHttp 版 send 解析 SSE 回复；302 不跟随；超大正文按失败计。 */
    @Test fun sendParsesSseReplyViaHttp() {
        var hits = 0
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/chat/completions") { exchange ->
            hits++
            val body = "data: {\"choices\":[{\"delta\":{\"content\":\"hi\"}}]}\n\ndata: [DONE]\n\n".toByteArray()
            exchange.responseHeaders.set("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.write(body)
            exchange.responseBody.close()
        }
        server.start()
        try {
            val port = server.address.port
            val r = AiRealClient.UrlClient().send(AiHttp.Request("http://127.0.0.1:$port", "hi", 64))
            assertEquals(1, hits)
            assertTrue(r.ok)
            assertEquals(200, r.code)
            assertEquals("hi", r.text)
        } finally {
            server.stop(0)
        }
    }

    @Test fun sendDoesNotFollowRedirect() {
        var firstHits = 0
        var otherHits = 0
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/chat/completions") { exchange ->
            firstHits++
            exchange.responseHeaders.set("Location", "/other")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/other") { exchange ->
            otherHits++
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
        try {
            val port = server.address.port
            val r = AiRealClient.UrlClient().send(AiHttp.Request("http://127.0.0.1:$port", "hi", 64))
            assertEquals(1, firstHits)
            assertEquals(0, otherHits)
            assertFalse(r.ok)
        } finally {
            server.stop(0)
        }
    }

    @Test fun sendRejectsOversizeBody() {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/chat/completions") { exchange ->
            val body = "x".repeat(1024 * 1024 + 100).toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.write(body)
            exchange.responseBody.close()
        }
        server.start()
        try {
            val port = server.address.port
            val r = AiRealClient.UrlClient().send(AiHttp.Request("http://127.0.0.1:$port", "hi", 64))
            assertFalse(r.ok)
            assertEquals(0, r.code)
        } finally {
            server.stop(0)
        }
    }
}
