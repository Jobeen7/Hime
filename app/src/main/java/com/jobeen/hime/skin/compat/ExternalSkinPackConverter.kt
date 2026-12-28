// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import android.graphics.Color

/**
 * 接口壳：旧转换器本体已删除。仅保留设置页引用的嗅探与颜色
 * 纯函数。嗅探口径为 YAML 主题（preset_keys / color_schemes）
 * 与 .bds 皮肤包（zip 内含 .ini 布局），不产生转换产物、
 * 不静默回落；命中后由皮肤导入链处理。
 */
object ExternalSkinPackConverter {

    const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024

    fun isExternalPack(bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > MAX_ARCHIVE_BYTES) return false
        val head = bytes.take(8192).toByteArray().toString(Charsets.UTF_8)
        if (head.contains("preset_keys:") || head.contains("color_schemes:")) return true
        // .bds：zip 容器，中央目录含 ini 布局文件。
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            val tail = bytes.takeLast(65536).toByteArray().toString(Charsets.ISO_8859_1)
            if (tail.contains(".ini") && tail.contains("skin", ignoreCase = true)) return true
        }
        return false
    }

    internal fun parseColor(raw: String?): Int? {
        if (raw.isNullOrEmpty()) return null
        return runCatching { Color.parseColor(raw) }.getOrNull()
    }

    fun mapSystemImage(name: String): String? = name.takeIf { it.isNotEmpty() }
}
