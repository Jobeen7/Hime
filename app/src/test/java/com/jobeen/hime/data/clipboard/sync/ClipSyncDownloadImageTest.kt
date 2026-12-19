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
import org.junit.Assert.assertTrue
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
    fun downloadImageToFile_pathTraversalName_fetchesBasenameOnly() = runBlocking {
        val dest = File.createTempFile("recv-", ".tmp")
        try {
            assertTrue(client().downloadImageToFile("../../etc/passwd", dest))
            assertEquals("img", dest.readText(Charsets.UTF_8))
            assertEquals("/api/image/passwd", lastPath)
        } finally {
            dest.delete()
        }
    }

    @Test
    fun downloadImageToFile_queryAndFragmentChars_areEncodedNotInjected() = runBlocking {
        val dest = File.createTempFile("recv-", ".tmp")
        try {
            assertTrue(client().downloadImageToFile("a b?x=1#frag", dest))
            // `?`/`#` 必须编码（否则会注入 query/fragment）；`=` 是路径段合法字符，
            // OkHttp 按 RFC 3986 不编码，仍在路径段内，不构成注入。
            assertEquals("/api/image/a%20b%3Fx=1%23frag", lastPath)
            assertNull(lastQuery)
            assertNull(lastFragment)
        } finally {
            dest.delete()
        }
    }

    @Test
    fun downloadImageToFile_dotDotName_rejected() {
        val dest = File.createTempFile("recv-", ".tmp")
        val e = try {
            assertThrows(IOException::class.java) {
                runBlocking { client().downloadImageToFile("..", dest) }
            }
        } finally {
            dest.delete()
        }
        assertEquals("OneClip image name invalid", e.message)
    }

    @Test
    fun downloadImageToFile_plainName_unchanged() = runBlocking {
        val dest = File.createTempFile("recv-", ".tmp")
        try {
            assertTrue(client().downloadImageToFile("photo.png", dest))
            assertEquals("/api/image/photo.png", lastPath)
        } finally {
            dest.delete()
        }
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
