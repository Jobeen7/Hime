// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test

class BackupGcmTest {
    private val key = ByteArray(32) { (it + 1).toByte() }

    @Test fun roundtrip() {
        val plain = "hello backup".toByteArray(Charsets.UTF_8)
        val enc = BackupGcm.encrypt(key, plain)!!
        assertTrue(enc.size == BackupGcm.NONCE_LEN + plain.size + 16)
        assertArrayEquals(plain, BackupGcm.decrypt(key, enc))
    }

    @Test fun textRoundtrip() {
        val s = BackupGcm.encryptText(key, "backup-text-123")!!
        assertEquals("backup-text-123", BackupGcm.decryptText(key, s))
    }

    @Test fun nonceRandomized() {
        val plain = "same".toByteArray(Charsets.UTF_8)
        val a = BackupGcm.encrypt(key, plain)!!
        val b = BackupGcm.encrypt(key, plain)!!
        assertFalse(a.contentEquals(b))
        assertArrayEquals(plain, BackupGcm.decrypt(key, a))
        assertArrayEquals(plain, BackupGcm.decrypt(key, b))
    }

    @Test fun tamperFails() {
        val enc = BackupGcm.encrypt(key, "data".toByteArray(Charsets.UTF_8))!!.copyOf()
        enc[enc.size - 1] = (enc[enc.size - 1] + 1).toByte()
        assertNull(BackupGcm.decrypt(key, enc))
    }

    @Test fun wrongKeyFails() {
        val enc = BackupGcm.encrypt(key, "data".toByteArray(Charsets.UTF_8))!!
        assertNull(BackupGcm.decrypt(ByteArray(32) { 9 }, enc))
    }

    @Test fun badKeyLen() {
        assertFalse(BackupGcm.validKey(8))
        assertTrue(BackupGcm.validKey(16))
        assertNull(BackupGcm.encrypt(ByteArray(8), "x".toByteArray()))
    }

    @Test fun shortPayloadNull() {
        assertNull(BackupGcm.decrypt(key, ByteArray(10)))
    }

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

    @Test fun legacyRejectedByPasswordApi() {
        val legacy = BackupGcm.encrypt(key, "old".toByteArray(Charsets.UTF_8))!!
        assertFalse(BackupGcm.isNewFormat(legacy))
        assertNull(BackupGcm.decryptWithPassword("pw", legacy))
        // 旧格式仍能走旧接口解密（不静默丢老备份）。
        assertArrayEquals("old".toByteArray(Charsets.UTF_8), BackupGcm.decrypt(key, legacy))
    }
}
