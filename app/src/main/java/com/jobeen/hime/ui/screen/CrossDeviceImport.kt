// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import com.jobeen.hime.data.merge.SchemePresets
import com.jobeen.hime.skin.compat.CrossDeviceJson

/**
 * G11：跨端 JSON 导入的纯决策（布局侧）。
 *
 * 顶部导入按钮先按 [CrossDeviceJson] 解码，失败再走现有 YAML/JSON
 * 导入口；类型不符（外观文档）给警告，不静默走 legacy。
 */
object CrossDeviceImport {

    sealed interface Decision {
        /** 跨端布局文档：暂存，确认对话框点保存才落盘。 */
        data class CrossDevice(val layout: CrossDeviceJson.CrossDeviceLayout) : Decision

        /** 跨端外观文档：在布局页导入是类型不符，只给警告，不落盘。 */
        data object AppearanceMismatch : Decision

        /** 非跨端文档：走现有 YAML/JSON 导入口。 */
        data object Legacy : Decision
    }

    fun decide(text: String): Decision {
        CrossDeviceJson.decodeLayout(text)?.let { return Decision.CrossDevice(it) }
        if (CrossDeviceJson.decodeAppearance(text) != null) return Decision.AppearanceMismatch
        return Decision.Legacy
    }

    /**
     * 现行方案 → wire schemaID：内置取 builtinSchemaId（万象 →
     * wanxiang_lite），外置取 externalSchemaId（雾凇 → rime-ice…），
     * 不在预设目录里的方案 id 原样直通。
     */
    fun wireSchemaIdForScheme(scheme: String): String {
        val preset = SchemePresets.byId(scheme)
        return preset?.builtinSchemaId ?: preset?.externalSchemaId ?: scheme
    }
}
