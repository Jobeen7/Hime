// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.speech.cloud.PrefsStore
import com.jobeen.hime.base.speech.cloud.SecretStore

/**
 * JS 工具栏插件的设置与密钥存储（F16 管理层：按插件密钥掩码）。
 *
 * 两种值必须分开存放，**这是安全边界而不是风格问题**：
 * - 普通项（模型／端点等）走 [PrefsStore]，键带插件前缀
 *   `v:<pluginId>:<field>`，多个插件共用同一份偏好而不串值；
 *   普通值会随运行入参下发给插件。
 * - 密钥项走 [SecretStore]（每插件每字段独立密钥材料），键带插件前缀，
 *   永远不进 JS 上下文，只在宿主建立联网请求时按字段名取用。
 *
 * 界面显示固定掩码 [MASK]：有已存密钥时编辑框只显示掩码，不把值读回；
 * 用户不动掩码直接保存时不得覆盖或清空已存密钥（见设置页约定）。
 */
object JsPluginSecrets {

    /** 固定掩码：代表“已有密钥”，不含任何密钥内容。 */
    const val MASK = "••••••••"

    enum class SecretState { MISSING, READY, UNAVAILABLE }

    fun secretState(store: SecretStore, pluginId: String, field: String): SecretState =
        if (!store.has(pluginId, field)) SecretState.MISSING
        else if (store.get(pluginId, field) == null) SecretState.UNAVAILABLE else SecretState.READY

    fun hasSecret(store: SecretStore, pluginId: String, field: String): Boolean =
        secretState(store, pluginId, field) == SecretState.READY

    /** 界面显示值：有密钥显示固定掩码，没有显示空串，绝不返回真值。 */
    fun displayValue(store: SecretStore, pluginId: String, field: String): String =
        if (hasSecret(store, pluginId, field)) MASK else ""

    /**
     * 保存或清除密钥，返回是否成功。
     *
     * 加密失败时**不能**当成“用户清空了密钥”处理：那会静默删掉一份本来可用的密钥，
     * 而界面还显示已保存。失败就原样不动并返回 false，由调用方提示用户。
     */
    fun setSecret(store: SecretStore, pluginId: String, field: String, value: String?): Boolean {
        val plain = value?.takeIf { it.isNotEmpty() } ?: return runCatching {
            store.clear(pluginId, field)
            true
        }.getOrDefault(false)
        return runCatching {
            store.put(pluginId, field, plain)
            true
        }.getOrDefault(false)
    }

    fun clearSecret(store: SecretStore, pluginId: String, field: String) {
        runCatching { store.clear(pluginId, field) }
    }

    fun deleteForPlugin(store: SecretStore, pluginId: String) {
        runCatching { store.deleteForPlugin(pluginId) }
    }
}

/** JS 工具栏插件的普通设置项（不含密钥）：按插件分键存放。 */
object JsPluginValues {

    fun valueKey(pluginId: String, field: String) = "v:$pluginId:$field"

    fun values(prefs: PrefsStore, pluginId: String): Map<String, String> {
        val head = "v:$pluginId:"
        val result = LinkedHashMap<String, String>()
        prefs.keys().forEach { key ->
            if (key.startsWith(head)) {
                prefs.getString(key, null)?.let { result[key.substring(head.length)] = it }
            }
        }
        return result
    }

    fun value(prefs: PrefsStore, pluginId: String, field: String): String? =
        prefs.getString(valueKey(pluginId, field), null)

    fun setValue(prefs: PrefsStore, pluginId: String, field: String, value: String?) {
        if (value == null) prefs.remove(valueKey(pluginId, field))
        else prefs.putString(valueKey(pluginId, field), value)
    }
}

/**
 * 工具栏插件的密钥存储：复用 [com.jobeen.hime.base.speech.cloud.KeystoreSecretStore]，
 * 但插件 id 与字段名先做无歧义编码（见 [JsToolbarSecretStore.toolbarId]）——
 * 语音侧别名前缀固定为 `cloudvoice_`，两边共用同一份 Keystore 时不串别名、不串值。
 */
class JsToolbarSecretStore(prefs: PrefsStore) : SecretStore {
    private val delegate = com.jobeen.hime.base.speech.cloud.KeystoreSecretStore(prefs)

    override fun put(pluginId: String, field: String, value: String) =
        delegate.put(toolbarId(pluginId), secretField(field), value)

    override fun get(pluginId: String, field: String): String? =
        delegate.get(toolbarId(pluginId), secretField(field))

    override fun clear(pluginId: String, field: String) =
        delegate.clear(toolbarId(pluginId), secretField(field))

    override fun deleteForPlugin(pluginId: String) =
        delegate.deleteForPlugin(toolbarId(pluginId))

    override fun has(pluginId: String, field: String): Boolean =
        delegate.has(toolbarId(pluginId), secretField(field))

    companion object {
        /**
         * 插件 id 的存储编码：`toolbar~` + id 的 UTF-8 十六进制。
         * delegate 别名形如 `cloudvoice_<id>_<field>`，id 与 field 都可能含
         * `_`，原样拼接会让 (a, b_c) 与 (a_b, c) 撞同一别名、串读他人密钥；
         * 十六进制不含 `_`，拼接无歧义，按 id 前缀删除也只删本插件。
         * `~` 不在云语音插件 id 字符集内，云插件 id 取不到这个命名空间，
         * 两边删密钥互不销毁对方别名。旧编码的存量密钥不迁移：旧别名本身
         * 有歧义，自动认领等于把碰撞的密钥送给先来者，用户需重新填写。
         */
        fun toolbarId(providerId: String): String =
            "toolbar~" + hex(providerId.removePrefix(JsPluginMeta.PROVIDER_ID_PREFIX))

        /** 字段名的存储编码（同 [toolbarId] 的无歧义理由）。 */
        fun secretField(field: String): String = hex(field)

        private fun hex(s: String): String =
            s.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }
    }
}
