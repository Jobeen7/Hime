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
}
