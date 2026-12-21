// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * 设置页主题模式的「进程内可变状态」（对齐 Jime 的同名对象）。
 *
 * Hime 旧实现切换主题只写盘，靠 `ImeActivity.onResume` 比对后
 * `recreate()`：在主题页里点一下不会立刻变色，得先退出再回来。
 * 这里加一个版本号让 `ImeTheme` 的调用点订阅：切主题只触发重组，
 * 整棵 Compose 树原地换色，不重建 Activity。
 *
 * 偏好仍落盘在 [AppAppearance] 的 SharedPreferences 里，这里只做
 * 「同进程立刻生效 + 通知重组」。
 */
object AppAppearanceState {

    private var revision by mutableIntStateOf(0)

    /** 读一次版本号即订阅：任何主题切换都会让调用方重组。 */
    fun observe(): Int = revision

    /** 当前模式（读 prefs 并订阅变更）。 */
    fun mode(context: Context): AppAppearanceMode {
        observe()
        return AppAppearance.getMode(context)
    }

    /** 是否动态取色（同样订阅变更）。 */
    fun useDynamicColor(context: Context): Boolean {
        observe()
        return AppAppearance.useDynamicColor(context)
    }

    /** 写盘并通知：不重建 Activity。同步皮肤颜色模式（整链一致）。 */
    fun setMode(context: Context, mode: AppAppearanceMode) {
        AppAppearance.setMode(context, mode)
        com.jobeen.hime.skin.library.SkinLibraryPrefs.setColorModeRaw(
            context, AppAppearance.skinModeFor(mode),
        )
        revision++
    }

    /** 皮肤侧改颜色模式时同步 App 模式（不回写皮肤侧，防递归）。 */
    fun setModeFromSkin(context: Context, skin: com.jobeen.hime.skin.library.SkinColorMode) {
        AppAppearance.setMode(
            context, AppAppearance.appModeFor(skin, AppAppearance.getMode(context)),
        )
        revision++
    }
}
