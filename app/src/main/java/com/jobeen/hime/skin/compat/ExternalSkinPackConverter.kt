// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import android.graphics.Color
import com.jobeen.hime.skin.frontend.FrontendLayoutStore

/**
 * 接口壳：旧转换器本体已删除。仅保留设置页（禁动区 ui/screen）
 * 引用的嗅探与颜色纯函数，嗅探口径改为前端 JSON 布局/弹窗
 * 文档，不产生任何转换产物、不静默回落。
 */
object ExternalSkinPackConverter {

    const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024

    fun isExternalPack(bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > MAX_ARCHIVE_BYTES) return false
        return FrontendLayoutStore.isLayoutBytes(bytes) ||
            FrontendLayoutStore.isPopupBytes(bytes) ||
            FrontendLayoutStore.isToolbarBytes(bytes) ||
            FrontendLayoutStore.isDefinitionsBytes(bytes)
    }

    internal fun parseColor(raw: String?): Int? {
        if (raw.isNullOrEmpty()) return null
        return runCatching { Color.parseColor(raw) }.getOrNull()
    }

    fun mapSystemImage(name: String): String? = name.takeIf { it.isNotEmpty() }
}
