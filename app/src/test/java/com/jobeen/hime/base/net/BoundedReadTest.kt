// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.net

import com.jobeen.hime.base.net.BoundedRead.bodyStringAtMost
import java.io.BufferedReader
import java.io.StringReader
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * w5-http（G4-P2-1）：共享有界读——单行 1 MiB、单事件/总量 32 MiB、
 * 整包正文 1 MiB，与 ClipSyncTransport 已修口径同值；超限抛错不断流。
 */
class BoundedReadTest {

    private fun responseWith(body: String): Response =
        Response.Builder()
            .request(Request.Builder().url("http://127.0.0.1/").build())
            .protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody("text/plain".toMediaType()))
            .build()

    @Test
    fun readBoundedLine_readsLinesAndEof() {
        val reader = BufferedReader(StringReader("abc\ndef"))
        assertEquals("abc", BoundedRead.readBoundedLine(reader, 10))
        assertEquals("def", BoundedRead.readBoundedLine(reader, 10))
        assertNull(BoundedRead.readBoundedLine(reader, 10))
    }

    @Test
    fun readBoundedLine_crlfAndBareCr() {
        val reader = BufferedReader(StringReader("a\r\nb\rc"))
        assertEquals("a", BoundedRead.readBoundedLine(reader, 10))
        assertEquals("b", BoundedRead.readBoundedLine(reader, 10))
        assertEquals("c", BoundedRead.readBoundedLine(reader, 10))
    }

    @Test
    fun readBoundedLine_exactLimitOk() {
        val reader = BufferedReader(StringReader("0123456789"))
        assertEquals("0123456789", BoundedRead.readBoundedLine(reader, 10))
    }

    @Test
    fun readBoundedLine_overLimitThrowsLineTooLong() {
        val reader = BufferedReader(StringReader("01234567890"))
        try {
            BoundedRead.readBoundedLine(reader, 10)
            fail("expected LineTooLongException")
        } catch (e: LineTooLongException) {
            assertTrue(e.message!!.contains("10"))
        }
    }

    @Test
    fun bodyStringAtMost_smallBodyReturnsString() {
        assertEquals("hello", responseWith("hello").bodyStringAtMost())
    }

    @Test
    fun bodyStringAtMost_overLimitThrowsAndIsIOException() {
        try {
            responseWith("x".repeat(1025)).bodyStringAtMost(1024)
            fail("expected BodyTooLargeException")
        } catch (e: BodyTooLargeException) {
            assertTrue(e is java.io.IOException)
        }
    }

    /**
     * 守门测试（D 批 B-C1）：HttpUtil 通道的有界读已收敛到本函数，
     * 上限 8MB（旧 HttpUtil.MAX_RESPONSE_BYTES）必须原样保留——
     * 2MB 通过、9MB 抛错。改小会误杀大响应，改大丢了上限。
     */
    @Test
    fun bodyStringAtMost_eightMbLimitForHttpUtilChannel() {
        val eightMb = 8L * 1024 * 1024
        assertEquals(2 * 1024 * 1024, responseWith("x".repeat(2 * 1024 * 1024)).bodyStringAtMost(eightMb).length)
        try {
            responseWith("x".repeat(9 * 1024 * 1024)).bodyStringAtMost(eightMb)
            fail("expected BodyTooLargeException over 8MB")
        } catch (e: BodyTooLargeException) {
            assertTrue(e is java.io.IOException)
        }
    }

    @Test
    fun byteBudget_countsBytesAndThrowsOverLimit() {
        val budget = ByteBudget(10)
        budget.addBytes(6)
        budget.addBytes(4)
        assertEquals(10L, budget.total)
        try {
            budget.addBytes(1)
            fail("expected BodyTooLargeException")
        } catch (_: BodyTooLargeException) {
        }
    }

    @Test
    fun byteBudget_addStringCountsUtf8Bytes() {
        val budget = ByteBudget(4)
        budget.add("你") // 3 UTF-8 bytes
        assertEquals(3L, budget.total)
        try {
            budget.add("好") // +3 -> 6 > 4
            fail("expected BodyTooLargeException")
        } catch (_: BodyTooLargeException) {
        }
    }
}
