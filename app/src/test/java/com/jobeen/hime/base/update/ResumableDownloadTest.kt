// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import java.io.File
import java.io.IOException
import java.nio.file.Files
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
import org.junit.Assert.fail
import org.junit.Test

/**
 * C14 断点续传：Range 续传 / 忽略 Range 时整包替换 / SHA 校验 /
 * 416 重下 / 暂存清理。服务端用 OkHttp 拦截器伪造（本沙箱禁直连
 * TCP，127.0.0.1 的 HttpServer 会被出口代理拦截，不可用真 socket）。
 */
class ResumableDownloadTest {

    private val content = "firstsecond".toByteArray()
    private val sha256 = MessageDigest.getInstance("SHA-256").digest(content)
        .joinToString("") { "%02x".format(it) }

    private inline fun runWithTempDir(block: (File) -> Unit) {
        val root = Files.createTempDirectory("resume-test-").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    /**
     * 支持 Range/ETag/If-Range 的伪造服务端（拦截器形态）；
     * [ignoreRange] 时一律回 200 整包。[seenRanges] 记下每次请求
     * 的 Range 头，供续传断言核对。
     */
    private fun fakeClient(
        ignoreRange: Boolean = false,
        etagChange: Boolean = false,
        always416: Boolean = false,
        seenRanges: MutableList<String?> = mutableListOf(),
    ): OkHttpClient {
        return OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val range = request.header("Range")
            val ifRange = request.header("If-Range")
            seenRanges += range
            if (always416) {
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(416).message("Range Not Satisfiable")
                    .body(ByteArray(0).toResponseBody()).build()
            } else if (!ignoreRange && range != null && ifRange == "\"v1\"") {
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
                        .header("ETag", if (etagChange) "\"v2\"" else "\"v1\"")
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
    }

    private fun asset(url: String, sha: String? = null) =
        ResumableAsset("fixture.bin", content.size.toLong(), sha)

    @Test
    fun freshDownloadVerifiesWholeFile() = runBlocking {
        runWithTempDir { root ->
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            ResumableDownload.run(
                fakeClient(), "http://127.0.0.1/asset", asset(""), files,
            ) {}
            assertEquals("firstsecond", files.part.readText())
            assertTrue(files.read().verified)
        }
    }

    @Test
    fun resumesFromStrongValidatorAndVerifies() = runBlocking {
        runWithTempDir { root ->
            val seenRanges = mutableListOf<String?>()
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            files.prepare()
            files.part.writeText("first")
            files.write(ResumeCheckpoint(etag = "\"v1\"", total = 11))
            ResumableDownload.run(
                fakeClient(seenRanges = seenRanges), "http://127.0.0.1/asset", asset(""), files,
            ) {}
            assertEquals("firstsecond", files.part.readText())
            assertTrue(files.read().verified)
            assertEquals(sha256, files.read().actualSha256)
            assertEquals(listOf("bytes=5-"), seenRanges)
        }
    }

    @Test
    fun serverIgnoringRangeReplacesPartial() = runBlocking {
        runWithTempDir { root ->
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            files.prepare()
            files.part.writeText("old-prefix")
            files.write(ResumeCheckpoint(etag = "\"v1\"", total = 11))
            ResumableDownload.run(
                fakeClient(ignoreRange = true), "http://127.0.0.1/asset", asset(""), files,
            ) {}
            assertEquals("firstsecond", files.part.readText())
            assertTrue(files.read().verified)
        }
    }

    @Test
    fun checksumMismatchIsRejected() = runBlocking {
        runWithTempDir { root ->
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            try {
                ResumableDownload.run(
                    fakeClient(), "http://127.0.0.1/asset", asset("", "0".repeat(64)), files,
                ) {}
                fail("SHA 对不上必须拒收")
            } catch (e: InvalidDownload) {
                assertTrue(e.message!!.contains("checksum"))
            }
        }
    }

    @Test
    fun rangeRejectedRestartsFromScratchInSameCall() = runBlocking {
        runWithTempDir { root ->
            // 服务端内容只有 11 字节；检查点谎称已下 11 字节且 ETag 有效，
            // 再发 bytes=11- 会回 416：同一调用内清半成品、从头重下一次即成功，
            // 用户不须手动再点一次。
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            files.prepare()
            files.part.writeBytes(ByteArray(11) { 'x'.code.toByte() })
            files.write(ResumeCheckpoint(etag = "\"v1\"", total = 11))
            ResumableDownload.run(
                fakeClient(), "http://127.0.0.1/asset", asset(""), files,
            ) {}
            assertEquals("firstsecond", files.part.readText())
            assertTrue(files.read().verified)
        }
    }

    @Test
    fun repeatedRangeRejectionStillThrows() = runBlocking {
        runWithTempDir { root ->
            // 两次都 416：重试一次后仍失败才抛错，半成品已清。
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            files.prepare()
            files.part.writeText("first")
            files.write(ResumeCheckpoint(etag = "\"v1\"", total = 11))
            try {
                ResumableDownload.run(
                    fakeClient(always416 = true), "http://127.0.0.1/asset", asset(""), files,
                ) {}
                fail("两次 416 必须抛错")
            } catch (e: IOException) {
                assertTrue(e.message!!.contains("range"))
            }
            assertFalse(files.part.exists())
        }
    }

    @Test
    fun etagChangeRestartsFromScratchInSameCall() = runBlocking {
        runWithTempDir { root ->
            // 206 回的 ETag 与检查点不符（服务端换了版本）：同一调用内
            // 清半成品、从头重下一次即成功。
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            files.prepare()
            files.part.writeText("first")
            files.write(ResumeCheckpoint(etag = "\"v1\"", total = 11))
            ResumableDownload.run(
                fakeClient(etagChange = true), "http://127.0.0.1/asset", asset(""), files,
            ) {}
            assertEquals("firstsecond", files.part.readText())
            assertTrue(files.read().verified)
        }
    }

    @Test
    fun corruptCheckpointRestartsFromScratch() = runBlocking {
        runWithTempDir { root ->
            // 检查点损坏（截断/非 JSON）：按空检查点从头下，不抛错。
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            files.prepare()
            files.part.writeText("first")
            File(files.directory, "checkpoint.json").writeText("{not json")
            ResumableDownload.run(
                fakeClient(), "http://127.0.0.1/asset", asset(""), files,
            ) {}
            assertEquals("firstsecond", files.part.readText())
            assertTrue(files.read().verified)
        }
    }

    @Test
    fun checkpointWithUnknownFieldsRestartsFromScratch() = runBlocking {
        runWithTempDir { root ->
            // 降级后的新字段（无 ignoreUnknownKeys 也会抛）：同样按空检查点从头下。
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            files.prepare()
            files.part.writeText("first")
            File(files.directory, "checkpoint.json")
                .writeText("""{"etag":"\"v1\"","total":11,"future":true}""")
            ResumableDownload.run(
                fakeClient(), "http://127.0.0.1/asset", asset(""), files,
            ) {}
            assertEquals("firstsecond", files.part.readText())
            assertTrue(files.read().verified)
        }
    }

    @Test
    fun httpFailureCarriesStatusCodeAndCustomHeadersAreSent() = runBlocking {
        runWithTempDir { root ->
            var seenAuth: String? = null
            var seenUserAgent: String? = null
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                seenAuth = request.header("Authorization")
                seenUserAgent = request.header("User-Agent")
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(404).message("Not Found")
                    .body(ByteArray(0).toResponseBody()).build()
            }.build()
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            try {
                ResumableDownload.run(
                    client,
                    "http://127.0.0.1/asset",
                    ResumableAsset("fixture.bin", 0L, null),
                    files,
                    headers = listOf("Authorization" to "Bearer test-token"),
                ) {}
                fail("404 必须抛错")
            } catch (e: DownloadHttpException) {
                assertEquals(404, e.code)
            }
            assertEquals("Bearer test-token", seenAuth)
            assertEquals("hime-update", seenUserAgent)
        }
    }

    @Test
    fun progressReportsDuringStreaming() = runBlocking {
        runWithTempDir { root ->
            val size = 600 * 1024
            val body = ByteArray(size) { 'x'.code.toByte() }
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK")
                    .body(body.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }.build()
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            val seen = mutableListOf<ResumeProgress>()
            ResumableDownload.run(
                client,
                "http://127.0.0.1/asset",
                ResumableAsset("big.bin", 0L, null),
                files,
            ) { progress -> seen += progress }
            assertEquals(size.toLong(), files.part.length())
            // 开始 (0, total) 与完成 (total, total) 之间至少有一报中间进度。
            assertTrue(seen.any { it.bytes > 0 && it.bytes < it.total })
        }
    }

    @Test
    fun requireSpace_renamePathReservesOnlyRemaining() {
        runWithTempDir { root ->
            // P2-8：400MB 模型已下 350MB、剩余 50MB，可用空间 100MB：
            // 改名落盘只预留待下体积＋32MB 底线（100-50=50MB≥32MB）即放行；
            // 旧口径（剩余＋等体积）要 450MB，会误拒。
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            files.prepare()
            val remaining = 50L * 1024 * 1024
            val total = 400L * 1024 * 1024
            val available = 100L * 1024 * 1024
            files.requireSpace(remaining, available)
            try {
                files.requireSpace(remaining + total, available)
                fail("等体积预留应被 100MB 可用空间拒绝")
            } catch (e: InvalidDownload) {
                assertTrue(e.message!!.contains("Insufficient storage"))
            }
            // copyTo 兜底仍须等体积预留：400MB 发布量在 100MB 可用空间下照常拒。
            try {
                files.requireSpace(total, available)
                fail("copyTo 发布预留应被 100MB 可用空间拒绝")
            } catch (e: InvalidDownload) {
                assertTrue(e.message!!.contains("Insufficient storage"))
            }
        }
    }

    @Test
    fun stableIdIsDeterministicPerTarget() {
        val target = File("/tmp/cache/wanxiang_update/x.zip.part")
        assertEquals(
            ResumableDownload.stableIdFor(target),
            ResumableDownload.stableIdFor(target),
        )
    }

    @Test
    fun pruneStaleStagingRemovesOnlyOldDirs() {
        runWithTempDir { root ->
            val old = File(root, "old.resume").apply { mkdirs() }
            // 陈旧按 content.part 的 mtime 判（目录 mtime 不随写入更新）：
            // part 与目录都置 8 天前才算旧。
            val oldPart = File(old, "content.part").apply { writeText("x") }
            val oldTime = System.currentTimeMillis() - 8L * 24 * 60 * 60 * 1000
            oldPart.setLastModified(oldTime)
            old.setLastModified(oldTime)
            val fresh = File(root, "fresh.resume").apply { mkdirs() }
            File(fresh, "content.part").writeText("y")
            ResumableDownload.pruneStaleStaging(root)
            assertFalse(old.exists())
            assertTrue(fresh.exists())
        }
    }

    @Test
    fun pruneStaleStagingKeepsDirWithRecentCheckpoint() {
        runWithTempDir { root ->
            val dir = File(root, "busy.resume").apply { mkdirs() }
            // part 8 天未动，但检查点 1 小时内写过：长下载进行中不被另一路入口误删。
            val oldTime = System.currentTimeMillis() - 8L * 24 * 60 * 60 * 1000
            File(dir, "content.part").apply {
                writeText("x")
                setLastModified(oldTime)
            }
            dir.setLastModified(oldTime)
            File(dir, "checkpoint.json").apply {
                writeText("{}")
                setLastModified(System.currentTimeMillis())
            }
            ResumableDownload.pruneStaleStaging(root)
            assertTrue(dir.exists())
        }
    }

    @Test
    fun pruneStaleStagingKeepsDirWithRecentlyWrittenPart() {
        runWithTempDir { root ->
            val dir = File(root, "active.resume").apply { mkdirs() }
            // 目录 mtime 8 天前（创建后未增删文件），但 part 刚写过：不删。
            File(dir, "content.part").writeText("x")
            dir.setLastModified(System.currentTimeMillis() - 8L * 24 * 60 * 60 * 1000)
            ResumableDownload.pruneStaleStaging(root)
            assertTrue(dir.exists())
        }
    }
}
