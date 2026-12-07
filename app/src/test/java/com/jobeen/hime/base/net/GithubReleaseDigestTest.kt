// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.net

import java.io.ByteArrayInputStream
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.Source
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G5 合并项：`githubGet` 有界读（1 MiB）——超限按失败处理（null），
 * 调用方走空串／空列表兜底，不拒下载。直接钉 `githubGet` 本身：
 * `fetchGithubReleaseAssets` 的端到端断言在 JVM 单测里钉不了——
 * 它经 org.json 解析，而 org.json 在 JVM 单测里是 Android 存根
 * （仓内无任何 JVM 测试 import org.json）。
 */
class GithubReleaseDigestTest {

    /** 记账响应体：如实统计源头读出的字节数（不断言实现细节，只量读了多少）。 */
    private class CountingBody(private val bytes: ByteArray) : ResponseBody() {
        var bytesRead = 0L
            private set

        override fun contentType() = "application/json".toMediaType()
        override fun contentLength(): Long = bytes.size.toLong()
        override fun source(): okio.BufferedSource {
            val raw: Source = ByteArrayInputStream(bytes).source()
            return object : ForwardingSource(raw) {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    val n = super.read(sink, byteCount)
                    if (n > 0) bytesRead += n
                    return n
                }
            }.buffer()
        }
    }

    private fun fakeClient(bodies: MutableList<CountingBody>, bodyFor: (String) -> ByteArray): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val bytes = bodyFor(chain.request().url.toString())
            val body = CountingBody(bytes).also { bodies += it }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body)
                .build()
        }.build()

    @Test
    fun githubGet_over1MiB_returnsNull_readsAtMost1MiB() {
        // 5 MiB 响应体：无界读会整读 5 MiB；有界读在 1 MiB＋一个缓冲块后停，并按失败返回 null。
        val big = ByteArray(5 * 1024 * 1024) { 'x'.code.toByte() }
        val bodies = mutableListOf<CountingBody>()
        val client = fakeClient(bodies) { big }
        val result = githubGet(client, "https://api.github.com/repos/owner/repo/releases/tags/v1")
        assertNull(result)
        val read = bodies.sumOf { it.bytesRead }
        assertTrue(
            "over-limit body must stop at 1 MiB, read=$read",
            read <= BoundedRead.MAX_HTTP_BODY_BYTES + 8192,
        )
    }

    @Test
    fun githubGet_smallBody_returnsExactString() {
        val payload = """{"id": 7}"""
        val bodies = mutableListOf<CountingBody>()
        val client = fakeClient(bodies) { payload.toByteArray(Charsets.UTF_8) }
        val result = githubGet(client, "https://api.github.com/repos/owner/repo/releases/tags/v1")
        assertEquals(payload, result)
    }
}
