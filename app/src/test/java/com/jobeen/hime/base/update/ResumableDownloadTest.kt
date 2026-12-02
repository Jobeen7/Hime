// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * C14 断点续传：Range 续传 / 忽略 Range 时整包替换 / SHA 校验 /
 * 416 重下 / 暂存清理。服务端用 JDK 内置 HttpServer（不新增
 * MockWebServer 依赖），Range 与 ETag 语义由测试服务端实现。
 */
class ResumableDownloadTest {

    private val content = "firstsecond".toByteArray()
    private val sha256 = MessageDigest.getInstance("SHA-256").digest(content)
        .joinToString("") { "%02x".format(it) }

    private suspend fun runWithTempDir(block: suspend (File) -> Unit) {
        val root = Files.createTempDirectory("resume-test-").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    /** HttpServer 不是 Closeable：测试内用 try-finally 停服务。 */
    private suspend fun <R> HttpServer.useServer(block: suspend (HttpServer) -> R): R {
        try {
            return block(this)
        } finally {
            stop(0)
        }
    }

    /** 支持 Range/ETag/If-Range 的测试服务端；[ignoreRange] 时一律回 200 整包。 */
    private fun startServer(ignoreRange: Boolean = false): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/asset") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            val ifRange = exchange.requestHeaders.getFirst("If-Range")
            if (!ignoreRange && range != null && ifRange == "\"v1\"") {
                val start = range.removePrefix("bytes=").removeSuffix("-").toLong()
                if (start >= content.size) {
                    exchange.sendResponseHeaders(416, -1)
                    exchange.responseBody.close()
                    return@createContext
                }
                val slice = content.copyOfRange(start.toInt(), content.size)
                exchange.responseHeaders.set("Content-Range", "bytes $start-${content.size - 1}/${content.size}")
                exchange.responseHeaders.set("ETag", "\"v1\"")
                exchange.sendResponseHeaders(206, slice.size.toLong())
                exchange.responseBody.use { it.write(slice) }
            } else {
                exchange.responseHeaders.set("ETag", "\"v1\"")
                exchange.sendResponseHeaders(200, content.size.toLong())
                exchange.responseBody.use { it.write(content) }
            }
        }
        server.start()
        return server
    }

    private fun asset(url: String, sha: String? = null) =
        ResumableAsset("fixture.bin", content.size.toLong(), sha)

    @Test
    fun freshDownloadVerifiesWholeFile() = runBlocking {
        runWithTempDir { root ->
            startServer().useServer { server ->
                val url = "http://127.0.0.1:${server.address.port}/asset"
                val files = ResumableDownload.ResumableFiles(root, "a.resume")
                ResumableDownload.run(OkHttpClient(), url, asset(url), files) {}
                assertEquals("firstsecond", files.part.readText())
                assertTrue(files.read().verified)
            }
        }
    }

    @Test
    fun resumesFromStrongValidatorAndVerifies() = runBlocking {
        runWithTempDir { root ->
            startServer().useServer { server ->
                val url = "http://127.0.0.1:${server.address.port}/asset"
                val files = ResumableDownload.ResumableFiles(root, "a.resume")
                files.prepare()
                files.part.writeText("first")
                files.write(ResumeCheckpoint(etag = "\"v1\"", total = 11))
                ResumableDownload.run(OkHttpClient(), url, asset(url), files) {}
                assertEquals("firstsecond", files.part.readText())
                assertTrue(files.read().verified)
                assertEquals(sha256, files.read().actualSha256)
            }
        }
    }

    @Test
    fun serverIgnoringRangeReplacesPartial() = runBlocking {
        runWithTempDir { root ->
            startServer(ignoreRange = true).useServer { server ->
                val url = "http://127.0.0.1:${server.address.port}/asset"
                val files = ResumableDownload.ResumableFiles(root, "a.resume")
                files.prepare()
                files.part.writeText("old-prefix")
                files.write(ResumeCheckpoint(etag = "\"v1\"", total = 11))
                ResumableDownload.run(OkHttpClient(), url, asset(url), files) {}
                assertEquals("firstsecond", files.part.readText())
                assertTrue(files.read().verified)
            }
        }
    }

    @Test
    fun checksumMismatchIsRejected() = runBlocking {
        runWithTempDir { root ->
            startServer().useServer { server ->
                val url = "http://127.0.0.1:${server.address.port}/asset"
                val files = ResumableDownload.ResumableFiles(root, "a.resume")
                try {
                    ResumableDownload.run(
                        OkHttpClient(), url, asset(url, "0".repeat(64)), files,
                    ) {}
                    fail("SHA 对不上必须拒收")
                } catch (e: InvalidDownload) {
                    assertTrue(e.message!!.contains("checksum"))
                }
            }
        }
    }

    @Test
    fun rangeRejectedDeletesPartialForFreshRestart() = runBlocking {
        runWithTempDir { root ->
            // 服务端内容只有 11 字节；检查点谎称已下 11 字节且 ETag 有效，
            // 再发 bytes=11- 会回 416，续传件必须删半成品、下次从头下。
            startServer().useServer { server ->
                val url = "http://127.0.0.1:${server.address.port}/asset"
                val files = ResumableDownload.ResumableFiles(root, "a.resume")
                files.prepare()
                files.part.writeBytes(ByteArray(11) { 'x'.code.toByte() })
                files.write(ResumeCheckpoint(etag = "\"v1\"", total = 11))
                try {
                    ResumableDownload.run(OkHttpClient(), url, asset(url), files) {}
                    fail("416 必须抛错")
                } catch (e: IOException) {
                    assertTrue(e.message!!.contains("range"))
                }
                assertFalse(files.part.exists())
                // 下次从头下即成功（半成品已清、检查点已复位）。
                ResumableDownload.run(OkHttpClient(), url, asset(url), files) {}
                assertEquals("firstsecond", files.part.readText())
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
            File(old, "content.part").writeText("x")
            old.setLastModified(System.currentTimeMillis() - 8L * 24 * 60 * 60 * 1000)
            val fresh = File(root, "fresh.resume").apply { mkdirs() }
            File(fresh, "content.part").writeText("y")
            ResumableDownload.pruneStaleStaging(root)
            assertFalse(old.exists())
            assertTrue(fresh.exists())
        }
    }
}
