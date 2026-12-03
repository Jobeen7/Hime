// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S1：[UrlConnectionFetcher] 的重定向拒绝与流式限长读取。
 *
 * 不用真 socket（本沙箱出口代理会拦截 127.0.0.1 的 HttpServer，见
 * ResumableDownloadTest）：向 fetcher 注入假 HttpURLConnection，
 * 直接覆盖改动点——instanceFollowRedirects=false、3xx 拒绝、
 * 超 64 KiB 即停、Content-Length 超限免读。
 */
class UrlConnectionFetcherTest {

    /** 可配响应码／响应体／声明长度的假连接，并记录读过的字节数。 */
    private class FakeConnection(
        url: URL,
        private val code: Int,
        body: ByteArray,
        private val declaredLength: Long = -1,
    ) : HttpURLConnection(url) {
        var bytesRead = 0L
            private set
        private val countingStream = object : InputStream() {
            private val delegate = ByteArrayInputStream(body)
            override fun read(): Int {
                val b = delegate.read()
                if (b >= 0) bytesRead++
                return b
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = delegate.read(b, off, len)
                if (n > 0) bytesRead += n
                return n
            }
        }

        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy(): Boolean = false
        override fun getResponseCode(): Int = code
        override fun getInputStream(): InputStream = countingStream
        override fun getContentLengthLong(): Long = declaredLength
    }

    private fun fetcherFor(
        code: Int,
        body: ByteArray,
        declaredLength: Long = -1,
        opened: MutableList<FakeConnection> = mutableListOf(),
    ): UrlConnectionFetcher = UrlConnectionFetcher { url ->
        FakeConnection(url, code, body, declaredLength).also { opened += it }
    }

    @Test
    fun get_ok_returnsBody_andDisablesRedirects() {
        val opened = mutableListOf<FakeConnection>()
        val fetcher = fetcherFor(HttpURLConnection.HTTP_OK, "hello".toByteArray(), opened = opened)
        val body = fetcher.get("https://api.example.com/x", "Bearer tok")
        assertEquals("hello", body)
        assertEquals(1, opened.size)
        assertFalse(opened[0].instanceFollowRedirects)
        assertEquals("Bearer tok", opened[0].getRequestProperty("Authorization"))
    }

    @Test
    fun get_redirect_isRejected_withoutFollowing() {
        val opened = mutableListOf<FakeConnection>()
        val fetcher = fetcherFor(
            HttpURLConnection.HTTP_MOVED_TEMP,
            ByteArray(200 * 1024) { 'x'.code.toByte() },
            opened = opened,
        )
        val error = assertThrows(IllegalStateException::class.java) {
            fetcher.get("https://api.example.com/x", null)
        }
        assertEquals("redirect not followed", error.message)
        // 只开了一次连接、一个字节都没读：没有跟随重定向，也没有读响应体。
        assertEquals(1, opened.size)
        assertEquals(0L, opened[0].bytesRead)
    }

    @Test
    fun get_overLimitBody_stopsEarly_andFails() {
        val opened = mutableListOf<FakeConnection>()
        val fetcher = fetcherFor(
            HttpURLConnection.HTTP_OK,
            ByteArray(200 * 1024) { 'y'.code.toByte() },
            opened = opened,
        )
        val error = assertThrows(IllegalStateException::class.java) {
            fetcher.get("https://api.example.com/x", null)
        }
        assertEquals("response too large", error.message)
        // 流式即停：读过的字节不超过上限 + 一个 8 KiB 块，远小于 200 KiB 全量。
        assertTrue(opened[0].bytesRead <= JsToolbarRuntime.MAX_RESPONSE_BYTES + 8 * 1024L)
    }

    @Test
    fun get_exactLimitBody_ok() {
        val body = ByteArray(JsToolbarRuntime.MAX_RESPONSE_BYTES) { 'z'.code.toByte() }
        val result = fetcherFor(HttpURLConnection.HTTP_OK, body).get("https://api.example.com/x", null)
        assertEquals(JsToolbarRuntime.MAX_RESPONSE_BYTES, result.toByteArray(Charsets.UTF_8).size)
    }

    @Test
    fun get_declaredContentLengthOverLimit_failsWithoutReading() {
        val opened = mutableListOf<FakeConnection>()
        val fetcher = fetcherFor(
            HttpURLConnection.HTTP_OK,
            "small".toByteArray(),
            declaredLength = JsToolbarRuntime.MAX_RESPONSE_BYTES + 1L,
            opened = opened,
        )
        val error = assertThrows(IllegalStateException::class.java) {
            fetcher.get("https://api.example.com/x", null)
        }
        assertEquals("response too large", error.message)
        assertEquals(0L, opened[0].bytesRead)
    }

    @Test
    fun get_nonOk_isFailed() {
        val error = assertThrows(IllegalStateException::class.java) {
            fetcherFor(HttpURLConnection.HTTP_NOT_FOUND, ByteArray(0))
                .get("https://api.example.com/x", null)
        }
        assertEquals("http 404", error.message)
    }
}
