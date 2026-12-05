// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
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
import org.junit.Test

/**
 * B-M5（大小双关卡）／B-L10（总时长上限）。B-M4 的互斥需联网与 Context，主机单测不覆盖。
 * 大小双关卡与登记 SHA 校验现由唯一下载实现 ResumableDownload 承担，
 * 本文件经 downloadApkTo 注入伪造服务端覆盖（整包下载、SHA 校验、
 * 大小失配、断点续传）；旧 sizeCheckPassed 纯函数已随重复实现删除。
 */
class AppUpdateManagerTest {

    private val content = "firstsecond".toByteArray()
    private val sha256 = MessageDigest.getInstance("SHA-256").digest(content)
        .joinToString("") { "%02x".format(it) }

    private suspend fun runWithTempDir(block: suspend (File) -> Unit) {
        val root = Files.createTempDirectory("apk-resume-test-").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    /** 支持 Range/ETag/If-Range 的伪造服务端；[seenRanges] 记下每次请求的 Range 头。 */
    private fun rangeClient(seenRanges: MutableList<String?> = mutableListOf()): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val range = request.header("Range")
            val ifRange = request.header("If-Range")
            seenRanges += range
            if (range != null && ifRange == "\"v1\"") {
                val start = range.removePrefix("bytes=").removeSuffix("-").toLong()
                if (start >= content.size) {
                    Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                        .code(416).message("Range Not Satisfiable")
                        .body(ByteArray(0).toResponseBody()).build()
                } else {
                    val slice = content.copyOfRange(start.toInt(), content.size)
                    Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                        .code(206).message("Partial Content")
                        .header(
                            "Content-Range",
                            "bytes $start-${content.size - 1}/${content.size}",
                        )
                        .header("ETag", "\"v1\"")
                        .body(slice.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                }
            } else {
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").header("ETag", "\"v1\"")
                    .body(content.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
        }.build()

    /** 恒回固定状态码的伪造服务端。 */
    private fun statusClient(code: Int): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("status $code")
                .body(ByteArray(0).toResponseBody()).build()
        }.build()

    @Test
    fun downloadApkTo_freshDownloadVerifiesSha() = runBlocking {
        runWithTempDir { root ->
            val target = File(root, "hime-update.apk")
            val file = AppUpdateManager.downloadApkTo(
                target, "https://example.invalid/hime.apk",
                content.size.toLong(), sha256, client = rangeClient(),
            )
            assertEquals(target, file)
            assertEquals("firstsecond", target.readText())
        }
    }

    @Test
    fun downloadApkTo_resumesFromPartial() = runBlocking {
        runWithTempDir { root ->
            val target = File(root, "hime-update.apk")
            val seenRanges = mutableListOf<String?>()
            val files = ResumableDownload.ResumableFiles(
                root, "${ResumableDownload.stableIdFor(target)}.resume",
            )
            files.prepare()
            files.part.writeText("first")
            files.write(ResumeCheckpoint(etag = "\"v1\"", total = 11))
            val file = AppUpdateManager.downloadApkTo(
                target, "https://example.invalid/hime.apk",
                content.size.toLong(), sha256, client = rangeClient(seenRanges),
            )
            assertEquals(target, file)
            assertEquals("firstsecond", target.readText())
            assertEquals(listOf("bytes=5-"), seenRanges)
        }
    }

    @Test
    fun downloadApkTo_shaMismatch_returnsNull() = runBlocking {
        runWithTempDir { root ->
            val target = File(root, "hime-update.apk")
            val file = AppUpdateManager.downloadApkTo(
                target, "https://example.invalid/hime.apk",
                content.size.toLong(), "0".repeat(64), client = rangeClient(),
            )
            assertNull(file)
            assertFalse(target.exists())
        }
    }

    @Test
    fun downloadApkTo_sizeMismatch_returnsNull() = runBlocking {
        runWithTempDir { root ->
            // 服务端实收 11 字节、资产登记 12 字节：双关卡任一对不上即拒。
            val target = File(root, "hime-update.apk")
            val file = AppUpdateManager.downloadApkTo(
                target, "https://example.invalid/hime.apk",
                content.size.toLong() + 1, sha256, client = rangeClient(),
            )
            assertNull(file)
            assertFalse(target.exists())
        }
    }

    @Test
    fun downloadApkTo_missingExpectedSize_returnsNull() = runBlocking {
        runWithTempDir { root ->
            // P2-3：登记大小缺失即拒应用内下载，不再只靠 Content-Length 放行。
            val target = File(root, "hime-update.apk")
            val file = AppUpdateManager.downloadApkTo(
                target, "https://example.invalid/hime.apk",
                0L, sha256, client = rangeClient(),
            )
            assertNull(file)
            assertFalse(target.exists())
        }
    }

    @Test
    fun downloadApkTo_missingExpectedSha_returnsNull() = runBlocking {
        runWithTempDir { root ->
            // P2-3：登记摘要缺失即拒应用内下载。
            val target = File(root, "hime-update.apk")
            val file = AppUpdateManager.downloadApkTo(
                target, "https://example.invalid/hime.apk",
                content.size.toLong(), "", client = rangeClient(),
            )
            assertNull(file)
            assertFalse(target.exists())
        }
    }

    @Test
    fun downloadApkTo_malformedSha_returnsNull() = runBlocking {
        runWithTempDir { root ->
            val target = File(root, "hime-update.apk")
            val file = AppUpdateManager.downloadApkTo(
                target, "https://example.invalid/hime.apk",
                content.size.toLong(), "not-a-sha256", client = rangeClient(),
            )
            assertNull(file)
            assertFalse(target.exists())
        }
    }

    @Test
    fun downloadApkTo_httpFailure_returnsNull() = runBlocking {
        runWithTempDir { root ->
            val target = File(root, "hime-update.apk")
            val file = AppUpdateManager.downloadApkTo(
                target, "https://example.invalid/hime.apk",
                content.size.toLong(), sha256, client = statusClient(404),
            )
            assertNull(file)
            assertFalse(target.exists())
        }
    }

    @Test
    fun cancelBeforeCallAssignmentCancelsImmediately() {
        // 取消发生在 onCall 赋值前：登记时须立即取消，不让下载跑完。
        AppUpdateManager.cancelDownload()
        val call = OkHttpClient().newCall(
            Request.Builder().url("http://127.0.0.1/x").build(),
        )
        try {
            AppUpdateManager.trackDownloadCall(call)
            assertTrue(call.isCanceled())
        } finally {
            AppUpdateManager.resetCancelStateForTest()
        }
    }

    @Test
    fun trackCallWithoutCancelDoesNotCancel() {
        val call = OkHttpClient().newCall(
            Request.Builder().url("http://127.0.0.1/x").build(),
        )
        try {
            AppUpdateManager.trackDownloadCall(call)
            assertFalse(call.isCanceled())
        } finally {
            AppUpdateManager.resetCancelStateForTest()
        }
    }

    @Test
    fun callTimeout_isBounded() {
        // B-L10：APK 下载 client 须有总时长上限（30 分钟）
        assertEquals(30L * 60 * 1000, AppUpdateManager.clientCallTimeoutMs)
    }
}
