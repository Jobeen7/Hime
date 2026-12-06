// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** 第五遍修复：双拼提示导入链接走 OkHttp 且仅 HTTPS；皮肤/BDS 选择器有界读。 */
class Review5G5FetchTest {

    @Test
    fun fetchCappedBytes_httpFirstHop_rejected() {
        // P3-7：http 首跳直接拒，不发起任何请求（与方案下载手填 URL 的 HTTPS-only 同口径）。
        val e = assertThrows(IOException::class.java) {
            fetchCappedBytes("http://127.0.0.1:9/hints.json", 1024)
        }
        assertEquals("Only https:// URLs are accepted", e.message)
    }

    @Test
    fun fetchCappedBytes_bareHost_rejected() {
        val e = assertThrows(IOException::class.java) {
            fetchCappedBytes("example.invalid/hints.json", 1024)
        }
        assertEquals("Only https:// URLs are accepted", e.message)
    }

    @Test
    fun readCappedSkinBytes_overCap_throws() {
        // P2-1：皮肤/BDS 选择器读侧有界，超限即拒，不整读进内存。
        val stream = ByteArrayInputStream(ByteArray(100) { 1 })
        val e = assertThrows(IOException::class.java) {
            readCappedSkinBytes(stream, 10)
        }
        assertEquals("skin file too large", e.message)
    }

    @Test
    fun readCappedSkinBytes_withinCap_returnsBytes() {
        val bytes = ByteArray(10) { it.toByte() }
        assertArrayEquals(bytes, readCappedSkinBytes(ByteArrayInputStream(bytes), 10))
    }
}
