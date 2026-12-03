// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test

class BackupGcmTest {
    @Test fun passwordRoundtrip() {
        val plain = "password protected".toByteArray(Charsets.UTF_8)
        val enc = BackupGcm.encryptWithPassword("secret-123", plain)!!
        assertTrue(BackupGcm.isNewFormat(enc))
        assertArrayEquals(plain, BackupGcm.decryptWithPassword("secret-123", enc))
        assertArrayEquals(plain, BackupGcm.decryptWithPassword("secret-123".toCharArray(), enc))
    }

    @Test fun passwordWrongFails() {
        val enc = BackupGcm.encryptWithPassword("right", "data".toByteArray(Charsets.UTF_8), BackupGcm.MIN_ITERATIONS)!!
        assertNull(BackupGcm.decryptWithPassword("wrong", enc))
    }

    @Test fun iterationsBounds() {
        assertTrue(BackupGcm.validIterations(BackupGcm.DEFAULT_ITERATIONS))
        assertTrue(BackupGcm.validIterations(BackupGcm.MIN_ITERATIONS))
        assertTrue(BackupGcm.validIterations(BackupGcm.MAX_ITERATIONS))
        assertFalse(BackupGcm.validIterations(9_999))
        assertFalse(BackupGcm.validIterations(2_000_001))
        assertNull(BackupGcm.encryptWithPassword("p", "x".toByteArray(), 9_999))
        assertNull(BackupGcm.encryptWithPassword("p", "x".toByteArray(), 99_000_000))
    }

    @Test fun tamperHeaderIterationsFails() {
        val enc = BackupGcm.encryptWithPassword("pw", "payload".toByteArray(Charsets.UTF_8), BackupGcm.MIN_ITERATIONS)!!
        val tampered = enc.copyOf()
        // 将头部 iterations=10000 的最后一位改 1，仍为合法区间但 AAD 已变，应失败。
        val marker = "iterations=10000".toByteArray(Charsets.UTF_8)
        var idx = -1
        outer@ for (i in 0..(tampered.size - marker.size)) {
            for (j in marker.indices) if (tampered[i + j] != marker[j]) continue@outer
            idx = i
            break
        }
        assertTrue(idx >= 0)
        tampered[idx + marker.size - 1] = '1'.code.toByte()
        assertNull(BackupGcm.decryptWithPassword("pw", tampered))
    }

    @Test fun nonNewFormatRejectedByPasswordApi() {
        // 非新格式包（任意裸字节）一律拒绝：裸 key 接口已删，无旧格式可读。
        val blob = ByteArray(64) { (it + 1).toByte() }
        assertFalse(BackupGcm.isNewFormat(blob))
        assertNull(BackupGcm.decryptWithPassword("pw", blob))
        assertNull(BackupGcm.decryptWithPassword("pw", ByteArray(10)))
    }
}
