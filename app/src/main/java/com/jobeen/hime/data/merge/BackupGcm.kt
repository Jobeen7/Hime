// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 备份 AES-GCM 真实加解密（JVM 可验证）：密钥 16/24/32 字节，
 * 随机 12 字节 nonce，128 位 tag；封装为 nonce + 密文（含 tag）。
 * 密钥/IV 长度不合规、密文过短、tag 校验失败返回 null，不抛异常上抛存储层。
 *
 * 口令新格式（[encryptWithPassword]/[decryptWithPassword]）：PBKDF2-HMAC-SHA256
 * 派生 256 位密钥，迭代默认 600_000，恢复侧只接受 10_000..2_000_000；
 * 头部 ASCII（HIMEBACKUP1 + iterations + salt + iv）整体作 GCM 的 AAD，
 * 改任一头部参数都会解密失败。
 * 兼容策略：旧格式（裸 key 的 [encrypt]/[decrypt]，无头部）保持可读，
 * 不静默丢老备份；新格式拒绝旧包（无头部返回 null），旧包请走旧接口
 * 解密后用新口令接口重封。调用方应先用 [isNewFormat] 区分。
 */
object BackupGcm {
    const val NONCE_LEN = 12
    const val TAG_BITS = 128
    const val MAX_PLAIN = 8 * 1024 * 1024

    const val DEFAULT_ITERATIONS = 600_000
    const val MIN_ITERATIONS = 10_000
    const val MAX_ITERATIONS = 2_000_000
    const val SALT_LEN = 32
    const val KEY_BITS = 256
    const val NEW_MAGIC = "HIMEBACKUP1\n"
    private const val KDF = "PBKDF2WithHmacSHA256"
    private const val FORMAT_VERSION = 1

    private val secureRandom = SecureRandom()

    fun validKey(keyLen: Int): Boolean = keyLen == 16 || keyLen == 24 || keyLen == 32

    fun validIterations(iterations: Int): Boolean = iterations in MIN_ITERATIONS..MAX_ITERATIONS

    fun isNewFormat(blob: ByteArray): Boolean {
        if (blob.size < NEW_MAGIC.length + TAG_BITS / 8) return false
        val magic = NEW_MAGIC.toByteArray(Charsets.UTF_8)
        for (i in magic.indices) if (blob[i] != magic[i]) return false
        return true
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec? {
        if (!validIterations(iterations) || salt.isEmpty() || password.isEmpty()) return null
        return try {
            val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
            val key = SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
            spec.clearPassword()
            SecretKeySpec(key, "AES")
        } catch (e: Exception) {
            null
        }
    }

    private fun newHeaderBytes(iterations: Int, salt: ByteArray, iv: ByteArray): ByteArray {
        val header = NEW_MAGIC + "version=" + FORMAT_VERSION + "\n" +
            "iterations=" + iterations + "\n" +
            "salt=" + b64Encode(salt) + "\n" +
            "iv=" + b64Encode(iv) + "\n"
        return header.toByteArray(Charsets.UTF_8)
    }

    private data class ParsedHeader(val iterations: Int, val salt: ByteArray, val iv: ByteArray, val headerBytes: ByteArray, val cipherText: ByteArray)

    private fun parseHeader(blob: ByteArray): ParsedHeader? {
        if (!isNewFormat(blob)) return null
        val text = blob.toString(Charsets.UTF_8)
        val lines = text.split("\n")
        if (lines.size < 5 || lines[0] != "HIMEBACKUP1") return null
        var version = -1
        var iterations = -1
        var salt: ByteArray? = null
        var iv: ByteArray? = null
        var headerEndLine = -1
        for (i in lines.indices) {
            val line = lines[i]
            when {
                line.startsWith("version=") -> version = line.removePrefix("version=").toIntOrNull() ?: -1
                line.startsWith("iterations=") -> iterations = line.removePrefix("iterations=").toIntOrNull() ?: -1
                line.startsWith("salt=") -> salt = b64Decode(line.removePrefix("salt="))
                line.startsWith("iv=") -> {
                    iv = b64Decode(line.removePrefix("iv="))
                    headerEndLine = i
                }
            }
        }
        if (headerEndLine < 0 || version != FORMAT_VERSION) return null
        if (!validIterations(iterations) || salt == null || iv == null) return null
        if (salt.size != SALT_LEN || iv.size != NONCE_LEN) return null
        // headerBytes 为 iv 行结尾的换行（含魔术行）起算的字节数。
        val headerTextLen = lines.take(headerEndLine + 1).joinToString("\n") { it } + "\n"
        val headerBytes = headerTextLen.toByteArray(Charsets.UTF_8)
        if (headerBytes.size >= blob.size) return null
        val cipherText = blob.copyOfRange(headerBytes.size, blob.size)
        if (cipherText.size < TAG_BITS / 8) return null
        return ParsedHeader(iterations, salt, iv, headerBytes, cipherText)
    }

    fun encrypt(key: ByteArray, plain: ByteArray): ByteArray? {
        if (!validKey(key.size) || plain.size > MAX_PLAIN) return null
        return try {
            val nonce = ByteArray(NONCE_LEN).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val keySpec = SecretKeySpec(key, "AES")
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, nonce))
            val cipherText = cipher.doFinal(plain)
            nonce + cipherText
        } catch (e: Exception) {
            null
        }
    }

    fun decrypt(key: ByteArray, payload: ByteArray): ByteArray? {
        if (!validKey(key.size) || payload.size < NONCE_LEN + (TAG_BITS / 8)) return null
        return try {
            val nonce = payload.copyOfRange(0, NONCE_LEN)
            val cipherText = payload.copyOfRange(NONCE_LEN, payload.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val keySpec = SecretKeySpec(key, "AES")
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, nonce))
            cipher.doFinal(cipherText)
        } catch (e: Exception) {
            null
        }
    }

    fun encryptWithPassword(password: CharArray, plain: ByteArray, iterations: Int = DEFAULT_ITERATIONS): ByteArray? {
        if (plain.size > MAX_PLAIN || !validIterations(iterations) || password.isEmpty()) return null
        val salt = ByteArray(SALT_LEN).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(NONCE_LEN).also { secureRandom.nextBytes(it) }
        val headerBytes = newHeaderBytes(iterations, salt, iv)
        val keySpec = deriveKey(password, salt, iterations) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(headerBytes)
            headerBytes + cipher.doFinal(plain)
        } catch (e: Exception) {
            null
        }
    }

    fun encryptWithPassword(password: String, plain: ByteArray, iterations: Int = DEFAULT_ITERATIONS): ByteArray? =
        encryptWithPassword(password.toCharArray(), plain, iterations)

    fun decryptWithPassword(password: CharArray, blob: ByteArray): ByteArray? {
        val header = parseHeader(blob) ?: return null
        val keySpec = deriveKey(password, header.salt, header.iterations) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, header.iv))
            cipher.updateAAD(header.headerBytes)
            cipher.doFinal(header.cipherText)
        } catch (e: Exception) {
            null
        }
    }

    fun decryptWithPassword(password: String, blob: ByteArray): ByteArray? =
        decryptWithPassword(password.toCharArray(), blob)

    fun encryptText(key: ByteArray, text: String): String? {
        if (text.length > MAX_PLAIN / 4) return null
        val enc = encrypt(key, text.toByteArray(Charsets.UTF_8)) ?: return null
        return b64Encode(enc)
    }

    private val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private fun b64Encode(data: ByteArray): String {
        val sb = StringBuilder((data.size + 2) / 3 * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
            sb.append(B64[b0 ushr 2])
            sb.append(B64[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            sb.append(if (i + 1 < data.size) B64[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
            sb.append(if (i + 2 < data.size) B64[b2 and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    private fun b64Decode(s: String): ByteArray? {
        val clean = s.trim()
        if (clean.isEmpty() || clean.length % 4 != 0) return null
        val out = ByteArray(clean.length / 4 * 3)
        var o = 0
        var i = 0
        while (i < clean.length) {
            val c0 = B64.indexOf(clean[i]); val c1 = B64.indexOf(clean[i + 1])
            val c2c = clean[i + 2]; val c3c = clean[i + 3]
            val c2 = if (c2c == '=') 0 else B64.indexOf(c2c)
            val c3 = if (c3c == '=') 0 else B64.indexOf(c3c)
            if (c0 < 0 || c1 < 0 || c2 < 0 || c3 < 0) return null
            if (o < out.size) out[o++] = ((c0 shl 2) or (c1 ushr 4)).toByte()
            if (c2c != '=' && o < out.size) out[o++] = (((c1 and 0x0F) shl 4) or (c2 ushr 2)).toByte()
            if (c3c != '=' && o < out.size) out[o++] = (((c2 and 0x03) shl 6) or c3).toByte()
            i += 4
        }
        val pad = clean.takeLast(2).count { it == '=' }
        return if (pad > 0) out.copyOf(out.size - pad) else out
    }

    fun decryptText(key: ByteArray, base64: String): String? {
        if (base64.isBlank()) return null
        val payload = b64Decode(base64) ?: return null
        val plain = decrypt(key, payload) ?: return null
        return plain.toString(Charsets.UTF_8)
    }
}
