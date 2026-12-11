// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.OneClipClient
import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.SyncClipboardClient
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * G1-P3-1：OneClip 图片下载不得把服务端 dataName 原样拼进 URL path。
 *
 * 拦截器伪造服务端（不开真 socket）：只断言发出的请求 URL，
 * 服务端字符串里的 `/`、`?`、`#` 不得改写路径／注入 query／fragment。
 */
class ClipSyncDownloadImageTest {

    private val config = ClipSyncServerConfig(
        serverAddress = "https://127.0.0.1",
        username = "user",
        password = "pass",
    )

    private var lastPath: String? = null
    private var lastQuery: String? = null
    private var lastFragment: String? = null

    private fun client() = OneClipClient(
        config,
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            lastPath = request.url.encodedPath
            lastQuery = request.url.query
            lastFragment = request.url.fragment
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("img".toResponseBody("image/png".toMediaType()))
                .build()
        }.build(),
    )

    @Test
    fun downloadImage_pathTraversalName_fetchesBasenameOnly() = runBlocking {
        val bytes = client().downloadImage("../../etc/passwd")
        assertEquals("img".toByteArray(Charsets.UTF_8).toList(), bytes?.toList())
        assertEquals("/api/image/passwd", lastPath)
    }

    @Test
    fun downloadImage_queryAndFragmentChars_areEncodedNotInjected() = runBlocking {
        client().downloadImage("a b?x=1#frag")
        // `?`/`#` 必须编码（否则会注入 query/fragment）；`=` 是路径段合法字符，
        // OkHttp 按 RFC 3986 不编码，仍在路径段内，不构成注入。
        assertEquals("/api/image/a%20b%3Fx=1%23frag", lastPath)
        assertNull(lastQuery)
        assertNull(lastFragment)
    }

    @Test
    fun downloadImage_dotDotName_rejected() {
        val e = assertThrows(IOException::class.java) {
            runBlocking { client().downloadImage("..") }
        }
        assertEquals("OneClip image name invalid", e.message)
    }

    @Test
    fun downloadImage_plainName_unchanged() = runBlocking {
        client().downloadImage("photo.png")
        assertEquals("/api/image/photo.png", lastPath)
    }

    @Test
    fun downloadFile_queryAndFragmentChars_areEncodedNotInjected() = runBlocking {
        val dest = File.createTempFile("recv-", ".tmp")
        try {
            val client = SyncClipboardClient(
                config,
                OkHttpClient.Builder().addInterceptor { chain ->
                    val request = chain.request()
                    lastPath = request.url.encodedPath
                    lastQuery = request.url.query
                    lastFragment = request.url.fragment
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("img".toResponseBody("image/png".toMediaType()))
                        .build()
                }.build(),
            )
            client.downloadFile("a b?x=1#frag", dest, 3)
            assertEquals("/file/a%20b%3Fx=1%23frag", lastPath)
            assertNull(lastQuery)
            assertNull(lastFragment)
        } finally {
            dest.delete()
        }
    }
}
