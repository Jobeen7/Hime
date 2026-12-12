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

}
