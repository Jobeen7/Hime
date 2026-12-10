// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.util

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** DigestUtil 有界摘要（D 批 B-C6 守门）：与无界版同值、超限必触发回调。 */
class DigestUtilBoundedTest {

    @Test
    fun sha256HexBounded_matchesUnboundedWithinLimit() {
        val bytes = "hello hime".toByteArray(Charsets.UTF_8)
        val bounded = DigestUtil.sha256HexBounded(ByteArrayInputStream(bytes), 1024L) {
            throw AssertionError("限内不应触发超限")
        }
        assertEquals(DigestUtil.sha256Hex(bytes), bounded)
    }

    @Test
    fun sha256HexBounded_exactLimitPasses() {
        val bytes = ByteArray(100) { 7 }
        val bounded = DigestUtil.sha256HexBounded(ByteArrayInputStream(bytes), 100L) {
            throw AssertionError("恰达上限不应触发超限")
        }
        assertEquals(DigestUtil.sha256Hex(bytes), bounded)
    }

    @Test
    fun sha256HexBounded_overLimitCallsOnTooLarge() {
        val bytes = ByteArray(101) { 7 }
        try {
            DigestUtil.sha256HexBounded(ByteArrayInputStream(bytes), 100L) {
                throw IllegalStateException("too large")
            }
            fail("超限必须触发 onTooLarge")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("too large"))
        }
    }
}
