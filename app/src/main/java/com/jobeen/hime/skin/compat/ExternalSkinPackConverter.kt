// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.compat.cskin.parseCskinColor
import com.jobeen.hime.skin.engine.CleanSkinEngine
import com.jobeen.hime.skin.store.SkinSnapshotFactory

/**
 * 接口壳（feat/clean-skin-engine）：旧转换器本体已删除，键盘皮肤
 * 转换路径已断开。仅保留设置页（禁动区 ui/screen）引用的
 * [isExternalPack] 嗅探与颜色/图标纯函数，全部转调原生直读引擎，
 * 不产生任何转换产物、不静默回落。
 */
object ExternalSkinPackConverter {

    const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024

    /** 是否为原生直读皮肤包结构（config.yaml + light//dark/ 布局）。 */
    fun isExternalPack(bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > MAX_ARCHIVE_BYTES) return false
        val names = SkinSnapshotFactory.cskinEntryNames(bytes) ?: return false
        return SkinSnapshotFactory.isCskinStructure(names)
    }

    internal fun parseColor(raw: String?): Int? = parseCskinColor(raw)

    fun mapSystemImage(name: String): String? = CleanSkinEngine.mapSystemImage(name)
}
