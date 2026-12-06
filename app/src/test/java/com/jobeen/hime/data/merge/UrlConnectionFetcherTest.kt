// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.net.HttpClientFactory
import java.io.ByteArrayInputStream
import java.io.InputStream
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.BufferedSource
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S1：[UrlConnectionFetcher] 的重定向拒绝与流式限长读取。
 *
 * 不用真 socket（本沙箱出口代理会拦截 127.0.0.1 的 HttpServer，见
 * ResumableDownloadTest）：向客户端注入应用拦截器伪造服务端——应用
 * 拦截器短路在 RetryAndFollowUpInterceptor 之前，根本不开 socket，
 * 全程离线（不依赖出口代理 TLS）；网络拦截器在 OkHttp 5 下必须恰好
 * 调用一次 proceed()，不能短路返回伪造响应，故不能用。重定向拒绝
 * 走 fetcher 自身的 3xx 检查 + noRedirects 客户端。
 */
class UrlConnectionFetcherTest {

    /** 可配响应码／响应体／声明长度的响应体，并记录读过的字节数。 */
    private class FakeBody(
        private val bytes: ByteArray,
        private val declaredLength: Long,
    ) : ResponseBody() {
        var bytesRead = 0L
            private set

        override fun contentType() = "text/plain".toMediaType()
        override fun contentLength(): Long = declaredLength
        override fun source(): BufferedSource {
            val counting = object : InputStream() {
                private val delegate = ByteArrayInputStream(bytes)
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
            return counting.source().buffer()
        }
    }

    private class FakeServer(
        private val code: Int,
        private val body: ByteArray,
        private val declaredLength: Long,
    ) {
        var requests = 0
            private set
        var lastAuth: String? = null
            private set
        lateinit var lastBody: FakeBody

        fun client(): OkHttpClient = HttpClientFactory.noRedirects().addInterceptor { chain ->
            val request = chain.request()
            requests++
            lastAuth = request.header("Authorization")
            lastBody = FakeBody(body, declaredLength)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message("status $code")
                .apply {
                    if (code in 300..399) header("Location", "https://api.example.com/other")
                }
                .body(lastBody).build()
        }.build()
    }

    private fun fetcherFor(
        code: Int,
        body: ByteArray,
        /** null＝按 toResponseBody 口径（声明长度＝实际长度）；-1＝长度未知，走流式限长。 */
        declaredLength: Long? = null,
    ): Pair<UrlConnectionFetcher, FakeServer> {
        val server = FakeServer(code, body, declaredLength ?: body.size.toLong())
        return UrlConnectionFetcher(server.client()) to server
    }

    @Test
    fun get_ok_returnsBody_andSendsAuth() {
        val (fetcher, server) = fetcherFor(200, "hello".toByteArray())
        val body = fetcher.get("https://api.example.com/x", "Bearer tok")
        assertEquals("hello", body)
        assertEquals(1, server.requests)
        assertEquals("Bearer tok", server.lastAuth)
    }

    @Test
    fun get_redirect_isRejected_withoutFollowing() {
        val (fetcher, server) = fetcherFor(302, ByteArray(200 * 1024) { 'x'.code.toByte() })
        val error = assertThrows(IllegalStateException::class.java) {
            fetcher.get("https://api.example.com/x", null)
        }
        assertEquals("redirect not followed", error.message)
        // 只发了一次请求、一个字节都没读：没有跟随重定向，也没有读响应体。
        assertEquals(1, server.requests)
        assertEquals(0L, server.lastBody.bytesRead)
    }

    @Test
    fun get_overLimitBody_stopsEarly_andFails() {
        val (fetcher, server) = fetcherFor(
            200,
            ByteArray(200 * 1024) { 'y'.code.toByte() },
            declaredLength = -1,
        )
        val error = assertThrows(IllegalStateException::class.java) {
            fetcher.get("https://api.example.com/x", null)
        }
        assertEquals("response too large", error.message)
        // 流式即停：读过的字节不超过上限 + 一个 8 KiB 块，远小于 200 KiB 全量。
        assertTrue(server.lastBody.bytesRead <= JsToolbarRuntime.MAX_RESPONSE_BYTES + 8 * 1024L)
    }

    @Test
    fun get_exactLimitBody_ok() {
        val body = ByteArray(JsToolbarRuntime.MAX_RESPONSE_BYTES) { 'z'.code.toByte() }
        val (fetcher, _) = fetcherFor(200, body)
        val result = fetcher.get("https://api.example.com/x", null)
        assertEquals(JsToolbarRuntime.MAX_RESPONSE_BYTES, result.toByteArray(Charsets.UTF_8).size)
    }

    @Test
    fun get_declaredContentLengthOverLimit_failsWithoutReading() {
        val (fetcher, server) = fetcherFor(
            200,
            "small".toByteArray(),
            declaredLength = JsToolbarRuntime.MAX_RESPONSE_BYTES + 1L,
        )
        val error = assertThrows(IllegalStateException::class.java) {
            fetcher.get("https://api.example.com/x", null)
        }
        assertEquals("response too large", error.message)
        assertEquals(0L, server.lastBody.bytesRead)
    }

    @Test
    fun get_nonOk_isFailed() {
        val (fetcher, _) = fetcherFor(404, ByteArray(0))
        val error = assertThrows(IllegalStateException::class.java) {
            fetcher.get("https://api.example.com/x", null)
        }
        assertEquals("http 404", error.message)
    }
}
