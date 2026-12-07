// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.backup

import com.jobeen.hime.base.speech.cloud.JdkBase64Codec
import com.jobeen.hime.data.merge.KdfUtil
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1-D3：两套备份加密栈合一后，唯一留用的 BackupManager JSON 头部
 * 格式的原始字节 API（encryptBytes/decryptBytes）单测。
 * 纯 JVM 可跑：头部字符串拼装、base64 用同包 BackupListF14 的纯
 * Kotlin 实现，不碰 org.json 与 android.util.Base64（两者在 JVM
 * 单测里都是桩）。
 */
class BackupBytesFormatTest {

    private val password = "secret-123".toCharArray()
    private val iterations = KdfUtil.MIN_ITERATIONS

    @Test
    fun passwordRoundtrip() {
        val plain = "password protected".toByteArray(Charsets.UTF_8)
        val enc = BackupManager.encryptBytes(plain, password, iterations, JdkBase64Codec)!!
        assertArrayEquals(plain, BackupManager.decryptBytes(enc, password, JdkBase64Codec))
        assertArrayEquals(plain, BackupManager.decryptBytes(enc, "secret-123".toCharArray(), JdkBase64Codec))
    }

    @Test
    fun wrongPasswordFails() {
        val enc = BackupManager.encryptBytes("data".toByteArray(Charsets.UTF_8), "right".toCharArray(), iterations, JdkBase64Codec)!!
        assertNull(BackupManager.decryptBytes(enc, "wrong".toCharArray(), JdkBase64Codec))
    }

    @Test
    fun iterationsBounds() {
        assertTrue(BackupManager.validIterations(BackupManager.DEFAULT_ITERATIONS))
        assertTrue(BackupManager.validIterations(KdfUtil.MIN_ITERATIONS))
        assertTrue(BackupManager.validIterations(KdfUtil.MAX_ITERATIONS))
        assertFalse(BackupManager.validIterations(9_999))
        assertFalse(BackupManager.validIterations(2_000_001))
        assertNull(BackupManager.encryptBytes("x".toByteArray(), "p".toCharArray(), 9_999, JdkBase64Codec))
        assertNull(BackupManager.encryptBytes("x".toByteArray(), "p".toCharArray(), 99_000_000, JdkBase64Codec))
    }

    @Test
    fun emptyPasswordOrOversizedPlainRejected() {
        assertNull(BackupManager.encryptBytes("x".toByteArray(), CharArray(0), iterations, JdkBase64Codec))
        assertNull(BackupManager.encryptBytes(ByteArray(8 * 1024 * 1024 + 1), password, iterations, JdkBase64Codec))
    }

    @Test
    fun tamperedCiphertextFails() {
        val enc = BackupManager.encryptBytes("payload".toByteArray(Charsets.UTF_8), "pw".toCharArray(), iterations, JdkBase64Codec)!!
        val tampered = enc.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 0x01).toByte()
        assertNull(BackupManager.decryptBytes(tampered, "pw".toCharArray(), JdkBase64Codec))
    }

    @Test
    fun tamperedHeaderFails() {
        // 改头部首字节（JSON 左花括号）与改 iterations 数字：前者解析
        // 失败，后者头部作 AAD、GCM 校验失败，两路都应返回 null。
        val enc = BackupManager.encryptBytes("payload".toByteArray(Charsets.UTF_8), "pw".toCharArray(), iterations, JdkBase64Codec)!!
        val first = enc.copyOf()
        first[0] = (first[0].toInt() xor 0x01).toByte()
        assertNull(BackupManager.decryptBytes(first, "pw".toCharArray(), JdkBase64Codec))
        val text = String(enc, Charsets.UTF_8)
        val marker = "\"iterations\":10000"
        val idx = text.indexOf(marker)
        assertTrue(idx >= 0)
        val second = enc.copyOf()
        second[idx + marker.length - 1] = '1'.code.toByte()
        assertNull(BackupManager.decryptBytes(second, "pw".toCharArray(), JdkBase64Codec))
    }

    @Test
    fun nonJsonBlobRejected() {
        val blob = ByteArray(64) { (it + 1).toByte() }
        assertNull(BackupManager.decryptBytes(blob, "pw".toCharArray(), JdkBase64Codec))
        assertNull(BackupManager.decryptBytes(ByteArray(10), "pw".toCharArray(), JdkBase64Codec))
        // 头部超 4KB 即格式错，不进解析。
        val hugeHeader = ByteArray(5000) { '{'.code.toByte() } + '\n'.code.toByte() + ByteArray(32)
        assertNull(BackupManager.decryptBytes(hugeHeader, "pw".toCharArray(), JdkBase64Codec))
    }

    @Test
    fun headerIsJbkJsonFormat() {
        // 与 .jbk 备份同一头部：首行是 JSON 对象，含 format/version/
        // createdAt/kdf/iterations/salt/iv 七字段。
        val enc = BackupManager.encryptBytes("x".toByteArray(), password, iterations, JdkBase64Codec)!!
        val nl = enc.indexOf('\n'.code.toByte())
        assertTrue(nl > 0)
        val header = String(enc.copyOfRange(0, nl), Charsets.UTF_8)
        assertTrue(header.startsWith("{\"format\":\"hime-backup\",\"version\":1,"))
        assertTrue(header.contains("\"createdAt\":"))
        assertTrue(header.contains("\"kdf\":\"PBKDF2WithHmacSHA"))
        assertTrue(header.contains("\"iterations\":10000"))
        assertTrue(header.contains("\"salt\":\""))
        assertTrue(header.contains("\"iv\":\""))
    }

    @Test
    fun legacyJbkHeaderStillReads() {
        // 存量兼容证明：按旧版 encryptPayload 的做法手拼一个 JSON 头部
        // 包（SHA-1 kdf、低版本设备口径）+ GCM 密文，新 API 必须读出。
        val plain = "legacy payload".toByteArray(Charsets.UTF_8)
        val salt = ByteArray(32) { it.toByte() }
        val iv = ByteArray(12) { (it + 1).toByte() }
        val header = "{\"format\":\"hime-backup\",\"version\":1,\"createdAt\":1700000000000," +
            "\"kdf\":\"PBKDF2WithHmacSHA1\",\"iterations\":10000," +
            "\"salt\":\"" + BackupListF14.b64Encode(salt, JdkBase64Codec) +
            "\",\"iv\":\"" + BackupListF14.b64Encode(iv, JdkBase64Codec) + "\"}"
        val headerBytes = header.toByteArray(Charsets.UTF_8)
        val key = KdfUtil.deriveKey(password, salt, 10_000, "PBKDF2WithHmacSHA1")!!
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(headerBytes)
        val blob = headerBytes + byteArrayOf('\n'.code.toByte()) + cipher.doFinal(plain)
        assertArrayEquals(plain, BackupManager.decryptBytes(blob, password, JdkBase64Codec))
    }
}
