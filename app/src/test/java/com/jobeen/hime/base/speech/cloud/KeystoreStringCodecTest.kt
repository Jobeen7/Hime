// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 共享字符串编解码（G2-N-P2-A）的主机单测：六处同形编解码的唯一实现。
 * 口径与旧的 AiTokenCodec／ClipSyncPasswordCodec 逐字一致（两别名各验一遍，
 * 证明 alias 是唯一的变量）：
 * - 读侧：空→空；旧明文直通（存量可读、不丢配置）；密文解密失败→空
 *   （绝不把密文当口令／token 发出去）。
 * - 写侧：空→空；已是密文幂等；主机上 Keystore 是桩、加密返回
 *   null（调用方不得回退明文）。
 * 真机往返（加密→落盘→解密→原值）与迁移真值见仪器测试
 * SecretStoreMigrationTest。
 */
class KeystoreStringCodecTest {

    private val aliases = listOf(
        KeystoreCrypto.AI_ALIAS,
        KeystoreCrypto.CLIPSYNC_ALIAS,
        KeystoreCrypto.EXTERNAL_ALIAS,
    )

    @Test
    fun decrypt_empty_isEmpty() {
        for (alias in aliases) {
            assertEquals("", KeystoreStringCodec.decryptFromStorage(alias, ""))
        }
    }

    @Test
    fun decrypt_legacyPlaintext_passesThrough() {
        for (alias in aliases) {
            assertEquals(
                "old-plain-value",
                KeystoreStringCodec.decryptFromStorage(alias, "old-plain-value"),
            )
        }
    }

    @Test
    fun decrypt_corruptCiphertext_isEmpty_notCiphertext() {
        for (alias in aliases) {
            assertEquals("", KeystoreStringCodec.decryptFromStorage(alias, "enc:v1:!!!not-base64!!!"))
            assertEquals("", KeystoreStringCodec.decryptFromStorage(alias, "enc:v1:AAAA"))
        }
    }

    @Test
    fun encrypt_empty_isEmpty() {
        for (alias in aliases) {
            assertEquals("", KeystoreStringCodec.encryptForStorage(alias, ""))
        }
    }

    @Test
    fun encrypt_alreadyEncrypted_isIdempotent() {
        val stored = "enc:v1:AAAAAAAAAAAAAAAAAAAAAAAAAAA="
        for (alias in aliases) {
            assertEquals(stored, KeystoreStringCodec.encryptForStorage(alias, stored))
        }
    }

    @Test
    fun encrypt_plaintext_returnsNullOnHost_keystoreUnavailable() {
        for (alias in aliases) {
            assertNull(KeystoreStringCodec.encryptForStorage(alias, "live-secret"))
        }
    }

    @Test
    fun isEncrypted_prefixOnly() {
        assertFalse(KeystoreStringCodec.isEncrypted(null))
        assertFalse(KeystoreStringCodec.isEncrypted(""))
        assertFalse(KeystoreStringCodec.isEncrypted("plain"))
        assertTrue(KeystoreStringCodec.isEncrypted("enc:v1:AAAA"))
    }

    @Test
    fun needsAliasMigration_plaintextAndCorrupt_isFalse() {
        for (alias in aliases) {
            assertFalse(KeystoreStringCodec.needsAliasMigration(alias, ""))
            assertFalse(KeystoreStringCodec.needsAliasMigration(alias, "plain-value"))
            // 主机上两路都解不开，恒为 false；真值（旧别名密文→true、
            // 新别名密文→false）见仪器测试 SecretStoreMigrationTest。
            assertFalse(KeystoreStringCodec.needsAliasMigration(alias, "enc:v1:AAAA"))
            assertFalse(
                KeystoreStringCodec.needsAliasMigration(alias, "enc:v1:!!!not-base64!!!"),
            )
        }
    }
}
