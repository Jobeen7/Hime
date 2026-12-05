/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant

import android.content.Context
import okhttp3.HttpUrl

/**
 * 助手共用模型连接（布局／Rime／常驻对话三路共用连接与密钥，
 * 各路历史分开存）。来源：配置助手移植（S1），配置并进 Hime
 * 助手偏好，密钥走现有 Keystore [SecretStore]，不另起一套。
 *
 * 连接本身不含密钥；[revision] 每次保存／清密钥时换新，旧连接
 * 的主机授权随之作废——已审阅的提案不会被换连接后悄悄应用。
 */
data class AssistantConnection(
    val endpoint: String,
    val model: String,
    val protocol: String = "chat",
    val revision: String = "",
)

class AssistantConfigStore(private val store: AssistantKvStore) {

    fun load(): AssistantConnection = AssistantConnection(
        endpoint = store.string(KEY_ENDPOINT).orEmpty(),
        model = store.string(KEY_MODEL).orEmpty(),
        protocol = store.string(KEY_PROTOCOL).ifNullOrBlank { "chat" },
        revision = store.string(KEY_REVISION).orEmpty(),
    )

    /** 空密钥保留已存密钥；清密钥是单独动作（[clearKey]）。保存失败返回 false。 */
    fun save(connection: AssistantConnection, replacement: String?): Boolean {
        AssistantProtocol.endpoint(connection)
        require(connection.model.isNotBlank() && connection.model.length <= 256)
        require(replacement == null || replacement.length <= 4096)
        // 先吊销旧连接，再让新密钥可见：另一路的在途请求不能拿着
        // 旧授权连上新密钥。
        store.putString(KEY_REVISION, java.util.UUID.randomUUID().toString())
        store.putString(KEY_APPROVED, null)
        if (!replacement.isNullOrBlank() && !store.putSecret(replacement)) return false
        store.putString(KEY_ENDPOINT, connection.endpoint.trim())
        store.putString(KEY_MODEL, connection.model.trim())
        store.putString(KEY_PROTOCOL, connection.protocol)
        return true
    }

    fun clearKey() {
        store.putString(KEY_REVISION, java.util.UUID.randomUUID().toString())
        store.putString(KEY_APPROVED, null)
        check(store.putSecret(null))
    }

    fun hasKey(): Boolean = store.hasSecret()

    fun secret(): String? = store.secret()

    private fun approval(connection: AssistantConnection): String =
        connection.revision + "|" + origin(AssistantProtocol.endpoint(connection))

    fun origin(url: HttpUrl): String = "https://" +
        (if (':' in url.host) "[" + url.host + "]" else url.host) +
        (if (url.port == 443) "" else ":" + url.port)

    fun approve(connection: AssistantConnection) {
        check(load() == connection) { "Connection changed" }
        store.putString(KEY_APPROVED, approval(connection))
    }

    fun authorized(connection: AssistantConnection): Boolean =
        load() == connection && store.string(KEY_APPROVED) == approval(connection)

    companion object {
        private const val PREFS_NAME = "assistant_connection"
        private const val KEY_ENDPOINT = "endpoint"
        private const val KEY_MODEL = "model"
        private const val KEY_PROTOCOL = "protocol"
        private const val KEY_REVISION = "revision"
        private const val KEY_APPROVED = "approved"

        /** 生产入口：配置与密钥都放 `assistant_connection`。 */
        fun create(context: Context): AssistantConfigStore =
            AssistantConfigStore(SharedPreferencesAssistantKvStore(context, PREFS_NAME))
    }
}

private fun String?.ifNullOrBlank(default: () -> String): String =
    if (this.isNullOrBlank()) default() else this
