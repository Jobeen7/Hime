// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.symbol

import android.content.Context
import androidx.core.content.edit

/**
 * 符号栏外观偏好（外部皮肤「符号栏设置」页口径）：
 * 高度（dp）、单元格四向内距（dp）、背景色浅/深、长按提示颜色浅/深、
 * 关闭键在左侧。存在独立的 `symbol_bar` 偏好文件（与符号列表分开）。
 */
object SymbolBarStylePrefs {
    private const val PREFS_NAME = "symbol_bar"
    private const val KEY_HEIGHT = "style.height_dp"
    private const val KEY_PAD_LEFT = "style.pad_left_dp"
    private const val KEY_PAD_RIGHT = "style.pad_right_dp"
    private const val KEY_PAD_TOP = "style.pad_top_dp"
    private const val KEY_PAD_BOTTOM = "style.pad_bottom_dp"
    private const val KEY_BG_DARK = "style.bg_dark"
    private const val KEY_HINT_DARK = "style.hint_dark"
    private const val KEY_CLOSE_LEFT = "style.close_key_left"

    const val DEFAULT_HEIGHT = 44
    const val DEFAULT_PAD = 4
    const val HEIGHT_MIN = 28
    const val HEIGHT_MAX = 80
    const val PAD_MIN = 0
    const val PAD_MAX = 16

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun heightDp(context: Context): Int = prefs(context).getInt(KEY_HEIGHT, DEFAULT_HEIGHT)
    fun setHeightDp(context: Context, value: Int) {
        prefs(context).edit { putInt(KEY_HEIGHT, value.coerceIn(HEIGHT_MIN, HEIGHT_MAX)) }
    }

    fun padLeftDp(context: Context): Int = prefs(context).getInt(KEY_PAD_LEFT, DEFAULT_PAD)
    fun setPadLeftDp(context: Context, value: Int) {
        prefs(context).edit { putInt(KEY_PAD_LEFT, value.coerceIn(PAD_MIN, PAD_MAX)) }
    }

    fun padRightDp(context: Context): Int = prefs(context).getInt(KEY_PAD_RIGHT, DEFAULT_PAD)
    fun setPadRightDp(context: Context, value: Int) {
        prefs(context).edit { putInt(KEY_PAD_RIGHT, value.coerceIn(PAD_MIN, PAD_MAX)) }
    }

    fun padTopDp(context: Context): Int = prefs(context).getInt(KEY_PAD_TOP, DEFAULT_PAD)
    fun setPadTopDp(context: Context, value: Int) {
        prefs(context).edit { putInt(KEY_PAD_TOP, value.coerceIn(PAD_MIN, PAD_MAX)) }
    }

    fun padBottomDp(context: Context): Int = prefs(context).getInt(KEY_PAD_BOTTOM, DEFAULT_PAD)
    fun setPadBottomDp(context: Context, value: Int) {
        prefs(context).edit { putInt(KEY_PAD_BOTTOM, value.coerceIn(PAD_MIN, PAD_MAX)) }
    }

    fun isBgDark(context: Context): Boolean = prefs(context).getBoolean(KEY_BG_DARK, false)
    fun setBgDark(context: Context, dark: Boolean) {
        prefs(context).edit { putBoolean(KEY_BG_DARK, dark) }
    }

    fun isHintDark(context: Context): Boolean = prefs(context).getBoolean(KEY_HINT_DARK, false)
    fun setHintDark(context: Context, dark: Boolean) {
        prefs(context).edit { putBoolean(KEY_HINT_DARK, dark) }
    }

    fun isCloseKeyLeft(context: Context): Boolean = prefs(context).getBoolean(KEY_CLOSE_LEFT, true)
    fun setCloseKeyLeft(context: Context, left: Boolean) {
        prefs(context).edit { putBoolean(KEY_CLOSE_LEFT, left) }
    }
}
