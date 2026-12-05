// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.assistant

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.base.util.SecretStore

/**
 * 助手核心用的最小键值后端：普通配置字符串＋一把加密密钥。
 *
 * 只要这个小口子，助手核心（连接配置、对话历史）就能在纯 JVM
 * 单测里用内存实现跑，不必为它引入 Robolectric；生产实现走
 * SharedPreferences＋[SecretStore]（Android Keystore AES-256-GCM，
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

/** 生产实现：配置放 [prefsName]，密钥经 [SecretStore] 加密后放同一文件。 */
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
        return SecretStore.decrypt(stored)
    }

    override fun putSecret(value: String?): Boolean {
        if (value == null) {
            prefs.edit { remove(KEY_SECRET) }
            return true
        }
        val encrypted = SecretStore.encrypt(value) ?: return false
        prefs.edit { putString(KEY_SECRET, encrypted) }
        return true
    }

    override fun hasSecret(): Boolean {
        val stored = prefs.getString(KEY_SECRET, null) ?: return false
        // 存量明文不算有密钥（SecretStore.decrypt 对非密文返回 null）。
        return SecretStore.decrypt(stored)?.isNotBlank() == true
    }

    private companion object {
        const val KEY_SECRET = "api_key_encrypted"
    }
}
