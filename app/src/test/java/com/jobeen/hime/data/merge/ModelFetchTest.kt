// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class ModelFetchTest {
    @Test fun allowedHost() { assertTrue(ModelFetch.urlAllowed("https://github.com/Jobeen7/Hime/releases/download/x")) }
    @Test fun evilHostRejected() { assertFalse(ModelFetch.urlAllowed("https://evil.com/x")) }
    @Test fun httpRejected() { assertFalse(ModelFetch.urlAllowed("http://github.com/x")) }
    @Test fun customCdnNeedsExplicitConfirm() {
        assertFalse(ModelFetch.urlAllowedConfirmed("https://cdn.example.com/m.bin", confirmed = false))
        assertTrue(ModelFetch.urlAllowedConfirmed("https://cdn.example.com/m.bin", confirmed = true))
    }
    @Test fun confirmedStillNeedsHttpsAndHost() {
        assertFalse(ModelFetch.urlAllowedConfirmed("http://cdn.example.com/m.bin", confirmed = true))
        assertFalse(ModelFetch.urlAllowedConfirmed("https:///m.bin", confirmed = true))
    }
    @Test fun blockedReasonSpecific() {
        assertNull(ModelFetch.blockedReason("https://github.com/x"))
        assertEquals("SOURCE_NOT_HTTPS", ModelFetch.blockedReason("http://cdn.example.com/x"))
        assertEquals("SOURCE_NOT_WHITELISTED", ModelFetch.blockedReason("https://cdn.example.com/x"))
    }
    @Test fun size() { assertTrue(ModelFetch.sizeAllowed(1000L)); assertFalse(ModelFetch.sizeAllowed(0L)); assertTrue(ModelFetch.sizeAllowed(ModelFetch.MAX_MODEL_BYTES.toLong())); assertFalse(ModelFetch.sizeAllowed(ModelFetch.MAX_MODEL_BYTES.toLong() + 1L)) }
    @Test fun zipSlip() { assertFalse(ModelFetch.entrySafe("../evil")); assertTrue(ModelFetch.entrySafe("a/b.tflite")) }
    @Test fun dest() { assertEquals("models/a/b.tflite", ModelFetch.destFor("a/b.tflite")); assertNull(ModelFetch.destFor("../x")) }
}
