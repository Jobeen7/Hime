// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.SyncClipboardClient
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 剪贴板同步客户端收敛到共享 WebDAV 传输层后：认证头 / GET-PUT /
 * MKCOL+PUT 附件 / 附件下载 / 历史分页 / 连通性。服务端用 OkHttp
 * 拦截器伪造（本沙箱禁直连 TCP）。OneClip/ClipCascade 不走 WebDAV，
 * 不在本文件覆盖。
 */
class SyncClipboardClientTransportTest {

    // 本地拦截器伪造服务端：地址是明文 http，须显式放行（与设置页开关同口径）。
    private val config = ClipSyncServerConfig(
        serverAddress = "http://127.0.0.1",
        username = "user",
        password = "pass",
        allowPlaintext = true,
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

    private val itemJson =
        """{"id":"a","Type":"Text","Text":"hello","Hash":"h","HasData":false,"DataName":"","Size":5}"""

    @Test
    fun fetchCurrent_parsesItemAndRevision() = runBlocking {
        val seen = mutableListOf<Request>()
        val client = clientFor({ request ->
            responseFor(request, 200, itemJson)
                .newBuilder().header("ETag", "\"v9\"").build()
        }, seen)
        val result = client.fetchCurrent(null)
        assertEquals("hello", result.item?.text)
        assertEquals("etag:\"v9\"", result.revision)
        assertEquals(Credentials.basic("user", "pass"), seen[0].header("Authorization"))
        assertEquals("GET", seen[0].method)
    }

    @Test
    fun fetchCurrent_sendsIfNoneMatch() = runBlocking {
        val seen = mutableListOf<Request>()
        val client = clientFor({ request ->
            responseFor(request, 304)
                .newBuilder().header("ETag", "\"v9\"").build()
        }, seen)
        val result = client.fetchCurrent("etag:\"v8\"")
        assertNull(result.item)
        assertEquals("etag:\"v9\"", result.revision)
        assertEquals("\"v8\"", seen[0].header("If-None-Match"))
    }

    @Test
    fun fetchCurrent_non2xx_throws() = runBlocking {
        val client = clientFor({ request -> responseFor(request, 500) })
        try {
            client.fetchCurrent(null)
            fail("非 2xx 必须抛错")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("500"))
        }
    }

    @Test
    fun fetchCurrent_404_confirmedEmpty() = runBlocking {
        val client = clientFor({ request -> responseFor(request, 404) })
        val result = client.fetchCurrent(null)
        assertNull(result.item)
        assertNull(result.revision)
    }

    @Test
    fun putCurrent_sendsJsonWithAuth() = runBlocking {
        val seen = mutableListOf<Request>()
        val client = clientFor({ request -> responseFor(request, 200) }, seen)
        client.putCurrent(ClipSyncWire.SyncClipboardItem(id = "a", text = "hi"))
        assertEquals(1, seen.size)
        assertEquals("PUT", seen[0].method)
        assertEquals(Credentials.basic("user", "pass"), seen[0].header("Authorization"))
        assertTrue(seen[0].url.toString().endsWith("SyncClipboard.json"))
    }

    @Test
    fun putCurrent_non2xx_throws() = runBlocking {
        val client = clientFor({ request -> responseFor(request, 403) })
        try {
            client.putCurrent(ClipSyncWire.SyncClipboardItem(id = "a", text = "hi"))
            fail("非 2xx 必须抛错")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("403"))
        }
    }

    @Test
    fun uploadFile_mkcolsThenPuts() = runBlocking {
        val seen = mutableListOf<Request>()
        val client = clientFor({ request ->
            if (request.method == "MKCOL") responseFor(request, 405) else responseFor(request, 201)
        }, seen)
        val root = Files.createTempDirectory("clip-upload-").toFile()
        try {
            val file = File(root, "pic.png").apply { writeBytes(ByteArray(4) { 7 }) }
            client.uploadFile("pic.png", file, "image/png")
        } finally {
            root.deleteRecursively()
        }
        assertEquals(listOf("MKCOL", "PUT"), seen.map { it.method })
        assertTrue(seen.all { it.header("Authorization") == Credentials.basic("user", "pass") })
    }

    @Test
    fun downloadFile_writesBytesAndChecksSize() = runBlocking {
        val client = clientFor({ request ->
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body("bytes!".toResponseBody("application/octet-stream".toMediaType()))
                .build()
        })
        val root = Files.createTempDirectory("clip-download-").toFile()
        try {
            val dest = File(root, "pic.png")
            client.downloadFile("pic.png", dest, 6)
            assertEquals("bytes!", dest.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun downloadFile_sizeMismatch_throws() = runBlocking {
        val client = clientFor({ request ->
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body("bytes!".toResponseBody("application/octet-stream".toMediaType()))
                .build()
        })
        val root = Files.createTempDirectory("clip-download-").toFile()
        try {
            val dest = File(root, "pic.png")
            try {
                client.downloadFile("pic.png", dest, 5)
                fail("声明大小对不上必须抛错")
            } catch (e: IOException) {
                assertTrue(e.message!!.contains("size mismatch"))
            }
            assertFalse(dest.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun queryHistoryPage_404_returnsNull() = runBlocking {
        val client = clientFor({ request -> responseFor(request, 404) })
        assertNull(client.queryHistoryPage(1))
    }

    @Test
    fun queryHistoryPage_success_returnsRecords() = runBlocking {
        val client = clientFor({ request ->
            responseFor(
                request, 200,
                """[{"hash":"h","text":"hi","type":"Text","createTime":"","lastModified":"","version":1}]""",
            )
        })
        val records = client.queryHistoryPage(1)
        assertEquals(1, records?.size)
        assertEquals("hi", records?.first()?.text)
    }

    @Test
    fun testConnection_trueOn200_falseOn500() = runBlocking {
        val okClient = clientFor({ request -> responseFor(request, 200) })
        assertTrue(okClient.testConnection())
        val badClient = clientFor({ request -> responseFor(request, 500) })
        assertFalse(badClient.testConnection())
    }

    @Test
    fun plaintextHttp_rejectedBeforeAnyRequest_whenSwitchOff() = runBlocking {
        // 开关默认关：明文地址在规范化一步即拒绝，不发出任何请求。
        val plainConfig = ClipSyncServerConfig(
            serverAddress = "http://127.0.0.1",
            username = "user",
            password = "pass",
        )
        assertFalse(plainConfig.allowPlaintext)
        val seen = mutableListOf<Request>()
        val client = SyncClipboardClient(plainConfig, OkHttpClient.Builder().addInterceptor { chain ->
            seen += chain.request()
            responseFor(chain.request(), 200, itemJson)
        }.build())
        try {
            client.fetchCurrent(null)
            fail("明文地址且开关关闭时必须抛错")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Plaintext"))
        }
        assertTrue(seen.isEmpty())
        assertFalse(client.testConnection())
        assertTrue(seen.isEmpty())
    }

    @Test
    fun buildRevision_usesSha256First16() {
        val client = clientFor({ request -> responseFor(request, 200, itemJson) })
        val item = ClipSyncWire.SyncClipboardItem(id = "a", text = "hello", hash = "")
        val revision = client.buildRevision(item)
        assertTrue(revision.startsWith("hash:"))
        val token = revision.removePrefix("hash:")
        assertEquals(16, token.length)
        assertTrue(token.matches(Regex("[0-9a-f]{16}")))
        // SHA-256("hello") 前 16 字符，与旧 32 位 FNV-1a（8 字符）不同口径。
        assertEquals("2cf24dba5fb0a30e", token)
        assertEquals(revision, client.buildRevision(item))
        assertTrue(client.buildRevision(item.copy(text = "world")) != revision)
    }
}
