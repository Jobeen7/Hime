// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * D1 共享 downloadToFile：六处薄封装的共核。成功落盘＋清暂存、
 * HTTP 失败带码上抛、落盘回调拒收返回 false、无父目录返回 false、
 * 自定义头与 onCall 透传。服务端用 OkHttp 拦截器伪造（本沙箱禁直连
 * TCP，127.0.0.1 的 HttpServer 会被出口代理拦截，不可用真 socket）。
 */
class DownloadToFileTest {

    private val content = "firstsecond".toByteArray()

    private suspend fun runWithTempDir(block: suspend (File) -> Unit) {
        val root = Files.createTempDirectory("download-to-file-test-").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    /** 恒回 200 整包的伪造服务端；[seenHeaders] 记下每次请求收到的自定义头。 */
    private fun okClient(seenHeaders: MutableList<String?> = mutableListOf()): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            seenHeaders += request.header("X-Test-Header")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("ETag", "\"v1\"")
                .body(content.toResponseBody("application/octet-stream".toMediaType()))
                .build()
        }.build()

    /** 恒回固定状态码的伪造服务端。 */
    private fun statusClient(code: Int): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("status $code")
                .body(ByteArray(0).toResponseBody()).build()
        }.build()

    @Test
    fun download_successLandsTargetAndClearsStaging() = runBlocking {
        runWithTempDir { root ->
            val target = File(root, "pack.zip")
            var lastProgress = -1L to -1L
            val ok = DownloadToFile.download(
                okClient(),
                "https://example.invalid/pack.zip",
                target,
                onProgress = { bytes, total -> lastProgress = bytes to total },
            )
            assertTrue(ok)
            assertEquals(content.decodeToString(), target.readText())
            assertFalse(root.listFiles().orEmpty().any { it.name.endsWith(".resume") })
            assertEquals(content.size.toLong(), lastProgress.first)
        }
    }

    @Test
    fun download_httpFailureThrowsWithCode() = runBlocking {
        runWithTempDir { root ->
            val target = File(root, "pack.zip")
            try {
                DownloadToFile.download(
                    statusClient(404),
                    "https://example.invalid/pack.zip",
                    target,
                )
                fail("expected DownloadHttpException")
            } catch (e: DownloadHttpException) {
                assertEquals(404, e.code)
            }
            assertFalse(target.exists())
        }
    }

    @Test
    fun download_finalizeRefusedReturnsFalseAndKeepsTargetAbsent() = runBlocking {
        runWithTempDir { root ->
            val target = File(root, "pack.zip")
            val ok = DownloadToFile.download(
                okClient(),
                "https://example.invalid/pack.zip",
                target,
                finalize = { _, _ -> false },
            )
            assertFalse(ok)
            assertFalse(target.exists())
        }
    }

    @Test
    fun download_noParentReturnsFalse() = runBlocking {
        val ok = DownloadToFile.download(
            okClient(),
            "https://example.invalid/pack.zip",
            File("lonely.zip"),
        )
        assertFalse(ok)
    }

    @Test
    fun download_headersAndOnCallPassThrough() = runBlocking {
        runWithTempDir { root ->
            val seenHeaders = mutableListOf<String?>()
            var callSeen = false
            val target = File(root, "pack.zip")
            val ok = DownloadToFile.download(
                okClient(seenHeaders),
                "https://example.invalid/pack.zip",
                target,
                headers = listOf("X-Test-Header" to "v1"),
                onCall = { callSeen = true },
            )
            assertTrue(ok)
            assertEquals(listOf("v1"), seenHeaders)
            assertTrue(callSeen)
        }
    }
}
