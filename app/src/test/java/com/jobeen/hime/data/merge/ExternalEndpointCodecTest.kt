// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 外部引擎端点落盘形态单测（G7-P1-1，与 ClipSyncPasswordCodecTest 同口径）：
 * - 薄委托：空→空；旧明文直通；密文解密失败→空（绝不把密文当 token 发出去）；
 *   主机上 Keystore 不可用，加密返回 null（调用方不得回退明文）。
 * - encodeStored／decodeStored 纯字符串函数：无 token 原样；明文存量直通；
 *   密文段幂等；Keystore 不可用时有 token 返 null、无 token 不受影响；
 *   非法格式返 null；解密失败去 token、不泄密文。
 * 真机往返（加密→落盘→解密→原值）见仪器测试 SecretStoreMigrationTest。
 */
class ExternalEndpointCodecTest {

    @Test
    fun decrypt_empty_isEmpty() {
        assertEquals("", ExternalEndpointCodec.decryptFromStorage(""))
    }

    @Test
    fun decrypt_legacyPlaintext_passesThrough() {
        assertEquals("old-plain-token", ExternalEndpointCodec.decryptFromStorage("old-plain-token"))
    }

    @Test
    fun decrypt_corruptCiphertext_isEmpty_notCiphertext() {
        assertEquals("", ExternalEndpointCodec.decryptFromStorage("enc:v1:!!!not-base64!!!"))
        assertEquals("", ExternalEndpointCodec.decryptFromStorage("enc:v1:AAAA"))
    }

    @Test
    fun encrypt_empty_isEmpty() {
        assertEquals("", ExternalEndpointCodec.encryptForStorage(""))
    }

    @Test
    fun encrypt_alreadyEncrypted_isIdempotent() {
        val stored = "enc:v1:AAAAAAAAAAAAAAAAAAAAAAAAAAA="
        assertEquals(stored, ExternalEndpointCodec.encryptForStorage(stored))
        assertTrue(stored.startsWith("enc:v1:"))
    }

    @Test
    fun encrypt_plaintext_returnsNullOnHost_keystoreUnavailable() {
        // 主机单测无 AndroidKeyStore：加密返回 null，调用方据此不落盘
        // （不回退明文）；真机上 Keystore 可用，返回密文。
        assertNull(ExternalEndpointCodec.encryptForStorage("live-token"))
    }

    @Test
    fun isEncrypted_prefixOnly() {
        assertFalse(ExternalEndpointCodec.isEncrypted(null))
        assertFalse(ExternalEndpointCodec.isEncrypted(""))
        assertFalse(ExternalEndpointCodec.isEncrypted("plain"))
        assertTrue(ExternalEndpointCodec.isEncrypted("enc:v1:AAAA"))
    }

    @Test
    fun needsAliasMigration_plaintextAndCorrupt_isFalse() {
        assertFalse(ExternalEndpointCodec.needsAliasMigration(""))
        assertFalse(ExternalEndpointCodec.needsAliasMigration("plain-token"))
        // 主机上两路都解不开，恒为 false；真值见仪器测试。
        assertFalse(ExternalEndpointCodec.needsAliasMigration("enc:v1:AAAA"))
        assertFalse(ExternalEndpointCodec.needsAliasMigration("enc:v1:!!!not-base64!!!"))
    }

    @Test
    fun encodeStored_empty_isEmpty() {
        assertEquals("", ExternalEndpointCodec.encodeStored(""))
        assertEquals("", ExternalEndpointCodec.encodeStored("   "))
    }

    @Test
    fun encodeStored_noToken_passesThrough() {
        // 无 token 的端点不受 Keystore 影响，主机上也能保存。
        assertEquals("127.0.0.1:9999", ExternalEndpointCodec.encodeStored("127.0.0.1:9999"))
        assertEquals("127.0.0.1:9999", ExternalEndpointCodec.encodeStored("  127.0.0.1:9999  "))
    }

    @Test
    fun encodeStored_withToken_returnsNullOnHost_keystoreUnavailable() {
        // 有 token 时 Keystore 不可用：整个返回 null，调用方不写盘。
        assertNull(ExternalEndpointCodec.encodeStored("127.0.0.1:9999|secret-token"))
    }

    @Test
    fun encodeStored_invalidFormat_returnsNull() {
        assertNull(ExternalEndpointCodec.encodeStored("not-an-endpoint"))
        assertNull(ExternalEndpointCodec.encodeStored("127.0.0.1"))
        assertNull(ExternalEndpointCodec.encodeStored("127.0.0.1:abc"))
    }

    @Test
    fun encodeStored_emptyToken_normalizesToHostPort() {
        // token 位为空即无 token，归一为 host:port。
        assertEquals("127.0.0.1:9999", ExternalEndpointCodec.encodeStored("127.0.0.1:9999|"))
    }

    @Test
    fun encodeStored_encryptedToken_isIdempotent() {
        // 已是密文的 token 位不二次加密（KeystoreStringCodec 幂等）。
        val stored = "127.0.0.1:9999|enc:v1:AAAAAAAAAAAAAAAAAAAAAAAAAAA="
        assertEquals(stored, ExternalEndpointCodec.encodeStored(stored))
    }

    @Test
    fun decodeStored_empty_isEmpty() {
        assertEquals("", ExternalEndpointCodec.decodeStored(""))
    }

    @Test
    fun decodeStored_noPipe_passesThrough() {
        assertEquals("127.0.0.1:9999", ExternalEndpointCodec.decodeStored("127.0.0.1:9999"))
    }

    @Test
    fun decodeStored_legacyPlaintextToken_passesThrough() {
        // 旧明文存量读侧兼容：原样返回，调用方下次保存时加密回写。
        assertEquals(
            "127.0.0.1:9999|old-plain-token",
            ExternalEndpointCodec.decodeStored("127.0.0.1:9999|old-plain-token"),
        )
    }

    @Test
    fun decodeStored_corruptCiphertext_dropsToken_notCiphertext() {
        // 密文解不开：去 token 位，只剩 host:port，绝不把密文当 token 发出去。
        assertEquals("127.0.0.1:9999", ExternalEndpointCodec.decodeStored("127.0.0.1:9999|enc:v1:AAAA"))
        assertEquals(
            "127.0.0.1:9999",
            ExternalEndpointCodec.decodeStored("127.0.0.1:9999|enc:v1:!!!not-base64!!!"),
        )
    }
}
