// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.ByteArrayInputStream
import java.io.IOException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第五遍修复：双拼提示导入链接走 OkHttp 且仅 HTTPS；皮肤/BDS 选择器有界读。 */
class Review5G5FetchTest {

    /** 伪造服务端（不开真 socket）：/start 回 302 到给定 Location，其余回 200 "ok"。 */
    private fun redirectingClient(location: String?): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val builder = Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
            if (request.url.encodedPath == "/start") {
                builder.code(302).message("Found")
                    .apply { location?.let { header("Location", it) } }
                    .body("".toResponseBody(null))
            } else {
                builder.code(200).message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType()))
            }
            builder.build()
        }.build()

    @Test
    fun fetchCappedBytes_crossHostRedirect_rejected() {
        // G1-P3-2：重定向目标 host 与初始 host 不同即拒，不跟去第三方站。
        val e = assertThrows(IOException::class.java) {
            fetchCappedBytes(
                "https://a.example/start", 1024,
                redirectingClient("https://b.example/other"),
            )
        }
        assertTrue(e.message?.contains("cross-host") == true)
    }

    @Test
    fun fetchCappedBytes_sameHostRedirect_followed() {
        val bytes = fetchCappedBytes(
            "https://a.example/start", 1024,
            redirectingClient("https://a.example/other"),
        )
        assertEquals("ok", String(bytes, Charsets.UTF_8))
    }

    @Test
    fun fetchCappedBytes_relativeRedirect_sameHost_followed() {
        val bytes = fetchCappedBytes(
            "https://a.example/start", 1024,
            redirectingClient("/other"),
        )
        assertEquals("ok", String(bytes, Charsets.UTF_8))
    }

    @Test
    fun fetchCappedBytes_nonHttpRedirect_rejected() {
        // G1-P3-2：重定向目标只接受 http(s)，ftp/file 之类一律拒。
        val e = assertThrows(IOException::class.java) {
            fetchCappedBytes(
                "https://a.example/start", 1024,
                redirectingClient("ftp://a.example/other"),
            )
        }
        assertTrue(e.message?.contains("http(s)") == true)
    }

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
