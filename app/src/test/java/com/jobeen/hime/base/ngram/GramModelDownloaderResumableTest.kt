// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.ngram

import com.jobeen.hime.base.update.ResumableDownload
import com.jobeen.hime.base.update.ResumeCheckpoint
import com.jobeen.hime.testsupport.runWithTempDirSuspend
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语法模型下载收敛到 ResumableDownload 后：断点续传 / 完成 SHA /
 * 镜像 fallback / 非法摘要拒收。服务端用 OkHttp 拦截器伪造（与
 * ResumableDownloadTest 同款，本沙箱禁直连 TCP）。失败提示走
 * runCatching 包住的 toast，主机单测上无 Application 也不崩。
 */
class GramModelDownloaderResumableTest {

    private val content = "firstsecond".toByteArray()
    private val sha256 = MessageDigest.getInstance("SHA-256").digest(content)
        .joinToString("") { "%02x".format(it) }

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

    /** 主 URL 回 500、镜像回 200：按 host 分流。 */
    private fun mirrorClient(): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.url.host == "gh-proxy.com") {
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").header("ETag", "\"v1\"")
                    .body(content.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            } else {
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(500).message("Server Error")
                    .body(ByteArray(0).toResponseBody()).build()
            }
        }.build()

    private val primaryUrl =
        "https://gh-proxy.org/https://github.com/amzxyz/RIME-LMDG" +
            "/releases/download/LTS/zh.gram"

    @Test
    fun freshDownload_writesPartial() = runBlocking {
        runWithTempDirSuspend { root ->
            val partial = File(root, "zh.gram.gmdl.part")
            val ok = GramModelDownloader.downloadFileWithMirror(
                primaryUrl, partial, sha256, { _, _ -> }, rangeClient(),
            )
            assertTrue(ok)
            assertEquals("firstsecond", partial.readText())
        }
    }

    @Test
    fun resume_sendsRangeAndCompletes() = runBlocking {
        runWithTempDirSuspend { root ->
            val partial = File(root, "zh.gram.gmdl.part")
            val seenRanges = mutableListOf<String?>()
            val files = ResumableDownload.ResumableFiles(
                root, "${ResumableDownload.stableIdFor(partial)}.resume",
            )
            files.prepare()
            files.part.writeText("first")
            files.write(ResumeCheckpoint(etag = "\"v1\"", total = 11))
            val ok = GramModelDownloader.downloadFileWithMirror(
                "https://example.invalid/zh.gram",
                partial, sha256, { _, _ -> }, rangeClient(seenRanges),
            )
            assertTrue(ok)
            assertEquals("firstsecond", partial.readText())
            assertEquals(listOf("bytes=5-"), seenRanges)
        }
    }

    @Test
    fun shaMismatch_returnsFalseWithoutPartial() = runBlocking {
        runWithTempDirSuspend { root ->
            val partial = File(root, "zh.gram.gmdl.part")
            val ok = GramModelDownloader.downloadFileWithMirror(
                "https://example.invalid/zh.gram",
                partial, "0".repeat(64), { _, _ -> }, rangeClient(),
            )
            assertFalse(ok)
            assertFalse(partial.exists())
        }
    }

    @Test
    fun invalidSha_returnsFalse() = runBlocking {
        runWithTempDirSuspend { root ->
            val partial = File(root, "zh.gram.gmdl.part")
            val ok = GramModelDownloader.downloadFileWithMirror(
                "https://example.invalid/zh.gram",
                partial, "not-a-sha256", { _, _ -> }, rangeClient(),
            )
            assertFalse(ok)
            assertFalse(partial.exists())
        }
    }

    @Test
    fun httpFailure_returnsFalse() = runBlocking {
        runWithTempDirSuspend { root ->
            val partial = File(root, "zh.gram.gmdl.part")
            val ok = GramModelDownloader.downloadFileWithMirror(
                "https://example.invalid/zh.gram",
                partial, sha256, { _, _ -> }, statusClient(404),
            )
            assertFalse(ok)
            assertFalse(partial.exists())
        }
    }

    @Test
    fun registeredSizeMismatch_returnsFalse() = runBlocking {
        runWithTempDirSuspend { root ->
            // P2-1：清单登记大小与实收总量对不上即拒（第二锚）。
            val partial = File(root, "zh.gram.gmdl.part")
            val ok = GramModelDownloader.downloadFileWithMirror(
                "https://example.invalid/zh.gram",
                partial, sha256, { _, _ -> }, rangeClient(),
                expectedSize = content.size + 1L,
            )
            assertFalse(ok)
            assertFalse(partial.exists())
        }
    }

    @Test
    fun registeredSizeMatch_downloads() = runBlocking {
        runWithTempDirSuspend { root ->
            // P2-1：清单登记大小与实收一致即放行。
            val partial = File(root, "zh.gram.gmdl.part")
            val ok = GramModelDownloader.downloadFileWithMirror(
                "https://example.invalid/zh.gram",
                partial, sha256, { _, _ -> }, rangeClient(),
                expectedSize = content.size.toLong(),
            )
            assertTrue(ok)
            assertEquals("firstsecond", partial.readText())
        }
    }

    @Test
    fun stashPartialForResume_reusedWithoutRedownload() = runBlocking {
        runWithTempDirSuspend { root ->
            val partial = File(root, "zh.gram.gmdl.part")
            partial.writeBytes(content)
            // 改名失败后送回暂存：下次 downloadFile 直接复用，不再发请求。
            assertTrue(
                GramModelDownloader.stashPartialForResume(
                    partial, sha256, "https://example.invalid/zh.gram",
                ),
            )
            assertFalse(partial.exists())
            val noNetwork = OkHttpClient.Builder().addInterceptor {
                throw AssertionError("must not hit network when resume state is verified")
            }.build()
            val ok = GramModelDownloader.downloadFileWithMirror(
                "https://example.invalid/zh.gram",
                partial, sha256, { _, _ -> }, noNetwork,
            )
            assertTrue(ok)
            assertEquals("firstsecond", partial.readText())
        }
    }

    @Test
    fun stashPartialForResume_withoutExpectedSha_reusedBySourceBinding() = runBlocking {
        runWithTempDirSuspend { root ->
            val partial = File(root, "zh.gram.gmdl.part")
            partial.writeBytes(content)
            // 无期望摘要时自算摘要不作信任锚：靠检查点的来源绑定
            // （URL+资产名/大小）与下次下载同源才走快路径复用。
            assertTrue(
                GramModelDownloader.stashPartialForResume(
                    partial, "", "https://example.invalid/zh.gram",
                ),
            )
            assertFalse(partial.exists())
            val noNetwork = OkHttpClient.Builder().addInterceptor {
                throw AssertionError("must not hit network when resume state is verified")
            }.build()
            val ok = GramModelDownloader.downloadFileWithMirror(
                "https://example.invalid/zh.gram",
                partial, "", { _, _ -> }, noNetwork,
            )
            assertTrue(ok)
            assertEquals("firstsecond", partial.readText())
        }
    }

    @Test
    fun mirrorFallback_primaryFails_mirrorSucceeds() = runBlocking {
        runWithTempDirSuspend { root ->
            val partial = File(root, "zh.gram.gmdl.part")
            val ok = GramModelDownloader.downloadFileWithMirror(
                primaryUrl, partial, sha256, { _, _ -> }, mirrorClient(),
            )
            assertTrue(ok)
            assertEquals("firstsecond", partial.readText())
        }
    }
}
