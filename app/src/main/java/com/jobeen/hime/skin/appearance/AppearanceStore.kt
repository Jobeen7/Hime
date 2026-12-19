// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.appearance

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.data.App
import com.jobeen.hime.skin.model.SkinStyle

/**
 * 当前生效的外观：哪个预设 / 壁纸配色正在键盘上。
 *
 * 存储分两层：
 * - 偏好文件 `skin_library` 的键 [KEY_ACTIVE_ID]：只存激活 id（null = 未激活，
 *   走内置主题）。与颜色模式同文件，输入法服务已监听该文件，id 变化即经
 *   `onConfigChanged` 触发键盘配色刷新（见 KeyboardWindowView）。
 * - 覆盖层文件（见 SkinOverlayStore）：激活样式的实际内容。预设的基线在代码里，
 *   壁纸样式以完整样式写进 `skins/wallpaper/overrides/wallpaper.json`。
 *
 * 解析只发生在键盘配色刷新路径（非按键热路径）；任何失败都返回 null，
 * 调用方回落内置主题，键盘永不因外观失败而无样式可用。
 */
object AppearanceStore {

    /** 与 SkinLibraryPrefs / SkinColorMode 同偏好文件（服务已监听）。 */
    const val PREFS_NAME: String = "skin_library"

    /** 激活外观 id 的键；onConfigChanged 凭此键触发配色刷新。 */
    const val KEY_ACTIVE_ID: String = "appearance_active_id"

    fun getActiveId(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_ID, null)

    /** 激活（id）或恢复默认（null）。apply 写盘，服务监听随即触发键盘刷新。 */
    fun setActiveId(context: Context, id: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            if (id == null) remove(KEY_ACTIVE_ID) else putString(KEY_ACTIVE_ID, id)
        }
    }

    /** 激活 id 的基线样式：预设取预设表，壁纸取空样式（覆盖层即自身）。 */
    private fun baseStyleFor(id: String): SkinStyle? = when (id) {
        AppearancePresets.WALLPAPER_ID -> SkinStyle.EMPTY
        else -> AppearancePresets.byId(id)?.style
    }

    /** 当前生效样式：基线 + 覆盖层深合并；未激活或任何失败返回 null。 */
    fun resolveActiveStyle(context: Context): SkinStyle? {
        val activeId = getActiveId(context) ?: return null
        val base = baseStyleFor(activeId) ?: return null
        return runCatching {
            val libraryDir = App.skinLibraryDir
            val overlay = SkinOverlayStore.readOverlayJson(libraryDir, activeId, activeId)
            AppearanceJsonMerge.resolveStyle(base, overlay)
        }.getOrNull()
    }
}
