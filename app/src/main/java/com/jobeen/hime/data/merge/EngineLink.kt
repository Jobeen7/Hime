// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import com.jobeen.hime.skin.diag.DiagLog

/**
 * 外部引擎真实 Socket 通道：长度前缀帧（复用 ExternalEngine 编解码），默认超时 1500ms、
 * 单帧上限 8192。两种形态：
 * - 单帧形态 [request]：兼容历史回环，仅发 payload 帧、读一帧应答，不做握手与鉴权；
 *   仅作单测回环与旧端点兼容，不得冒充已鉴权的真 IPC。
 * - 握手形态 [request]（Target 版）：先发 HELLO 握手帧（含可选鉴权字段），读服务器
 *   HELLO 应答并经 [ExternalSession.parseServerHello] 校验，校验通过才发 payload 帧；
 *   任一步失败返回 null，由调用方回退原文本。默认端点为空时调用方应走编解码回显，
 *   不建连（见 InputPathRouter.externalIpc）。
 * Socket 工厂可注入，便于单测用 loopback 回环验证真实往返。鉴权令牌仅随握手帧发出，
 * 不写日志、不存入偏好明文之外的任何结构。
 */
object EngineLink {
    const val TIMEOUT_MS = 1500
    /** 鉴权令牌上限：超长直接判非法端点，不发网。 */
    const val MAX_TOKEN_LEN = 256

    /** 可配置外部引擎端点：host/port 必填，authToken 可空（内网无鉴权），timeoutMs 有界。 */
    data class Target(
        val host: String,
        val port: Int,
        val authToken: String? = null,
        val timeoutMs: Int = TIMEOUT_MS,
    )

    interface SocketFactory {
        fun open(host: String, port: Int, timeoutMs: Int): Socket
    }

    object RealSocketFactory : SocketFactory {
        override fun open(host: String, port: Int, timeoutMs: Int): Socket {
            val s = Socket()
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.soTimeout = timeoutMs
            return s
        }
    }

    fun validTarget(host: String, port: Int): Boolean {
        if (host.isBlank() || host.contains(' ') || host.contains('\n') || host.contains('\r')) return false
        return port in 1024..65535
    }

    /**
     * 解析可配置端点字面量：`host:port` 或 `host:port|token`。
     * token 可空；含换行、超长或 host/port 非法返回 null（绝不发网）。
     * 不接受 URL scheme、不写死任何默认 host/key，空字面量返回 null 表示未配置。
     */
    fun parseTarget(raw: String?): Target? {
        val s = raw?.trim() ?: return null
        if (s.isEmpty()) return null
        val (endpointPart, tokenPart) = if ('|' in s) {
            val idx = s.indexOf('|')
            s.substring(0, idx).trim() to s.substring(idx + 1).trim()
        } else {
            s to ""
        }
        val colon = endpointPart.lastIndexOf(':')
        if (colon <= 0 || colon == endpointPart.length - 1) return null
        val host = endpointPart.substring(0, colon).trim()
        val port = endpointPart.substring(colon + 1).trim().toIntOrNull() ?: return null
        if (!validTarget(host, port)) return null
        if (tokenPart.isNotEmpty()) {
            if (tokenPart.length > MAX_TOKEN_LEN) return null
            if (tokenPart.contains('\n') || tokenPart.contains('\r')) return null
        }
        return Target(host, port, tokenPart.ifEmpty { null })
    }

    /**
     * 单帧请求（历史兼容）：发送一帧 payload，读一帧应答；任何异常返回 null。
     * 不做握手、不鉴权，仅回环与单帧端点使用。
     */
    fun request(factory: SocketFactory, host: String, port: Int, text: String): String? {
        if (!validTarget(host, port) || text.isBlank()) return null
        var socket: Socket? = null
        return try {
            socket = factory.open(host, port, TIMEOUT_MS)
            val out: OutputStream = socket.getOutputStream()
            out.write(ExternalEngine.encode(text))
            out.flush()
            readFrame(socket.getInputStream())
        } catch (e: Exception) {
            null
        } finally {
            try {
                socket?.close()
            } catch (e: Exception) {
                // P1-6：关闭失败也落盘（不再空 catch）。
                DiagLog.w("engine-link", "socket_close_failed", mapOf("error" to e.javaClass.simpleName), e)
            }
        }
    }

    /**
     * 握手形态真实 IPC 请求：建连 -> HELLO 握手（鉴权字段）-> 校验 OK 应答 ->
     * payload 帧 -> 读一帧应答。任一步失败返回 null，调用方回退原文本。
     * 超时取 target.timeoutMs 并钳在 100..5000ms，非法钳默认 1500ms。
     */
    fun request(factory: SocketFactory, target: Target, text: String): String? {
        if (text.isBlank()) return null
        if (!validTarget(target.host, target.port)) return null
        val t = target.timeoutMs.coerceIn(100, 5000)
        var socket: Socket? = null
        return try {
            socket = factory.open(target.host, target.port, t)
            val out: OutputStream = socket.getOutputStream()
            val inp: InputStream = socket.getInputStream()
            out.write(ExternalEngine.encode(ExternalSession.buildClientHello(target.authToken)))
            out.flush()
            val helloResp = readFrame(inp) ?: return null
            if (ExternalSession.parseServerHello(helloResp) == null) return null
            out.write(ExternalEngine.encode(text))
            out.flush()
            readFrame(inp)
        } catch (e: Exception) {
            null
        } finally {
            try {
                socket?.close()
            } catch (e: Exception) {
                // P1-6：关闭失败也落盘（不再空 catch）。
                DiagLog.w("engine-link", "socket_close_failed", mapOf("error" to e.javaClass.simpleName), e)
            }
        }
    }

    /** 读一帧：先读 4 字节头，再补足 len 字节；流提前结束返回 null。 */
    fun readFrame(input: InputStream): String? {
        val stream = if (input is BufferedInputStream) input else BufferedInputStream(input)
        val head = ByteArray(4)
        if (!readFully(stream, head, 0, 4)) return null
        val len = ((head[0].toInt() and 0xFF) shl 24) or
            ((head[1].toInt() and 0xFF) shl 16) or
            ((head[2].toInt() and 0xFF) shl 8) or
            (head[3].toInt() and 0xFF)
        if (len < 0 || len > ExternalEngine.MAX_BYTES) return null
        val body = ByteArray(len)
        if (len > 0 && !readFully(stream, body, 0, len)) return null
        return body.toString(Charsets.UTF_8)
    }

    private fun readFully(stream: InputStream, buf: ByteArray, off: Int, len: Int): Boolean {
        var read = 0
        while (read < len) {
            val n = stream.read(buf, off + read, len - read)
            if (n == -1) return false
            read += n
        }
        return true
    }
}
