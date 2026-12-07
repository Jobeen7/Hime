// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.base.net.BodyTooLargeException
import com.jobeen.hime.base.net.LineTooLongException
import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.OneClipClient
import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.bodyStringAtMost
import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.bodyStringSmall
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSource
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** P1-2/P1-3：有界读正文与 SSE 事件流上限——超限即抛错，且读入字节有界。 */
class ClipSyncBoundedReadTest {

    private val config = ClipSyncServerConfig(
        serverAddress = "http://127.0.0.1",
        username = "user",
        password = "pass",
    )

    private fun responseWith(body: ResponseBody): Response =
        Response.Builder()
            .request(Request.Builder().url("http://127.0.0.1/").build())
            .protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body)
            .build()

    /** 计数流：证明有界读在超限后就停，不把整条流读进内存。 */
    private class CountingInputStream(private val delegate: InputStream) : InputStream() {
        var bytesRead = 0L
            private set

        override fun read(): Int {
            val n = delegate.read()
            if (n >= 0) bytesRead++
            return n
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = delegate.read(b, off, len)
            if (n > 0) bytesRead += n
            return n
        }
    }

    private fun streamingBody(stream: InputStream): ResponseBody =
        object : ResponseBody() {
            override fun contentType() = "text/plain".toMediaType()
            override fun contentLength() = -1L
            override fun source(): BufferedSource = stream.source().buffer()
        }

    @Test
    fun bodyStringAtMost_smallBody_returnsString() {
        val response = responseWith("hello".toResponseBody("text/plain".toMediaType()))
        assertEquals("hello", response.bodyStringAtMost())
    }

    @Test
    fun bodyStringAtMost_overLimit_throwsAndStopsReading() {
        val counting = CountingInputStream(ByteArrayInputStream(ByteArray(1024 * 1024) { 'a'.code.toByte() }))
        val response = responseWith(streamingBody(counting))
        try {
            response.bodyStringAtMost(1024)
            fail("超限必须抛错")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("exceeds limit"))
        }
        // 1 MiB 流只读了上限附近即停（8192 复制块＋缓冲，不整读进内存）。
        assertTrue("bytesRead=${counting.bytesRead}", counting.bytesRead < 64 * 1024)
    }

    @Test
    fun bodyStringAtMost_overLimit_throwsSharedBodyTooLarge() {
        // G5-P3-7：ClipSyncTransport 版 bodyStringAtMost 改调共享 BoundedRead
        // 版——超限抛共享的 BodyTooLargeException（仍是 IOException）。
        val response = responseWith(
            ByteArray(1025) { 'x'.code.toByte() }.toResponseBody("text/plain".toMediaType()),
        )
        assertThrows(BodyTooLargeException::class.java) {
            response.bodyStringAtMost(1024)
        }
    }

    @Test
    fun bodyStringSmall_overLimit_throws() {
        val response = responseWith(
            ByteArray(1 * 1024 * 1024 + 1) { 'a'.code.toByte() }
                .toResponseBody("text/plain".toMediaType()),
        )
        try {
            response.bodyStringSmall()
            fail("超 1 MiB 必须抛错")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("exceeds limit"))
        }
    }

    private fun sseClient() = OneClipClient(config)

    @Test
    fun sse_deliversEventOnBlankLine() = runBlocking {
        val seen = mutableListOf<ClipSyncWire.OneClipEventData>()
        sseClient().readSseEvents(
            "data: {\"update\":true,\"id\":\"x1\"}\n\n".reader().buffered(),
            onEvent = { seen += it },
        )
        assertEquals(listOf(ClipSyncWire.OneClipEventData(update = true, id = "x1")), seen)
    }

    @Test
    fun sse_ignoresNonDataLinesAndDispatchesTwoEvents() = runBlocking {
        val seen = mutableListOf<String>()
        sseClient().readSseEvents(
            ": ping\n\ndata: {\"update\":true,\"id\":\"a\"}\n\ndata: {\"update\":false,\"id\":\"b\"}\n\n"
                .reader().buffered(),
            onEvent = { seen += it.id },
        )
        assertEquals(listOf("a", "b"), seen)
    }

    @Test
    fun sse_overlongLine_throws() = runBlocking {
        try {
            sseClient().readSseEvents(
                ("data: " + "a".repeat(16) + "\n\n").reader().buffered(),
                {},
                maxLineChars = 8,
            )
            fail("超长行必须抛错")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("exceeds limit"))
        }
    }

    @Test
    fun sse_eventTotalOverLimit_throws() = runBlocking {
        try {
            sseClient().readSseEvents(
                "data: 0123456789\ndata: 0123456789\n\n".reader().buffered(),
                {},
                maxEventBytes = 16,
            )
            fail("单事件累积超限必须抛错")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("exceeds limit"))
        }
    }

    @Test
    fun sse_overlongLine_throwsSharedLineTooLong() {
        // G2-N-P3-A：私有 readBoundedLine 改调共享 BoundedRead 版——
        // 超长行抛共享的 LineTooLongException（仍是 IOException）。
        assertThrows(LineTooLongException::class.java) {
            runBlocking {
                sseClient().readSseEvents(
                    ("data: " + "a".repeat(16) + "\n\n").reader().buffered(),
                    {},
                    maxLineChars = 8,
                )
            }
        }
    }

    @Test
    fun sse_crlfLineEndings_work() = runBlocking {
        val seen = mutableListOf<String>()
        sseClient().readSseEvents(
            "data: {\"update\":true,\"id\":\"crlf\"}\r\n\r\n".reader().buffered(),
            onEvent = { seen += it.id },
        )
        assertEquals(listOf("crlf"), seen)
    }
}
