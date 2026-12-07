// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.assistant

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.base.speech.cloud.KeystoreCrypto
import com.jobeen.hime.base.speech.cloud.KeystoreStringCodec

/**
 * 助手核心用的最小键值后端：普通配置字符串＋一把加密密钥。
 *
 * 只要这个小口子，助手核心（连接配置、对话历史）就能在纯 JVM
 * 单测里用内存实现跑，不必为它引入 Robolectric；生产实现走
 * SharedPreferences＋[KeystoreCrypto]（Android Keystore AES-256-GCM，
 * 密钥不出 Keystore）。
 */
interface AssistantKvStore {
    fun string(key: String): String?
    fun putString(key: String, value: String?)
    /** 密钥不存在返回 null；Keystore 不可用时也返回 null（调用方不得回退明文）。 */
    fun secret(): String?
    /** 加密保存失败返回 false（调用方保留旧密钥）；传 null 表示清除。 */
    fun putSecret(value: String?): Boolean
    fun hasSecret(): Boolean
}

/** 生产实现：配置放 [prefsName]，密钥经 [KeystoreCrypto] 加密后放同一文件。 */
class SharedPreferencesAssistantKvStore(
    context: Context,
    prefsName: String,
) : AssistantKvStore {
    private val prefs = context.applicationContext
        .getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override fun string(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String?) {
        prefs.edit { if (value == null) remove(key) else putString(key, value) }
    }

    override fun secret(): String? {
        val stored = prefs.getString(KEY_SECRET, null) ?: return null
        if (stored.isEmpty()) return ""
        // 存量明文不算有密钥（codec 只对密文做回退解密，明文不直通）。
        if (!KeystoreStringCodec.isEncrypted(stored)) return null
        return KeystoreStringCodec.decryptFromStorage(SECRET_ALIAS, stored).ifEmpty { null }
    }

    override fun putSecret(value: String?): Boolean {
        if (value == null) {
            prefs.edit { remove(KEY_SECRET) }
            return true
        }
        val encrypted = KeystoreStringCodec.encryptForStorage(SECRET_ALIAS, value) ?: return false
        prefs.edit { putString(KEY_SECRET, encrypted) }
        return true
    }

    override fun hasSecret(): Boolean {
        val stored = prefs.getString(KEY_SECRET, null) ?: return false
        // 存量明文不算有密钥（KeystoreStringCodec 只对密文做回退解密）。
        if (!KeystoreStringCodec.isEncrypted(stored)) return false
        return KeystoreStringCodec.decryptFromStorage(SECRET_ALIAS, stored).isNotBlank()
    }

    private companion object {
        const val KEY_SECRET = "api_key_encrypted"
        /**
         * 助手密钥的 Keystore 命名空间别名（与 KeystoreCrypto 的 AI_ALIAS 等同列，
         * 用途不同、密钥材料互不串用）。读侧经 decryptWithLegacyFallback 回退旧单别名
         * `hime_secret_store`，G2-D5 前写出的旧密文仍可读。
         */
        const val SECRET_ALIAS = "hime_assistant"
    }
}
