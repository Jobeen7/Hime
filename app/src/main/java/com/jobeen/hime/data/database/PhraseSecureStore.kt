// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.database

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.jobeen.hime.base.speech.cloud.AndroidBase64Codec
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 常用语敏感变量加密：AES-256-GCM + AndroidKeyStore，密文以
 * `enc:v1:` 前缀存进 variables JSON，备份导出只带密文。
 * 旧明文敏感值读时原样返回、下次保存自动加密（迁移）。
 * 加解密失败不回落明文落盘：加密失败抛错由调用方判保存失败。
 */
object PhraseSecureStore {
    private const val ALIAS = "hime_phrase_secure"
    private const val PREFIX = "enc:v1:"

    fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        if (isEncrypted(plain)) return plain
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return PREFIX + AndroidBase64Codec.encodeToString(iv + body)
    }

    fun decrypt(value: String): String {
        if (!isEncrypted(value)) return value
        return runCatching {
            val raw = AndroidBase64Codec.decode(value.removePrefix(PREFIX))
            val iv = raw.copyOfRange(0, 12)
            val body = raw.copyOfRange(12, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        }.getOrDefault("")
    }

    /** 落盘前：敏感变量加密，其余原样。 */
    fun encodeForStorage(variables: List<PhraseVariable>): String =
        PhraseVariables.encode(
            variables.map { v ->
                if (v.isSecure) v.copy(value = encrypt(v.value)) else v
            },
        )

    /** 读出后：敏感变量解密（旧明文原样，保存时迁移加密）。 */
    fun decodeFromStorage(raw: String): List<PhraseVariable> =
        PhraseVariables.decode(raw).map { v ->
            if (v.isSecure) v.copy(value = decrypt(v.value)) else v
        }
}
