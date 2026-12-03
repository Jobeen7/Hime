// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class EngineLinkTest {
    @Test fun validTarget() {
        assertTrue(EngineLink.validTarget("127.0.0.1", 9000))
        assertFalse(EngineLink.validTarget("", 9000))
        assertFalse(EngineLink.validTarget("127.0.0.1", 80))
        assertFalse(EngineLink.validTarget("bad host", 9000))
    }

    @Test fun readFrameRoundtrip() {
        val frame = ExternalEngine.encode("ping")
        assertEquals("ping", EngineLink.readFrame(ByteArrayInputStream(frame)))
    }

    @Test fun readFrameTruncatedNull() {
        assertNull(EngineLink.readFrame(ByteArrayInputStream(byteArrayOf(0, 0))))
        val frame = ExternalEngine.encode("hello")
        assertNull(EngineLink.readFrame(ByteArrayInputStream(frame.copyOf(frame.size - 2))))
    }

    @Test fun requestBlankNull() {
        assertNull(EngineLink.request(EngineLink.RealSocketFactory, "127.0.0.1", 9999, " "))
    }

    @Test fun loopbackEcho() {
        val server = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 3000
        val port = server.localPort
        val t = Thread {
            server.use { s ->
                val client = s.accept()
                client.soTimeout = 3000
                val req = EngineLink.readFrame(client.getInputStream())
                client.getOutputStream().write(ExternalEngine.encode("echo:" + req))
                client.getOutputStream().flush()
                client.close()
            }
        }
        t.start()
        assertEquals("echo:ping", EngineLink.request(EngineLink.RealSocketFactory, "127.0.0.1", port, "ping"))
        t.join(3000)
    }
@Test fun parseTarget_valid() {
        val t = EngineLink.parseTarget("127.0.0.1:19000")!!
        assertEquals("127.0.0.1", t.host)
        assertEquals(19000, t.port)
        assertNull(t.authToken)
        val t2 = EngineLink.parseTarget("192.168.1.2:19001|secret")!!
        assertEquals("secret", t2.authToken)
    }

    @Test fun parseTarget_invalidNull() {
        assertNull(EngineLink.parseTarget(""))
        assertNull(EngineLink.parseTarget("   "))
        assertNull(EngineLink.parseTarget("127.0.0.1:80"))
        assertNull(EngineLink.parseTarget("bad host:19000"))
        assertNull(EngineLink.parseTarget("127.0.0.1:abc"))
        assertNull(EngineLink.parseTarget("127.0.0.1:19000|" + "x".repeat(300)))
    }

    @Test fun handshakeEcho() {
        val server = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 3000
        val port = server.localPort
        val t = Thread {
            server.use { s ->
                val client = s.accept()
                client.soTimeout = 3000
                val hello = EngineLink.readFrame(client.getInputStream())
                assertNotNull(hello)
                client.getOutputStream().write(ExternalEngine.encode("OK version=1 capabilities=engine"))
                client.getOutputStream().flush()
                val req = EngineLink.readFrame(client.getInputStream())
                assertNotNull(req)
                client.getOutputStream().write(ExternalEngine.encode("echo:" + req))
                client.getOutputStream().flush()
                client.close()
            }
        }
        t.start()
        assertEquals("echo:ping", EngineLink.request(EngineLink.RealSocketFactory, EngineLink.Target("127.0.0.1", port, "tok"), "ping"))
        t.join(3000)
    }

    @Test fun handshakeErrNull() {
        val server = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 3000
        val port = server.localPort
        val t = Thread {
            server.use { s ->
                val client = s.accept()
                client.soTimeout = 3000
                val hello = EngineLink.readFrame(client.getInputStream())
                assertNotNull(hello)
                client.getOutputStream().write(ExternalEngine.encode("ERR bad token"))
                client.getOutputStream().flush()
                client.close()
            }
        }
        t.start()
        assertNull(EngineLink.request(EngineLink.RealSocketFactory, EngineLink.Target("127.0.0.1", port, "bad"), "ping"))
        t.join(3000)
    }
}
