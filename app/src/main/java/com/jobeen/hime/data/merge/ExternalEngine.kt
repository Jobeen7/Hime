// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 外部引擎通道（纯函数）：消息编解码与握手参数。
 * 连接与进程创建由调用方承载，本模块只做长度前缀编解码
 * （UTF-8 文本，上限 8192 字节），编解码失败返回空而非抛异常；
 * 超时/重试均为常量，不在输入法热路径启动连接。
 */
object ExternalEngine {

    const val MAX_BYTES = 8192
    const val CONNECT_TIMEOUT_MS = 1500L
    const val MAX_RETRY = 2

    data class Handshake(val version: Int, val capabilities: List<String>)

    /** 编码：4 字节大端长度 + UTF-8 内容，超长截断落在完整字符边界。 */
    fun encode(text: String): ByteArray {
        val src = text.toByteArray(Charsets.UTF_8)
        val n = validBoundaryLength(src, MAX_BYTES)
        val out = ByteArray(4 + n)
        out[0] = (n ushr 24).toByte()
        out[1] = (n ushr 16).toByte()
        out[2] = (n ushr 8).toByte()
        out[3] = n.toByte()
        System.arraycopy(src, 0, out, 4, n)
        return out
    }

    /** 解码：校验长度前缀，非法返回空字符串。 */
    fun decode(bytes: ByteArray): String {
        if (bytes.size < 4) return ""
        val len = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
        if (len < 0 || len > MAX_BYTES || 4 + len > bytes.size) return ""
        return bytes.copyOfRange(4, 4 + len).toString(Charsets.UTF_8)
    }

    /**
     * 返回不超过 limit 的最长合法 UTF-8 前缀字节数。
     * 若 limit 切在多字节字符中间，则回退到该字符的首字节之前，
     * 避免解码后出现 U+FFFD 替换字符。
     */
    private fun validBoundaryLength(src: ByteArray, limit: Int): Int {
        var end = minOf(limit, src.size)
        if (end == src.size) return end
        if (end <= 0) return 0
        var i = end - 1
        // 往回跳过续字节，找到当前字符的首字节
        while (i >= 0 && (src[i].toInt() and 0xC0) == 0x80) i--
        if (i < 0) return 0
        val lead = src[i].toInt() and 0xFF
        val seqLen = when {
            lead < 0x80 -> 1
            (lead and 0xE0) == 0xC0 -> 2
            (lead and 0xF0) == 0xE0 -> 3
            (lead and 0xF8) == 0xF0 -> 4
            else -> 1
        }
        // 若截断点落在该字符内部（可用字节不够一个完整序列），则切掉整字符
        if (end - i < seqLen) return i
        return end
    }
}
