// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.backup

import com.jobeen.hime.data.merge.BackupGcm
import com.jobeen.hime.data.merge.KdfUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1-6：deriveKey 迭代下限收进函数内。iterations=1 时派生结果与
 * 下限（BackupGcm.MIN_ITERATIONS）一致。派生已收进唯一的
 * [KdfUtil]，此处按备份口径（下限 10_000）验同一条性质。
 */
class BackupDeriveKeyFloorTest {

    @Test
    fun iterationsBelowMin_clampedToMin() {
        val password = "pw".toCharArray()
        val salt = ByteArray(32) { it.toByte() }
        val low = KdfUtil.deriveKey(password, salt, 1, "PBKDF2WithHmacSHA256")!!
        val min = KdfUtil.deriveKey(password, salt, BackupGcm.MIN_ITERATIONS, "PBKDF2WithHmacSHA256")!!
        assertTrue(min.encoded.contentEquals(low.encoded))
        assertEquals(32, low.encoded.size)
    }
}
