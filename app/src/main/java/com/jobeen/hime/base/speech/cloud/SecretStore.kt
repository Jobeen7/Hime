// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech.cloud

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import timber.log.Timber

/**
 * 全 App 唯一的 Keystore 密钥存储（G2-D5 合并：单别名版已删，并入此处）。
 *
 * 一套加解密核心 [KeystoreCrypto]、一种落盘信封 `enc:v1:<Base64(iv ‖ ct)>`、
 * 一套命名空间别名：用途不同、别名不同，密钥材料互不串用——
 * 字符串形态编解码的唯一实现是 [KeystoreStringCodec]（带 alias 参数），
 * 各调用方只调它，不直接调本对象的加解密函数（旧云端信封迁移除外）；
 * - 云语音插件：`cloudvoice_<pluginId>_<field>`（经 [SecretStore] 键值口）；
 * - AI 服务商 token：`hime_ai`（经 AiTokenCodec 字符串口，落盘在 DB 列）；
 * - WebDAV 密码：`hime_webdav`（经 UserDictPrefs 字符串口，落盘在偏好）；
 * - 剪贴板同步口令：`hime_clipsync`（经 ClipSyncPasswordCodec 字符串口，落盘在偏好）；
 * - 方案下载请求头：`hime_scheme_headers`（经设置页字符串口，落盘在偏好）。
 * - 外部引擎 token：`hime_external`（经 ExternalEndpointCodec 字符串口，落盘在偏好）。
 *
 * 纪律：密钥值只在宿主内解密并即时使用，绝不进脚本、日志、诊断导出；
 * 日志只记别名与操作。Keystore 不可用时加密返回 null、解密返回空，
 * 调用方不得回退到明文落盘（宁可让功能不可用，也不留明文）。
 */
object KeystoreCrypto {
    /** 落盘信封版本前缀：新写一律带此头，调用方据此区分存量明文。 */
    const val PREFIX = "enc:v1:"

    /** 已删单别名版的旧别名：只用于读侧回退与一次性迁移，永不再加密写入。 */
    const val LEGACY_ALIAS = "hime_secret_store"

    /** AI 服务商 token 的命名空间别名（见 AiTokenCodec）。 */
    const val AI_ALIAS = "hime_ai"

    /** 用户词典 WebDAV 密码的命名空间别名（见 UserDictPrefs）。 */
    const val WEBDAV_ALIAS = "hime_webdav"

    /** 剪贴板同步口令的命名空间别名（见 ClipSyncPasswordCodec）。 */
    const val CLIPSYNC_ALIAS = "hime_clipsync"

    /** 方案下载请求头 blob 的命名空间别名（见 SchemaSettingsScreen）。 */
    const val SCHEME_HEADERS_ALIAS = "hime_scheme_headers"

    /** 外部引擎鉴权 token 的命名空间别名（见 ExternalEndpointCodec）。 */
    const val EXTERNAL_ALIAS = "hime_external"

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12

    fun isEncrypted(stored: String?): Boolean = stored?.startsWith(PREFIX) == true

    /**
     * 旧云端信封 `Base64(iv):Base64(ct)`（无版本前缀）：纯字符串判定，
     * 可主机单测。两段须非空、长度为 4 的倍数、只含 Base64 字符——
     * 旧版写出的密文本来就满足这三条。
     */
    fun isLegacyFormat(stored: String): Boolean {
        if (stored.isEmpty() || isEncrypted(stored)) return false
        val parts = stored.split(":")
        if (parts.size != 2) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length % 4 == 0 &&
                part.all { c -> c.isLetterOrDigit() || c == '+' || c == '/' || c == '=' }
        }
    }

    /** 用给定别名加密，返回带前缀的密文串；Keystore 不可用时返回 null。 */
    fun encrypt(alias: String, plain: String): String? {
        if (plain.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(alias))
            val iv = cipher.iv
            require(iv.size == IV_BYTES) { "unexpected GCM IV size ${iv.size}" }
            val body = iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            PREFIX + Base64.encodeToString(body, Base64.NO_WRAP)
        } catch (e: Exception) {
            Timber.w(e, "KeystoreCrypto encrypt failed alias=%s", alias)
            null
        }
    }

    /** 用给定别名解密新信封；空→空、非密文／失败（密钥丢失/损坏）返回 null。 */
    fun decrypt(alias: String, stored: String): String? {
        if (stored.isEmpty()) return ""
        if (!isEncrypted(stored)) return null
        return try {
            val body = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            if (body.size <= IV_BYTES) return null
            val key = getKey(alias) ?: return null
            String(decryptBytes(key, body.copyOfRange(0, IV_BYTES), body.copyOfRange(IV_BYTES, body.size)))
        } catch (e: Exception) {
            Timber.w(e, "KeystoreCrypto decrypt failed alias=%s", alias)
            null
        }
    }

    /** 用给定别名解密旧云端信封；非旧格式／失败返回 null。 */
    fun decryptLegacy(alias: String, stored: String): String? {
        if (!isLegacyFormat(stored)) return null
        return try {
            val parts = stored.split(":")
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val key = getKey(alias) ?: return null
            String(decryptBytes(key, iv, ciphertext))
        } catch (e: Exception) {
            Timber.w(e, "KeystoreCrypto legacy decrypt failed alias=%s", alias)
            null
        }
    }

    /** 新别名解不开时回退到旧别名：旧条目读侧不断，迁移由调用方写回。 */
    fun decryptWithLegacyFallback(alias: String, stored: String): String? =
        decrypt(alias, stored) ?: decrypt(LEGACY_ALIAS, stored)

    private fun decryptBytes(key: SecretKey, iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private val keyLock = Any()

    /**
     * 查/建密钥必须串行：保存密码（主线程）与同步读密码（IO 线程）可能在
     * 某台设备首次使用 Keystore 的瞬间并发走到建密钥，两把同 alias 密钥
     * 互相覆盖会让先加密的密文永久解不开。
     */
    private fun getOrCreateKey(alias: String): SecretKey {
        getKey(alias)?.let { return it }
        synchronized(keyLock) {
            getKey(alias)?.let { return it }
            val generator =
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .setKeySize(256)
                    .build()
            )
            return generator.generateKey()
        }
    }

    /** 解密只查不建：密钥不存在时旧密文本就解不开，建一把新密钥也无用。 */
    private fun getKey(alias: String): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            keyStore.getKey(alias, null) as? SecretKey
        } catch (e: Exception) {
            Timber.w(e, "KeystoreCrypto key lookup failed")
            null
        }
    }
}

/**
 * 插件密钥存储：AndroidKeystore AES-256-GCM，每插件每字段独立别名。
 *
 * 纪律：密钥值只在宿主网络垫片内解密并即时用于组装请求头，
 * 绝不进脚本、日志、诊断导出；日志只记别名与操作。
 */
interface SecretStore {
    fun put(pluginId: String, field: String, value: String)
    fun get(pluginId: String, field: String): String?
    fun clear(pluginId: String, field: String)
    fun deleteForPlugin(pluginId: String)
    fun has(pluginId: String, field: String): Boolean
}

class KeystoreSecretStore(
    private val prefs: PrefsStore,
) : SecretStore {

    override fun put(pluginId: String, field: String, value: String) {
        val alias = aliasFor(pluginId, field)
        val encrypted = KeystoreStringCodec.encryptForStorage(alias, value)
            ?: throw IllegalStateException("cloudVoice secret encrypt failed alias=$alias")
        prefs.putString(secretKey(alias), encrypted)
    }

    override fun get(pluginId: String, field: String): String? {
        val alias = aliasFor(pluginId, field)
        val stored = prefs.getString(secretKey(alias), null) ?: return null
        if (stored.isEmpty()) return ""
        if (KeystoreStringCodec.isEncrypted(stored)) {
            // 新信封：经共享 codec 解（含旧单别名回退）；解不开返回 null，
            // 不把密文当密钥用。旧信封分支见下。
            return KeystoreStringCodec.decryptFromStorage(alias, stored).ifEmpty { null }
        }
        // 一次性迁移：旧信封 `iv:ct` 与新信封同别名同密钥，读出后写回新
        // 信封；写回失败也不丢值——旧条目仍在，下次再试。
        if (!KeystoreCrypto.isLegacyFormat(stored)) return null
        val plain = KeystoreCrypto.decryptLegacy(alias, stored) ?: return null
        KeystoreCrypto.encrypt(alias, plain)?.let { prefs.putString(secretKey(alias), it) }
        return plain
    }

    override fun clear(pluginId: String, field: String) {
        val alias = aliasFor(pluginId, field)
        prefs.remove(secretKey(alias))
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            keyStore.deleteEntry(alias)
        }
    }

    override fun deleteForPlugin(pluginId: String) {
        // 密钥偏好键形如 secret_cloudvoice_<pluginId>_<field>：按前缀一次清干净。
        val prefix = SECRET_PREF_PREFIX + "cloudvoice_${pluginId}_"
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            for (key in prefs.keys()) {
                if (!key.startsWith(prefix)) continue
                prefs.remove(key)
                val alias = key.removePrefix(SECRET_PREF_PREFIX)
                runCatching { keyStore.deleteEntry(alias) }
            }
        } catch (e: Exception) {
            Timber.w("cloudVoice secret delete failed plugin=%s err=%s", pluginId, e.javaClass.simpleName)
        }
    }

    override fun has(pluginId: String, field: String): Boolean =
        prefs.getString(secretKey(aliasFor(pluginId, field)), null) != null

    private fun aliasFor(pluginId: String, field: String): String =
        "cloudvoice_${pluginId}_$field"

    private fun secretKey(alias: String): String = SECRET_PREF_PREFIX + alias

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val SECRET_PREF_PREFIX = "secret_"
    }
}
