// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.util

import com.jobeen.hime.data.merge.AiRealClient
import org.junit.Assert.assertEquals
import org.junit.Test

/** 第七遍 w7-g2 N7-P2-1：共享 JSON 转义按 RFC 8259 短式输出。 */
class JsonStringEscapeTest {

    @Test
    fun shortEscapes() {
        assertEquals("\\\"", JsonStringEscape.escape("\""))
        assertEquals("\\\\", JsonStringEscape.escape("\\"))
        assertEquals("a\\nb", JsonStringEscape.escape("a\nb"))
        assertEquals("\\r\\t", JsonStringEscape.escape("\r\t"))
        assertEquals("\\b\\f", JsonStringEscape.escape("\b\u000C"))
    }

    @Test
    fun controlCharsUseUnicodeEscape() {
        assertEquals("\\u0001", JsonStringEscape.escape("\u0001"))
        assertEquals("\\u000b", JsonStringEscape.escape("\u000B"))
        assertEquals("\\u001f", JsonStringEscape.escape("\u001F"))
    }

    @Test
    fun printableUnchanged() {
        assertEquals("", JsonStringEscape.escape(""))
        assertEquals("你好世界", JsonStringEscape.escape("你好世界"))
        assertEquals("😀", JsonStringEscape.escape("😀"))
        assertEquals("a/b", JsonStringEscape.escape("a/b"))
    }

    @Test
    fun quoteWraps() {
        assertEquals("\"a\\\"b\"", JsonStringEscape.quote("a\"b"))
    }

    @Test
    fun delegateMatchesShared() {
        // AiRealClient.jsonEscape 是公开薄委托（AiPayloadEscapeTest 钉住
        // 的既有 seam），输出须与共享版逐字节一致，含已统一的 \b/\f。
        val sample = "a\"b\\c\nd\re\tf\bg\u000Ch\u0001i"
        assertEquals(JsonStringEscape.escape(sample), AiRealClient.jsonEscape(sample))
    }
}
