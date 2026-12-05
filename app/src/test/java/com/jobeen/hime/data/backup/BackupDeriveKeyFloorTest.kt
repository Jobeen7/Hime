// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.backup

import com.jobeen.hime.data.merge.BackupGcm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1-6：deriveKey 迭代下限收进函数内。iterations=1 时派生结果与
 * 下限（BackupGcm.MIN_ITERATIONS）一致。
 */
class BackupDeriveKeyFloorTest {

    @Test
    fun iterationsBelowMin_clampedToMin() {
        val password = "pw".toCharArray()
        val salt = ByteArray(32) { it.toByte() }
        val low = BackupManager.deriveKey(password, salt, 1, "PBKDF2WithHmacSHA256")
        val min = BackupManager.deriveKey(password, salt, BackupGcm.MIN_ITERATIONS, "PBKDF2WithHmacSHA256")
        assertTrue(min.encoded.contentEquals(low.encoded))
        assertEquals(32, low.encoded.size)
    }
}
