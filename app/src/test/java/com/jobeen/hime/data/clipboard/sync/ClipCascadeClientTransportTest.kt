// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.ClipCascadeClient
import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.MemoryCookieJar
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ClipCascade 登录／会话校验（P3-4）：服务端用 OkHttp 应用拦截器伪造
 * （本沙箱禁直连 TCP，无 MockWebServer 依赖）。
 * 伪造响应短路后 BridgeInterceptor 不跑，Cookie 存取由假服务端按
 * OkHttp 的口径代劳（Set-Cookie → jar.saveFromResponse）；login() 的
 * jar 校验逻辑本身仍走真实生产代码。
 */
class ClipCascadeClientTransportTest {

    private val config = ClipSyncServerConfig(
        backend = ClipSyncBackend.CLIP_CASCADE,
        serverAddress = "http://127.0.0.1",
        username = "user",
        password = "pass",
        // 本地拦截器伪造服务端：地址是明文 http，须显式放行（与设置页开关同口径）。
        allowPlaintext = true,
    )

    private fun responseFor(request: Request, code: Int, body: String = ""): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(code).message("status $code")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()

    private fun clientFor(handler: (Request) -> Response): ClipCascadeClient {
        val jar = MemoryCookieJar()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val response = handler(request)
            val cookies = response.headers("Set-Cookie")
                .mapNotNull { Cookie.parse(request.url, it) }
            if (cookies.isNotEmpty()) jar.saveFromResponse(request.url, cookies)
            response
        }.build()
        return ClipCascadeClient(config, client, jar)
    }

    @Test
    fun login_trueOnlyWhenSessionCookieSet() = runBlocking {
        val withCookie = clientFor({ request ->
            responseFor(request, 200).newBuilder()
                .header("Set-Cookie", "session=abc; Path=/; HttpOnly")
                .build()
        })
        assertTrue(withCookie.login())

        val withoutCookie = clientFor({ request -> responseFor(request, 200) })
        assertFalse(withoutCookie.login())

        val failed = clientFor({ request -> responseFor(request, 401) })
        assertFalse(failed.login())
    }

    @Test
    fun validateSession_decodeFailureIsFalse() = runBlocking {
        val garbage = clientFor({ request -> responseFor(request, 200, "not json") })
        assertFalse(garbage.validateSession())

        val invalid = clientFor({ request -> responseFor(request, 200, """{"valid":false}""") })
        assertFalse(invalid.validateSession())

        val valid = clientFor({ request -> responseFor(request, 200, """{"valid":true}""") })
        assertTrue(valid.validateSession())
    }
}
