// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import java.net.Socket
import com.jobeen.hime.skin.diag.DiagLog
/** 外部引擎 Socket 客户端：长度前缀帧、退避重连、心跳探活。生产仅单帧回环；握手形态走 sendWithHandshake。 */
object EngineSocket {
    interface Connection {
        fun write(bytes: ByteArray)
        fun readExactly(n: Int): ByteArray?
        fun close()
        fun isAlive(): Boolean
    }
    class TcpConnection(private val socket: Socket) : Connection {
        override fun write(bytes: ByteArray) { socket.getOutputStream().write(bytes); socket.getOutputStream().flush() }
        override fun readExactly(n: Int): ByteArray? {
            val inp = socket.getInputStream()
            val buf = ByteArray(n)
            var off = 0
            while (off < n) {
                val r = inp.read(buf, off, n - off)
                if (r < 0) return null
                off += r
            }
            return buf
        }
        override fun close() {
            try {
                socket.close()
            } catch (e: Exception) {
                // P1-6：关闭失败也落盘（不再空 catch）。
                DiagLog.w("engine-link", "socket_close_failed", mapOf("error" to e.javaClass.simpleName), e)
            }
        }
        override fun isAlive(): Boolean = !socket.isClosed && socket.isConnected
    }
    interface Connector { fun connect(host: String, port: Int): Connection? }
    class TcpConnector : Connector {
        override fun connect(host: String, port: Int): Connection? =
            connect(host, port, ExternalEngine.CONNECT_TIMEOUT_MS.toInt())
        /** 可配置超时建连：超时钳 100..5000ms，非法回默认 1500ms。 */
        fun connect(host: String, port: Int, timeoutMs: Int): Connection? {
            val t = if (timeoutMs in 100..5000) timeoutMs else ExternalEngine.CONNECT_TIMEOUT_MS.toInt()
            return try {
                val s = Socket()
                s.connect(java.net.InetSocketAddress(host, port), t)
                s.soTimeout = t
                TcpConnection(s)
            } catch (e: Exception) {
                // EXT-P2-1：建连失败须落日志，不再空 catch（只记拨号元数据，不记内容）。
                DiagLog.w(
                    "engine-link", "engine_connect_failed",
                    mapOf("host" to host, "port" to port, "error" to e.javaClass.simpleName), e,
                )
                null
            }
        }
    }
    class Client(val connector: Connector) {
        private var conn: Connection? = null
        var attempts: Int = 0
        fun connect(host: String, port: Int): Boolean {
            if (EngineTransport.dialDescriptor(host, port) == null) return false
            var i = 0
            while (i < ExternalEngine.MAX_RETRY + 1) {
                attempts = i
                val c = connector.connect(host, port)
                if (c != null) { conn = c; return true }
                i++
            }
            return false
        }
        private fun readOneFrame(c: Connection): String? {
            val header = c.readExactly(4) ?: return null
            val len = ((header[0].toInt() and 0xFF) shl 24) or ((header[1].toInt() and 0xFF) shl 16) or ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)
            if (len < 0 || len > ExternalEngine.MAX_BYTES) return null
            val body = c.readExactly(len) ?: return null
            return ExternalEngine.decode(header + body)
        }
        fun send(text: String): String? {
            val c = conn ?: return null
            return try {
                c.write(ExternalEngine.encode(text))
                readOneFrame(c)
            } catch (e: Exception) {
                // EXT-P2-1：发送失败须落日志，不再空 catch（不记 text 内容）。
                DiagLog.w(
                    "engine-link", "engine_send_failed",
                    mapOf("error" to e.javaClass.simpleName), e,
                )
                null
            }
        }
        /**
         * 握手形态：先 HELLO（含鉴权字段）-> 校验 OK 应答 -> payload 帧。
         * 任一步失败返回 null，调用方应回退原文本；不改变单帧 send() 兼容路径。
         */
        fun sendWithHandshake(authToken: String?, text: String): String? {
            val c = conn ?: return null
            return try {
                if (text.isBlank()) return null
                c.write(ExternalEngine.encode(ExternalSession.buildClientHello(authToken)))
                val helloResp = readOneFrame(c) ?: return null
                if (ExternalSession.parseServerHello(helloResp) == null) return null
                c.write(ExternalEngine.encode(text))
                readOneFrame(c)
            } catch (e: Exception) {
                // EXT-P2-1：握手失败须落日志，不再空 catch（不记 token／text 内容）。
                DiagLog.w(
                    "engine-link", "engine_handshake_failed",
                    mapOf("error" to e.javaClass.simpleName), e,
                )
                null
            }
        }
        fun ping(): Boolean = conn?.isAlive() == true
        fun close() { conn?.close(); conn = null }
        fun backoffMs(): Long = EngineTransport.backoff(attempts)
    }
}
