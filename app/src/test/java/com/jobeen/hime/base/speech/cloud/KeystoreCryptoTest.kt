// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 唯一 Keystore 核心的主机单测：只覆盖不碰 Keystore 的纯函数与
 * 主机失败口径。真机往返与迁移真值见仪器测试 SecretStoreMigrationTest。
 */
class KeystoreCryptoTest {

    @Test
    fun isEncrypted_prefixOnly() {
        assertFalse(KeystoreCrypto.isEncrypted(null))
        assertFalse(KeystoreCrypto.isEncrypted(""))
        assertFalse(KeystoreCrypto.isEncrypted("sk-plain"))
        assertFalse(KeystoreCrypto.isEncrypted("enc:v2:AAAA"))
        assertTrue(KeystoreCrypto.isEncrypted("enc:v1:AAAA"))
        assertTrue(KeystoreCrypto.isEncrypted("enc:v1:"))
    }

    @Test
    fun isLegacyFormat_oldEnvelopeDetected() {
        // 旧云端写法 iv:ct，两段均为 Base64（长度为 4 的倍数）
        assertTrue(KeystoreCrypto.isLegacyFormat("aGVsbG8=:d29ybGQ="))
        assertTrue(KeystoreCrypto.isLegacyFormat("AAAAAAAAAAAAAAAAAAAAAA==:AAAAAAAAAAAAAAAAAAAAAAAAAAA="))
        // 新信封不是旧格式
        assertFalse(KeystoreCrypto.isLegacyFormat("enc:v1:AAAA"))
        // 空、无冒号、三段、短段、非法字符都不是旧格式
        assertFalse(KeystoreCrypto.isLegacyFormat(""))
        assertFalse(KeystoreCrypto.isLegacyFormat("no-colon"))
        assertFalse(KeystoreCrypto.isLegacyFormat("a:b:c"))
        assertFalse(KeystoreCrypto.isLegacyFormat("ab:cd"))
        assertFalse(KeystoreCrypto.isLegacyFormat("http://x"))
        assertFalse(KeystoreCrypto.isLegacyFormat("abcd:efg!"))
    }

    @Test
    fun encrypt_empty_isEmpty() {
        assertEquals("", KeystoreCrypto.encrypt("hime_ai", ""))
    }

    @Test
    fun encrypt_plaintext_returnsNullOnHost_keystoreUnavailable() {
        assertNull(KeystoreCrypto.encrypt("hime_ai", "sk-live-secret"))
    }

    @Test
    fun decrypt_empty_isEmpty() {
        assertEquals("", KeystoreCrypto.decrypt("hime_ai", ""))
        assertEquals("", KeystoreCrypto.decryptWithLegacyFallback("hime_ai", ""))
    }

    @Test
    fun decrypt_ciphertext_returnsNullOnHost_keystoreUnavailable() {
        assertNull(KeystoreCrypto.decrypt("hime_ai", "enc:v1:AAAAAAAAAAAAAAAAAAAAAAAAAAA="))
        assertNull(KeystoreCrypto.decryptWithLegacyFallback("hime_ai", "enc:v1:AAAAAAAAAAAAAAAAAAAAAAAAAAA="))
        assertNull(KeystoreCrypto.decryptLegacy("cloudvoice_p1_api_key", "aGVsbG8=:d29ybGQ="))
    }

    @Test
    fun decrypt_plaintext_returnsNull_notPassthrough() {
        // 纯函数 decrypt 不做明文直通（直通是调用方 codec 的职责）
        assertNull(KeystoreCrypto.decrypt("hime_ai", "sk-plain"))
    }
}
