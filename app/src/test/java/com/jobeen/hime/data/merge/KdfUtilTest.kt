// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** G2-D4：唯一的 PBKDF2 派生入口 [KdfUtil]——下限、上限、一致性。 */
class KdfUtilTest {

    private val password = "pw".toCharArray()
    private val salt = ByteArray(32) { it.toByte() }

    @Test
    fun iterationsAboveMax_clampedToMax() {
        val high = KdfUtil.deriveKey(password, salt, 99_000_000)!!
        val max = KdfUtil.deriveKey(password, salt, KdfUtil.MAX_ITERATIONS)!!
        assertTrue(max.encoded.contentEquals(high.encoded))
    }

    @Test
    fun customMin_clampsToCallerMin() {
        // 剪贴板同步口径：下限 100_000，rounds=1 与下限同钥。
        val low = KdfUtil.deriveKey(password, salt, 1, minIterations = 100_000)!!
        val min = KdfUtil.deriveKey(password, salt, 100_000, minIterations = 100_000)!!
        assertTrue(min.encoded.contentEquals(low.encoded))
        // 同一输入在备份口径（下限 10_000）下派生结果不同：下限是调用方口径。
        val backupLow = KdfUtil.deriveKey(password, salt, 1)!!
        assertFalse(min.encoded.contentEquals(backupLow.encoded))
    }

    @Test
    fun deterministicAndSized() {
        val a = KdfUtil.deriveKey(password, salt, 10_000)!!
        val b = KdfUtil.deriveKey(password, salt, 10_000)!!
        assertTrue(a.encoded.contentEquals(b.encoded))
        assertEquals(32, a.encoded.size)
        assertFalse(a.encoded.contentEquals(KdfUtil.deriveKey("other".toCharArray(), salt, 10_000)!!.encoded))
        assertFalse(a.encoded.contentEquals(KdfUtil.deriveKey(password, ByteArray(32) { 9 }, 10_000)!!.encoded))
    }

    @Test
    fun sha1Kdf_worksAndDiffersFromSha256() {
        val sha1 = KdfUtil.deriveKey(password, salt, 10_000, "PBKDF2WithHmacSHA1")!!
        val sha256 = KdfUtil.deriveKey(password, salt, 10_000, "PBKDF2WithHmacSHA256")!!
        assertEquals(32, sha1.encoded.size)
        assertFalse(sha1.encoded.contentEquals(sha256.encoded))
    }

    @Test
    fun emptySalt_returnsNull() {
        assertNull(KdfUtil.deriveKey(password, ByteArray(0), 10_000))
    }

    @Test
    fun unknownKdf_returnsNull() {
        assertNull(KdfUtil.deriveKey(password, salt, 10_000, "PBKDF2WithHmacNope"))
    }
}
