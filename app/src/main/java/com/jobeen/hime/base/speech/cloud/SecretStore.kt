// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech.cloud

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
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
 * - 云语音插件：`cloudvoice_v2_<pluginId 长度>_<pluginId>_<field>`
 *   （经 [SecretStore] 键值口；长度前缀使 id/field 边界无歧义，
 *   旧拼接形态 `cloudvoice_<pluginId>_<field>` 因跨插件碰撞已停读，
 *   存量密钥须重新填写，旧条目在清除/卸载时一并清理）；
 * - AI 服务商 token：`hime_ai`（经 AiTokenCodec 字符串口，落盘在 DB 列）；
 * - WebDAV 密码：`hime_webdav`（经 UserDictPrefs 字符串口，落盘在偏好）；
 * - 剪贴板同步口令：`hime_clipsync`（经 ClipSyncPasswordCodec 字符串口，落盘在偏好）；
 * - 方案下载请求头：`hime_scheme_headers`（经设置页字符串口，落盘在偏好）。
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
            PREFIX + AndroidBase64Codec.encodeToString(body)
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
            val body = AndroidBase64Codec.decode(stored.removePrefix(PREFIX))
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
            val iv = AndroidBase64Codec.decode(parts[0])
            val ciphertext = AndroidBase64Codec.decode(parts[1])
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
        // 旧拼接形态条目已停读（见 aliasFor），清除时一并带走，
        // 不让已作废的密文与旧别名密钥长期残留。
        val legacyAlias = legacyAliasFor(pluginId, field)
        prefs.remove(secretKey(legacyAlias))
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            keyStore.deleteEntry(alias)
            keyStore.deleteEntry(legacyAlias)
        }
    }

    override fun deleteForPlugin(pluginId: String) {
        // 新形态键 secret_cloudvoice_v2_<len>_<pluginId>_<field>：
        // 前缀含长度与完整 id，边界无歧义，不会误删 id 以本 id
        // 加下划线开头的其他插件。旧拼接形态条目已停读作废，
        // 同按旧前缀清理（只销毁已不可读的存量，不影响现行密钥）。
        val newPrefix =
            SECRET_PREF_PREFIX + "cloudvoice_v2_${pluginId.length}_${pluginId}_"
        val legacyPrefix = SECRET_PREF_PREFIX + "cloudvoice_${pluginId}_"
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            for (key in prefs.keys()) {
                // 旧前缀清理须跳过新形态键：id 形如 "v2_3_foo" 的
                // 插件的旧前缀恰与 plugin "foo" 的新键前缀重合，
                // 不跳过会误删 foo 的现行密钥。
                val hit = key.startsWith(newPrefix) ||
                    (key.startsWith(legacyPrefix) && !NEW_FORM_KEY_REGEX.containsMatchIn(key))
                if (!hit) continue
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

    /**
     * 别名编码：pluginId 带长度前缀，id 与 field 的边界唯一确定。
     * 旧形态直接拼接，plugin "foo" 的 field "api_key" 与 plugin
     * "foo_api" 的 field "key" 同名，后装插件能读到先装插件的
     * 密钥并经其声明域名外发。旧条目归属本身不可判定，故不做
     * 读侧迁移（迁移即把碰撞的密钥判给先读到的一方），存量
     * 密钥按未填写处理、由用户重新填写。
     */
    private fun aliasFor(pluginId: String, field: String): String =
        "cloudvoice_v2_${pluginId.length}_${pluginId}_$field"

    private fun legacyAliasFor(pluginId: String, field: String): String =
        "cloudvoice_${pluginId}_$field"

    private fun secretKey(alias: String): String = SECRET_PREF_PREFIX + alias

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val SECRET_PREF_PREFIX = "secret_"
        private val NEW_FORM_KEY_REGEX = Regex("^secret_cloudvoice_v2_\\d+_")
    }
}
