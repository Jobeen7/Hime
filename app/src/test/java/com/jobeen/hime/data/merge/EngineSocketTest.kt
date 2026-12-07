// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import com.jobeen.hime.skin.diag.DiagLevel
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.diag.DiagLogCore
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
class EngineSocketTest {
    private class Loopback(var data: ByteArray = ByteArray(0), var pos: Int = 0) : EngineSocket.Connection {
        val written = mutableListOf<ByteArray>()
        var closed = false
        override fun write(bytes: ByteArray) { written.add(bytes.copyOf()); data = ExternalEngine.encode("pong"); pos = 0 }
        override fun readExactly(n: Int): ByteArray? { if (pos + n > data.size) return null; val out = data.copyOfRange(pos, pos + n); pos += n; return out }
        override fun close() { closed = true }
        override fun isAlive(): Boolean = !closed
    }
    @Test fun roundtrip() {
        val conn = Loopback()
        val client = EngineSocket.Client(object : EngineSocket.Connector { override fun connect(h: String, p: Int) = conn })
        assertTrue(client.connect("127.0.0.1", 9999))
        assertEquals("pong", client.send("ping"))
        assertTrue(client.ping())
        client.close()
        assertTrue(conn.closed)
    }
    @Test fun badHostRejected() {
        val client = EngineSocket.Client(object : EngineSocket.Connector { override fun connect(h: String, p: Int): EngineSocket.Connection? = null })
        assertFalse(client.connect("", 80))
        assertFalse(client.connect("host", 80))
    }
@Test fun handshakeThenEcho() {
        val frames = mutableListOf<ByteArray>()
        var call = 0
        val conn = object : EngineSocket.Connection {
            var closed = false
            var data: ByteArray = ByteArray(0)
            var pos = 0
            override fun write(bytes: ByteArray) {
                frames.add(bytes.copyOf())
                call++
                data = if (call == 1) ExternalEngine.encode("OK version=1 capabilities=engine") else ExternalEngine.encode("pong")
                pos = 0
            }
            override fun readExactly(n: Int): ByteArray? { if (pos + n > data.size) return null; val out = data.copyOfRange(pos, pos + n); pos += n; return out }
            override fun close() { closed = true }
            override fun isAlive(): Boolean = !closed
        }
        val client = EngineSocket.Client(object : EngineSocket.Connector { override fun connect(h: String, p: Int) = conn })
        assertTrue(client.connect("127.0.0.1", 9999))
        assertEquals("pong", client.sendWithHandshake("tok", "ping"))
        assertEquals(2, frames.size)
        client.close()
    }

    @Test fun handshakeErrFails() {
        var call = 0
        val conn = object : EngineSocket.Connection {
            var closed = false
            var data: ByteArray = ByteArray(0)
            var pos = 0
            override fun write(bytes: ByteArray) {
                call++
                data = ExternalEngine.encode("ERR denied")
                pos = 0
            }
            override fun readExactly(n: Int): ByteArray? { if (pos + n > data.size) return null; val out = data.copyOfRange(pos, pos + n); pos += n; return out }
            override fun close() { closed = true }
            override fun isAlive(): Boolean = !closed
        }
        val client = EngineSocket.Client(object : EngineSocket.Connector { override fun connect(h: String, p: Int) = conn })
        assertTrue(client.connect("127.0.0.1", 9999))
        assertNull(client.sendWithHandshake("bad", "ping"))
    }

    /**
     * EXT-P2-1：三处空 catch 吞异常须落日志（与 close() 的 P1-6 口径一致）。
     * 注入捕获镜像的测试核心，异常路径返回 null 的同时镜像须收到对应事件
     * （含异常原样）；用后复位核心，不污染同 JVM 的其他测试。
     */
    private data class Logged(
        val level: DiagLevel,
        val tag: String,
        val event: String,
        val throwable: Throwable?,
    )

    private fun withCapturingLog(block: (MutableList<Logged>) -> Unit) {
        val dir = Files.createTempDirectory("engine-socket-log-test").toFile()
        val logged = mutableListOf<Logged>()
        val core = DiagLogCore(
            dir,
            mirror = DiagLogCore.Mirror { level, tag, event, _, throwable ->
                logged += Logged(level, tag, event, throwable)
            },
        )
        DiagLog.setCoreForTest(core)
        try {
            block(logged)
        } finally {
            DiagLog.setCoreForTest(null)
            core.close()
        }
    }

    private fun throwingConnection(boom: RuntimeException): EngineSocket.Connection =
        object : EngineSocket.Connection {
            override fun write(bytes: ByteArray) { throw boom }
            override fun readExactly(n: Int): ByteArray? = null
            override fun close() {}
            override fun isAlive(): Boolean = true
        }

    private fun connectedClient(conn: EngineSocket.Connection): EngineSocket.Client {
        val client = EngineSocket.Client(
            object : EngineSocket.Connector { override fun connect(h: String, p: Int) = conn },
        )
        assertTrue(client.connect("127.0.0.1", 9999))
        return client
    }

    @Test fun sendFailureIsLoggedNotSwallowed() {
        withCapturingLog { logged ->
            val boom = RuntimeException("write boom")
            val client = connectedClient(throwingConnection(boom))
            assertNull(client.send("ping"))
            val hit = logged.firstOrNull { it.tag == "engine-link" && it.event == "engine_send_failed" }
            assertNotNull("send 异常须落日志", hit)
            assertEquals(boom, hit!!.throwable)
        }
    }

    @Test fun handshakeFailureIsLoggedNotSwallowed() {
        withCapturingLog { logged ->
            val boom = RuntimeException("hello boom")
            val client = connectedClient(throwingConnection(boom))
            assertNull(client.sendWithHandshake("tok", "ping"))
            val hit = logged.firstOrNull { it.tag == "engine-link" && it.event == "engine_handshake_failed" }
            assertNotNull("握手异常须落日志", hit)
            assertEquals(boom, hit!!.throwable)
        }
    }

    @Test fun connectFailureIsLoggedNotSwallowed() {
        withCapturingLog { logged ->
            // 端口 -1：InetSocketAddress 构造即抛 IllegalArgumentException
            //（落在 try 内），不走网络——本沙箱透明代理会接纳一切 TCP
            // 建连（含 127.0.0.1:1），“连关闭端口”在此触发不了失败路径。
            assertNull(EngineSocket.TcpConnector().connect("127.0.0.1", -1, 100))
            val hit = logged.firstOrNull { it.tag == "engine-link" && it.event == "engine_connect_failed" }
            assertNotNull("建连异常须落日志", hit)
            assertNotNull(hit!!.throwable)
        }
    }

    // G7-P3-2：TcpConnector／Client 只接回环，非回环在建 Socket 之前拒绝。

    @Test fun isLoopbackHost_onlyLiteralLoopback() {
        assertTrue(EngineSocket.isLoopbackHost("127.0.0.1"))
        assertTrue(EngineSocket.isLoopbackHost("::1"))
        assertFalse(EngineSocket.isLoopbackHost("localhost"))
        assertFalse(EngineSocket.isLoopbackHost("192.168.1.1"))
        assertFalse(EngineSocket.isLoopbackHost("8.8.8.8"))
        assertFalse(EngineSocket.isLoopbackHost(""))
    }

    @Test fun tcpConnector_nonLoopback_returnsNullWithoutSocket() {
        withCapturingLog { logged ->
            // 守卫在 new Socket() 之前：沙箱代理接纳一切 TCP 也不影响本断言。
            assertNull(EngineSocket.TcpConnector().connect("8.8.8.8", 9999, 100))
            assertNull(EngineSocket.TcpConnector().connect("192.168.1.1", 9999, 100))
            assertNull(EngineSocket.TcpConnector().connect("localhost", 9999, 100))
            val hit = logged.firstOrNull { it.tag == "engine-link" && it.event == "engine_connect_non_loopback" }
            assertNotNull("非回环拒绝须落日志", hit)
        }
    }

    @Test fun client_nonLoopback_doesNotCallConnector() {
        var calls = 0
        val recording = object : EngineSocket.Connector {
            override fun connect(h: String, p: Int): EngineSocket.Connection? {
                calls++
                return null
            }
        }
        val client = EngineSocket.Client(recording)
        assertFalse(client.connect("192.168.1.1", 9999))
        assertEquals(0, calls)
    }

    @Test fun client_loopbackIpv6_passesGuardToConnector() {
        var calls = 0
        val conn = Loopback()
        val recording = object : EngineSocket.Connector {
            override fun connect(h: String, p: Int): EngineSocket.Connection? {
                calls++
                return conn
            }
        }
        val client = EngineSocket.Client(recording)
        assertTrue(client.connect("::1", 9999))
        assertEquals(1, calls)
        client.close()
    }
}
