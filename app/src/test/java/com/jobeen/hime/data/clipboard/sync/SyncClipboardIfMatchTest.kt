// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.SyncClipboardClient
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * P2-4：推送 If-Match——带 ETag 发、合成 revision 不发、412 抛
 * [SyncClipboardClient.PreconditionFailedException]（其余非 2xx 仍是
 * 普通 IOException）。服务端用 OkHttp 拦截器伪造（本沙箱禁直连 TCP）。
 */
class SyncClipboardIfMatchTest {

    private val config = ClipSyncServerConfig(
        // 必须用 https：明文 http:// 须显式 opt-in 才会放行（主线明文开关，
        // 默认禁），本测试只验 If-Match、不测明文，拦截器伪造服务端与
        // scheme 无关。
        serverAddress = "https://127.0.0.1",
        username = "user",
        password = "pass",
    )

    private fun responseFor(request: Request, code: Int, body: String = ""): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(code).message("status $code")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()

    private fun clientFor(
        handler: (Request) -> Response,
        seen: MutableList<Request> = mutableListOf(),
    ): SyncClipboardClient {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            seen += chain.request()
            handler(chain.request())
        }.build()
        return SyncClipboardClient(config, client)
    }

    private fun item() = ClipSyncWire.SyncClipboardItem(id = "a", text = "hi")

    @Test
    fun putCurrent_sendsIfMatchFromEtagRevision() = runBlocking {
        val seen = mutableListOf<Request>()
        val client = clientFor({ request -> responseFor(request, 200) }, seen)
        client.putCurrent(item(), "etag:\"v9\"")
        assertEquals("\"v9\"", seen[0].header("If-Match"))
    }

    @Test
    fun putCurrent_skipsIfMatchForSyntheticRevision() = runBlocking {
        val seen = mutableListOf<Request>()
        val client = clientFor({ request -> responseFor(request, 200) }, seen)
        client.putCurrent(item(), "hash:deadbeef")
        assertNull(seen[0].header("If-Match"))
        client.putCurrent(item(), null)
        assertNull(seen[1].header("If-Match"))
    }

    @Test
    fun putCurrent_412_throwsPreconditionFailed() = runBlocking {
        val client = clientFor({ request -> responseFor(request, 412) })
        try {
            client.putCurrent(item(), "etag:\"v9\"")
            fail("412 必须抛 PreconditionFailedException")
        } catch (e: SyncClipboardClient.PreconditionFailedException) {
            assertTrue(e.message!!.contains("412"))
        }
    }

    @Test
    fun putCurrent_otherNon2xx_stillPlainIOException() = runBlocking {
        val client = clientFor({ request -> responseFor(request, 403) })
        try {
            client.putCurrent(item(), "etag:\"v9\"")
            fail("非 2xx 必须抛错")
        } catch (e: IOException) {
            assertTrue(e !is SyncClipboardClient.PreconditionFailedException)
            assertTrue(e.message!!.contains("403"))
        }
    }
}
