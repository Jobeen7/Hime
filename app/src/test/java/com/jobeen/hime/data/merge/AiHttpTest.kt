// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class AiHttpTest {
    private class Ok : AiHttp.Client { override fun send(r: AiHttp.Request) = AiHttp.Response(true, " ok ", 200) }
    private class Flaky(var n: Int = 0) : AiHttp.Client { override fun send(r: AiHttp.Request) = if (++n < 2) AiHttp.Response(false, "", 503) else AiHttp.Response(true, "ok", 200) }
    private class NotFound(var calls: Int = 0) : AiHttp.Client { override fun send(r: AiHttp.Request) = AiHttp.Response(false, "", 404).also { calls++ } }
    @Test fun validate() { assertNotNull(AiHttp.validate(AiHttp.Request("http://x", "hi", 64))); assertNull(AiHttp.validate(AiHttp.Request("https://x", "hi", 64))) }
    @Test fun lanAllowed() {
        assertNull(AiHttp.validate(AiHttp.Request("http://localhost:8000", "hi", 64)))
        assertNull(AiHttp.validate(AiHttp.Request("http://127.0.0.1:11434", "hi", 64)))
        assertNull(AiHttp.validate(AiHttp.Request("http://192.168.1.8/v1", "hi", 64)))
        assertNull(AiHttp.validate(AiHttp.Request("http://10.0.0.5", "hi", 64)))
        assertNull(AiHttp.validate(AiHttp.Request("http://172.16.9.9", "hi", 64)))
        assertNull(AiHttp.validate(AiHttp.Request("http://172.31.255.1", "hi", 64)))
    }
    @Test fun lanRejected() {
        assertNotNull(AiHttp.validate(AiHttp.Request("http://172.32.0.1", "hi", 64)))
        assertNotNull(AiHttp.validate(AiHttp.Request("http://8.8.8.8", "hi", 64)))
        assertNotNull(AiHttp.validate(AiHttp.Request("http://example.com", "hi", 64)))
        assertNotNull(AiHttp.validate(AiHttp.Request("ftp://127.0.0.1", "hi", 64)))
    }
    @Test fun retry() { assertTrue(AiHttp.withRetry(Flaky(), AiHttp.Request("https://x", "hi", 64)).ok) }
    @Test fun fourxxNoRetry() {
        val c = NotFound()
        val r = AiHttp.withRetry(c, AiHttp.Request("https://x", "hi", 64))
        assertFalse(r.ok); assertEquals(1, c.calls)
    }
    @Test fun ok() { assertTrue(AiHttp.withRetry(Ok(), AiHttp.Request("https://x", "hi", 64)).ok) }
}
