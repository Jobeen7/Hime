// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalEngineUtf8Test {

    @Test fun emptyRoundtrip() {
        val framed = ExternalEngine.encode("")
        assertEquals(4, framed.size)
        assertEquals("", ExternalEngine.decode(framed))
    }

    @Test fun exactlyAtLimit() {
        // ASCII 1 字节，8192 刚好
        val s = "a".repeat(8192)
        val framed = ExternalEngine.encode(s)
        assertEquals(8192 + 4, framed.size)
        assertEquals(s, ExternalEngine.decode(framed))
    }

    @Test fun asciiOverLimitTruncatesToLimit() {
        val s = "a".repeat(8192 + 10)
        val framed = ExternalEngine.encode(s)
        val decoded = ExternalEngine.decode(framed)
        assertEquals("a".repeat(8192), decoded)
        assertEquals(8192 + 4, framed.size)
    }

    @Test fun hanziCutInHalfBacksToBoundary() {
        // 汉字各 3 字节，8192 不是 3 的倍数，直接截断会切半个汉字
        val s = "你".repeat(4000) // 12000 字节
        val framed = ExternalEngine.encode(s)
        val len = ((framed[0].toInt() and 0xFF) shl 24) or
            ((framed[1].toInt() and 0xFF) shl 16) or
            ((framed[2].toInt() and 0xFF) shl 8) or
            (framed[3].toInt() and 0xFF)
        // 8191 = 2730*3 + 1，截断后应回退到 2730 个汉字 = 8190 字节
        assertEquals(2730 * 3, len)
        val decoded = ExternalEngine.decode(framed)
        assertEquals("你".repeat(2730), decoded)
        assertFalse(decoded.contains("\uFFFD"))
        assertEquals(2730 * 3 + 4, framed.size)
    }

    @Test fun fourByteEmojiCutBacksToBoundary() {
        // 每个 emoji 4 字节，8192 是 4 倍数时不切；构造 3 字节 ASCII 前缀使剩余位切 emoji 中间
        val prefix = "a".repeat(8191)
        val suffix = "\uD83D\uDE00".repeat(10) // 😀 每个占 4 字节 UTF-8
        val s = prefix + suffix
        val framed = ExternalEngine.encode(s)
        val decoded = ExternalEngine.decode(framed)
        assertEquals(prefix, decoded)
        assertFalse(decoded.contains("\uFFFD"))
    }

    @Test fun multilangRouteMixedCharacterizes() {
        // 多数决口径：占多者胜；平局优先 ko > ja > zh > en
        assertEquals("kana", MultilangEngine.route("你好こんにちは")) // kana 5 > cjk 2
        assertEquals("hangul", MultilangEngine.route("안녕你好")) // hangul 2 = cjk 2，平局判 ko
        // hangul 2 < cjk 3，汉字占多
        assertEquals("pinyin", MultilangEngine.route("안녕你好呀"))
        // hangul 1 与 kana 1：平局判 ko
        assertEquals("hangul", MultilangEngine.route("안こん"))
        // 纯 latin、CJK 平局时判汉字
        assertEquals("pinyin", MultilangEngine.route("hi你好"))
        // B2 回归：一假名不再一稿改道，汉字占多仍判 zh
        assertEquals("pinyin", MultilangEngine.route("你好你好こ"))
    }

    @Test fun registerLimitCharacterizes() {
        assertFalse(MultilangEngine.register("", "x"))
        assertFalse(MultilangEngine.register("ab", ""))
        val start = MultilangEngine.registered().size
        // 填到上限 32，之后新语言返回 false
        var idx = 0
        while (MultilangEngine.registered().size < 32) {
            assertTrue(MultilangEngine.register("testlang$idx", "engine$idx"))
            idx++
        }
        assertEquals(32, MultilangEngine.registered().size)
        // 刻画现状：已满时一律返回 false，且不覆盖已有键
        assertFalse(MultilangEngine.register("anotherlang", "engine"))
        assertFalse(MultilangEngine.register("zh", "changed"))
        assertEquals("pinyin", MultilangEngine.registered()["zh"])
        assertTrue(start <= 32)
    }
}
