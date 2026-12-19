// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.data.manager.KeyboardManager

/**
 * 键盘设置页（外部皮肤长页口径）中 Hime 侧尚无对应偏好的项：
 * 预编辑字符/候选索引/候选 Comment 字号百分比、候选字显示模式（水平/纵向）、
 * 脱字符、划动调整预编辑光标位置、按键气泡、Shift 状态锁定、键盘日志。
 */
object KeyboardPagePrefs {
    private const val KEY_PREEDIT_OPACITY = "kb_page.preedit_opacity"
    private const val KEY_INDEX_OPACITY = "kb_page.index_opacity"
    private const val KEY_COMMENT_OPACITY = "kb_page.comment_opacity"
    private const val KEY_DISPLAY_VERTICAL = "kb_page.candidate_display_vertical"
    private const val KEY_CARET = "kb_page.caret"
    private const val KEY_SWIPE_PREEDIT_CURSOR = "kb_page.swipe_preedit_cursor"
    private const val KEY_KEY_BUBBLE = "kb_page.key_bubble"
    private const val KEY_SHIFT_LOCK = "kb_page.shift_lock"
    private const val KEY_KEYBOARD_LOG = "kb_page.keyboard_log"

    private fun prefs(context: Context) =
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)

    fun preeditOpacity(context: Context): Int = prefs(context).getInt(KEY_PREEDIT_OPACITY, 0)
    fun setPreeditOpacity(context: Context, value: Int) {
        prefs(context).edit { putInt(KEY_PREEDIT_OPACITY, value.coerceIn(0, 100)) }
    }

    fun indexOpacity(context: Context): Int = prefs(context).getInt(KEY_INDEX_OPACITY, 0)
    fun setIndexOpacity(context: Context, value: Int) {
        prefs(context).edit { putInt(KEY_INDEX_OPACITY, value.coerceIn(0, 100)) }
    }

    fun commentOpacity(context: Context): Int = prefs(context).getInt(KEY_COMMENT_OPACITY, 0)
    fun setCommentOpacity(context: Context, value: Int) {
        prefs(context).edit { putInt(KEY_COMMENT_OPACITY, value.coerceIn(0, 100)) }
    }

    fun isDisplayVertical(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DISPLAY_VERTICAL, false)
    fun setDisplayVertical(context: Context, vertical: Boolean) {
        prefs(context).edit { putBoolean(KEY_DISPLAY_VERTICAL, vertical) }
    }

    fun isCaretEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_CARET, true)
    fun setCaretEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_CARET, enabled) }
    }

    fun isSwipePreeditCursorEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SWIPE_PREEDIT_CURSOR, false)
    fun setSwipePreeditCursorEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_SWIPE_PREEDIT_CURSOR, enabled) }
    }

    fun isKeyBubbleEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_KEY_BUBBLE, true)
    fun setKeyBubbleEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_KEY_BUBBLE, enabled) }
    }

    fun isShiftLockEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_SHIFT_LOCK, false)
    fun setShiftLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_SHIFT_LOCK, enabled) }
    }

    fun isKeyboardLogEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_KEYBOARD_LOG, false)
    fun setKeyboardLogEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_KEYBOARD_LOG, enabled) }
    }
}
