// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 剪贴板同步口令落盘形态换算单测（P1-1，与 AiTokenCodecTest 同口径）：
 * - 读侧：空→空；旧明文直通（存量可读、不丢配置）；密文解密失败→空
 *   （绝不把密文当口令发出去）。
 * - 写侧：空→空；已是密文幂等；主机上 Keystore 是桩、加密返回
 *   null（调用方不得回退明文）。
 * 真机往返（加密→落盘→解密→原值）见仪器测试 SecretStoreMigrationTest。
 */
class ClipSyncPasswordCodecTest {

    @Test
    fun decrypt_empty_isEmpty() {
        assertEquals("", ClipSyncPasswordCodec.decryptFromStorage(""))
    }

    @Test
    fun decrypt_legacyPlaintext_passesThrough() {
        // 存量明文：读侧必须原样可读，丢了就是丢配置；下次保存时加密回写。
        assertEquals("old-plain-password", ClipSyncPasswordCodec.decryptFromStorage("old-plain-password"))
    }

    @Test
    fun decrypt_corruptCiphertext_isEmpty_notCiphertext() {
        assertEquals("", ClipSyncPasswordCodec.decryptFromStorage("enc:v1:!!!not-base64!!!"))
        assertEquals("", ClipSyncPasswordCodec.decryptFromStorage("enc:v1:AAAA"))
    }

    @Test
    fun encrypt_empty_isEmpty() {
        assertEquals("", ClipSyncPasswordCodec.encryptForStorage(""))
    }

    @Test
    fun encrypt_alreadyEncrypted_isIdempotent() {
        val stored = "enc:v1:AAAAAAAAAAAAAAAAAAAAAAAAAAA="
        assertEquals(stored, ClipSyncPasswordCodec.encryptForStorage(stored))
        assertTrue(stored.startsWith("enc:v1:"))
    }

    @Test
    fun encrypt_plaintext_returnsNullOnHost_keystoreUnavailable() {
        // 主机单测无 AndroidKeyStore：加密返回 null，调用方据此不落盘
        // （不回退明文）；真机上 Keystore 可用，返回密文。
        assertNull(ClipSyncPasswordCodec.encryptForStorage("live-secret"))
    }

    @Test
    fun isEncrypted_prefixOnly() {
        assertFalse(ClipSyncPasswordCodec.isEncrypted(null))
        assertFalse(ClipSyncPasswordCodec.isEncrypted(""))
        assertFalse(ClipSyncPasswordCodec.isEncrypted("plain"))
        assertTrue(ClipSyncPasswordCodec.isEncrypted("enc:v1:AAAA"))
    }

    @Test
    fun needsAliasMigration_plaintextAndCorrupt_isFalse() {
        assertFalse(ClipSyncPasswordCodec.needsAliasMigration(""))
        assertFalse(ClipSyncPasswordCodec.needsAliasMigration("plain-password"))
        // 主机上两路都解不开，恒为 false；真值见仪器测试。
        assertFalse(ClipSyncPasswordCodec.needsAliasMigration("enc:v1:AAAA"))
        assertFalse(ClipSyncPasswordCodec.needsAliasMigration("enc:v1:!!!not-base64!!!"))
    }
}
