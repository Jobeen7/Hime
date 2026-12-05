// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.net

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * WebDAV 传输层：认证头 / 错误映射（状态码＋截断正文）/ MKCOL 静默 /
 * PUT 文件。服务端用 OkHttp 拦截器伪造（本沙箱禁直连 TCP）。
 */
class WebDavTransportTest {

    private fun responseFor(request: Request, code: Int, body: String = ""): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(code).message("status $code")
            .body(body.toResponseBody("text/plain; charset=utf-8".toMediaType()))
            .build()

    private fun transportFor(
        handler: (Request) -> Response,
        seen: MutableList<Request> = mutableListOf(),
    ): WebDavTransport {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            seen += chain.request()
            handler(chain.request())
        }.build()
        return WebDavTransport(client) { "Basic dXNlcjpwYXNz" }
    }

    @Test
    fun request_addsAuthorizationHeader() {
        val seen = mutableListOf<Request>()
        val transport = transportFor({ request -> responseFor(request, 200) }, seen)
        transport.execute(transport.request("http://127.0.0.1/dav/").get().build()).close()
        assertEquals(1, seen.size)
        assertEquals("Basic dXNlcjpwYXNz", seen[0].header("Authorization"))
    }

    @Test
    fun requireSuccess_passesThrough2xx() {
        val transport = transportFor({ request -> responseFor(request, 200, "ok") })
        val request = transport.request("http://127.0.0.1/dav/").get().build()
        transport.execute(request).use { response ->
            assertEquals(response, transport.requireSuccess(response, "下载"))
        }
    }

    @Test
    fun requireSuccess_throwsWithCodeAndBodyDetail() {
        val transport = transportFor({ request -> responseFor(request, 403, "no permission here") })
        val request = transport.request("http://127.0.0.1/dav/").get().build()
        transport.execute(request).use { response ->
            try {
                transport.requireSuccess(response, "下载")
                fail("非 2xx 必须抛错")
            } catch (e: WebDavHttpException) {
                assertEquals(403, e.httpCode)
                assertTrue(e.message!!.contains("HTTP 403"))
                assertTrue(e.message!!.contains("no permission here"))
            }
        }
    }

    @Test
    fun errorDetail_truncatesLongBody() {
        val transport = transportFor({ request -> responseFor(request, 500, "x".repeat(1000)) })
        val request = transport.request("http://127.0.0.1/dav/").get().build()
        transport.execute(request).use { response ->
            assertEquals(400, transport.errorDetail(response).length)
        }
    }

    @Test
    fun mkcolQuiet_accepts2xxAnd405_rejectsOthers() {
        val okTransport = transportFor({ request -> responseFor(request, 201) })
        assertTrue(okTransport.mkcolQuiet("http://127.0.0.1/dav/new-dir"))
        val existsTransport = transportFor({ request -> responseFor(request, 405) })
        assertTrue(existsTransport.mkcolQuiet("http://127.0.0.1/dav/new-dir"))
        val deniedTransport = transportFor({ request -> responseFor(request, 403) })
        assertFalse(deniedTransport.mkcolQuiet("http://127.0.0.1/dav/new-dir"))
    }

    @Test
    fun mkcolQuiet_returnsFalseOnTransportError() {
        val client = OkHttpClient.Builder().addInterceptor {
            throw IOException("boom")
        }.build()
        val transport = WebDavTransport(client) { "Basic dXNlcjpwYXNz" }
        assertFalse(transport.mkcolQuiet("http://127.0.0.1/dav/new-dir"))
    }

    @Test
    fun putFile_sendsPutWithAuth() {
        val seen = mutableListOf<Request>()
        val transport = transportFor({ request -> responseFor(request, 201) }, seen)
        val root = Files.createTempDirectory("webdav-put-").toFile()
        try {
            val file = File(root, "a.txt").apply { writeText("hello") }
            transport.putFile("http://127.0.0.1/dav/a.txt", file, "text/plain".toMediaType())
        } finally {
            root.deleteRecursively()
        }
        assertEquals(1, seen.size)
        assertEquals("PUT", seen[0].method)
        assertEquals("Basic dXNlcjpwYXNz", seen[0].header("Authorization"))
    }

    @Test
    fun redactUrlUserInfo_stripsCredentialsKeepsHostAndPath() {
        assertEquals(
            "https://host.example/dav/a.txt",
            redactUrlUserInfo("https://user:s3cret@host.example/dav/a.txt"),
        )
        assertEquals(
            "http://127.0.0.1:8080/dav/",
            redactUrlUserInfo("http://127.0.0.1:8080/dav/"),
        )
        assertEquals("/dav/a.txt", redactUrlUserInfo("/dav/a.txt"))
    }

    @Test
    fun putFile_failureMessage_redactsUrlCredentials() {
        // P2-F：异常文案里的 URL 脱敏，口令不得进异常／日志。
        val transport = transportFor({ request -> responseFor(request, 409, "parent missing") })
        val root = Files.createTempDirectory("webdav-put-").toFile()
        try {
            val file = File(root, "a.txt").apply { writeText("hello") }
            try {
                transport.putFile("http://user:s3cret@127.0.0.1/dav/a.txt", file, "text/plain".toMediaType())
                fail("PUT 失败必须抛错")
            } catch (e: WebDavHttpException) {
                assertEquals(409, e.httpCode)
                assertTrue(e.message!!.contains("http://127.0.0.1/dav/a.txt"))
                assertFalse(e.message!!.contains("s3cret"))
                assertFalse(e.message!!.contains("user@"))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun putFile_throwsWithCodeOnFailure() {
        val transport = transportFor({ request -> responseFor(request, 409, "parent missing") })
        val root = Files.createTempDirectory("webdav-put-").toFile()
        try {
            val file = File(root, "a.txt").apply { writeText("hello") }
            try {
                transport.putFile("http://127.0.0.1/dav/a.txt", file, "text/plain".toMediaType())
                fail("PUT 失败必须抛错")
            } catch (e: WebDavHttpException) {
                assertEquals(409, e.httpCode)
                assertTrue(e.message!!.contains("parent missing"))
                assertTrue(e.message!!.contains("http://127.0.0.1/dav/a.txt"))
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
