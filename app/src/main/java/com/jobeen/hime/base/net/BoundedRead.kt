// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.net

import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import okhttp3.Response

/**
 * 共享有界读（w5-http，G4-P2-1）：与 ClipSyncTransport 已修口径同值，
 * 不另造第三套数值——单行 1 MiB、单事件／总量 32 MiB、整包正文 1 MiB；
 * 超限抛错断开、按失败计，不让失控响应撑爆输入法进程。
 * （okhttp recipes 同款忠告：`string()` 只对小文档方便，>1 MiB 改走流式读。）
 */

/** 正文／累计量超限。 */
class BodyTooLargeException(message: String) : IOException(message)

/** 单行超限。 */
class LineTooLongException(message: String) : IOException(message)

object BoundedRead {
    /** SSE 单行上限 1 MiB 字符（与 ClipSyncTransport.MAX_SSE_LINE_CHARS 同值）。 */
    const val MAX_SSE_LINE_CHARS = 1 * 1024 * 1024

    /** SSE 单事件 data 累积上限 32 MiB（与 ClipSyncWire.MAX_TRANSFER_BYTES 同值）。 */
    const val MAX_SSE_EVENT_BYTES: Long = 32L * 1024 * 1024

    /** SSE 流总量上限 32 MiB。 */
    const val MAX_SSE_TOTAL_BYTES: Long = 32L * 1024 * 1024

    /** 整包正文上限 1 MiB（与 ClipSyncWire.MAX_HTTP_BODY_BYTES 同值）。 */
    const val MAX_HTTP_BODY_BYTES: Long = 1L * 1024 * 1024

    /**
     * 有界读一行：超 [maxChars] 即抛 [LineTooLongException]；行尾口径与
     * readLine 一致（\n、\r\n、\r）。流尽时未满行仍返回该行，空则 null。
     */
    fun readBoundedLine(reader: BufferedReader, maxChars: Int = MAX_SSE_LINE_CHARS): String? {
        val line = StringBuilder()
        while (true) {
            val c = reader.read()
            if (c < 0) return if (line.isEmpty()) null else line.toString()
            if (c == '\n'.code) break
            if (c == '\r'.code) {
                reader.mark(1)
                if (reader.read() != '\n'.code) reader.reset()
                break
            }
            line.append(c.toChar())
            if (line.length > maxChars) throw LineTooLongException("SSE line exceeds limit: $maxChars")
        }
        return line.toString()
    }

    /** 有界读正文：流式读、超 [maxBytes] 即抛 [BodyTooLargeException]，先比大小再分配，不整读进内存。 */
    fun Response.bodyStringAtMost(maxBytes: Long = MAX_HTTP_BODY_BYTES): String {
        val body = body ?: return ""
        val out = ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buf = ByteArray(8192)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw BodyTooLargeException("HTTP body exceeds limit: $maxBytes")
                out.write(buf, 0, n)
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}

/** 字节总量记账：累计超 [maxBytes] 即抛 [BodyTooLargeException]。 */
class ByteBudget(private val maxBytes: Long) {
    var total = 0L
        private set

    fun addBytes(n: Long) {
        total += n
        if (total > maxBytes) throw BodyTooLargeException("Total exceeds limit: $maxBytes")
    }

    fun add(text: String) {
        addBytes(text.toByteArray(Charsets.UTF_8).size.toLong())
    }

    fun reset() {
        total = 0
    }
}
