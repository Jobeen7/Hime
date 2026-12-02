// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

/**
 * JS 工具栏插件导入策略：**不依赖 Android、不依赖 JS 引擎**的纯判定。
 *
 * 单测必须能直接喂一份 meta 就验证“什么算合格插件”，而不是每次去起一个
 * JS 引擎。判定顺序有意如此：先形状（id 能不能用），再能力（语音或工具栏
 * 应用），最后边界（域名）。反过来的话，一个 id 都写错的脚本会先被抱怨
 * “没声明域名”，用户改错地方。
 */
object JsPluginImportPolicy {

    enum class Reason {
        TOO_LARGE,
        LOAD_FAILED,
        NO_PLUGIN,
        NO_CAPABILITY,
        INVALID_ID,
        RESERVED_ID,
        NO_HOSTS,
    }

    /** 内置保留 id：离线语音的身份与内置命名空间，插件不得冒名。 */
    fun isReservedId(id: String): Boolean =
        id == "offline" || id.startsWith("builtin.")

    fun validate(meta: JsPluginMeta, builtInIds: Set<String>): Reason? {
        if (!JsPluginMeta.isValidId(meta.id)) {
            return Reason.INVALID_ID
        }
        if (meta.providerId in builtInIds || isReservedId(meta.id)) {
            return Reason.RESERVED_ID
        }
        val hasToolbarApp = meta.apps.isNotEmpty()
        if (meta.voiceAsr == null && !hasToolbarApp) {
            return Reason.NO_CAPABILITY
        }
        if (meta.hosts.isEmpty() && meta.voiceAsr != null) {
            return Reason.NO_HOSTS
        }
        if (meta.hosts.isEmpty() && meta.apps.any { "network.request" in it.permissions }) {
            return Reason.NO_HOSTS
        }
        return null
    }

    /** 脚本字节数门：超过上限直接拒，不进引擎。 */
    fun checkSize(byteCount: Int): Reason? =
        if (byteCount > JsPluginMeta.MAX_SCRIPT_BYTES) Reason.TOO_LARGE else null
}
