// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class AiPayloadEscapeTest {
    @Test fun quoteEscaped() {
        assertEquals("\\\"", AiRealClient.jsonEscape("\""))
        assertEquals("a\\\"b", AiRealClient.jsonEscape("a\"b"))
    }
    @Test fun backslashEscaped() {
        assertEquals("\\\\", AiRealClient.jsonEscape("\\"))
        assertEquals("a\\\\b", AiRealClient.jsonEscape("a\\b"))
    }
    @Test fun newlineEscaped() {
        assertEquals("a\\nb", AiRealClient.jsonEscape("a\nb"))
        assertEquals("\\r\\t", AiRealClient.jsonEscape("\r\t"))
    }
    @Test fun chineseUnchanged() {
        assertEquals("你好世界", AiRealClient.jsonEscape("你好世界"))
    }
    @Test fun emptyStaysEmpty() {
        assertEquals("", AiRealClient.jsonEscape(""))
        assertEquals(
            "{\"messages\":[{\"role\":\"user\",\"content\":\"\"}],\"stream\":true,\"stream_options\":{\"include_usage\":true},\"max_tokens\":64}",
            AiRealClient.buildBody("", 64),
        )
    }
    @Test fun controlCharUsesUnicodeEscape() {
        assertEquals("\\u0001", AiRealClient.jsonEscape("\u0001"))
        assertEquals("\\u001f", AiRealClient.jsonEscape("\u001f"))
    }
    @Test fun emojiSurrogatePreserved() {
        val out = AiRealClient.jsonEscape("😀")
        assertEquals("😀", out)
        val body = AiRealClient.buildBody("😀", 64)
        assertTrue(body.contains("😀"))
    }
    @Test fun buildBodyContainsEscapes() {
        val body = AiRealClient.buildBody("a\"b\nc\\d", 128)
        assertTrue(body.contains("\"messages\":[{\"role\":\"user\",\"content\":\"a\\\"b\\nc\\\\d\"}]"))
        assertTrue(body.contains("\"stream\":true"))
        assertTrue(body.contains("\"max_tokens\":128"))
    }
    @Test fun buildBodyDoesNotThrowOnLongPrompt() {
        val long = "x".repeat(4100)
        val body = AiRealClient.buildBody(long, 64)
        // buildBody 只做转义，不截断；超长由 AiHttp.validate 在 send 前拒绝
        assertTrue(body.contains(long))
    }
    @Test fun validateRejectsLongPrompt() {
        val req = AiHttp.Request("https://example.com/ai", "x".repeat(4100), 64)
        assertEquals("prompt invalid", AiHttp.validate(req))
    }
}
