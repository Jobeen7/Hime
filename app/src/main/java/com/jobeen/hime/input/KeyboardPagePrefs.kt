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
/**
 * 旧三滑杆存量迁移（纯函数）：旧语义 0=100%（跟随默认）、1–29
 * 消费时钳到 30%、30–100 原值，非单调。新语义存真实百分比
 * 30–100、默认 100，滑杆位置与百分比单调对应；迁移按原消费值
 * 保留，旧 0→100、旧 1–29→30、旧 30–100→原值。
 */
internal fun migrateLegacyFontPercent(legacy: Int?): Int = when {
    legacy == null || legacy <= 0 -> 100
    legacy < 30 -> 30
    else -> legacy.coerceAtMost(100)
}

object KeyboardPagePrefs {
    const val KEY_PREEDIT_FONT_PERCENT = "kb_page.preedit_font_percent"
    const val KEY_INDEX_FONT_PERCENT = "kb_page.index_font_percent"
    const val KEY_COMMENT_FONT_PERCENT = "kb_page.comment_font_percent"
    private const val KEY_PREEDIT_OPACITY = "kb_page.preedit_opacity"
    private const val KEY_INDEX_OPACITY = "kb_page.index_opacity"
    private const val KEY_COMMENT_OPACITY = "kb_page.comment_opacity"
    const val FONT_PERCENT_MIN = 30
    const val FONT_PERCENT_MAX = 100
    const val FONT_PERCENT_DEFAULT = 100
    const val KEY_DISPLAY_VERTICAL = "kb_page.candidate_display_vertical"
    const val KEY_CARET = "kb_page.caret"
    const val KEY_SWIPE_PREEDIT_CURSOR = "kb_page.swipe_preedit_cursor"
    const val KEY_KEY_BUBBLE = "kb_page.key_bubble"
    const val KEY_SHIFT_LOCK = "kb_page.shift_lock"
    const val KEY_KEYBOARD_LOG = "kb_page.keyboard_log"

    private fun prefs(context: Context) =
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)

    private fun fontPercent(context: Context, key: String, legacyKey: String): Int {
        val p = prefs(context)
        if (p.contains(key)) {
            return p.getInt(key, FONT_PERCENT_DEFAULT)
                .coerceIn(FONT_PERCENT_MIN, FONT_PERCENT_MAX)
        }
        val migrated = migrateLegacyFontPercent(
            if (p.contains(legacyKey)) p.getInt(legacyKey, 0) else null,
        )
        p.edit {
            putInt(key, migrated)
            remove(legacyKey)
        }
        return migrated
    }

    private fun setFontPercent(context: Context, key: String, value: Int) {
        prefs(context).edit {
            putInt(key, value.coerceIn(FONT_PERCENT_MIN, FONT_PERCENT_MAX))
        }
    }

    fun preeditFontPercent(context: Context): Int =
        fontPercent(context, KEY_PREEDIT_FONT_PERCENT, KEY_PREEDIT_OPACITY)
    fun setPreeditFontPercent(context: Context, value: Int) =
        setFontPercent(context, KEY_PREEDIT_FONT_PERCENT, value)

    fun indexFontPercent(context: Context): Int =
        fontPercent(context, KEY_INDEX_FONT_PERCENT, KEY_INDEX_OPACITY)
    fun setIndexFontPercent(context: Context, value: Int) =
        setFontPercent(context, KEY_INDEX_FONT_PERCENT, value)

    fun commentFontPercent(context: Context): Int =
        fontPercent(context, KEY_COMMENT_FONT_PERCENT, KEY_COMMENT_OPACITY)
    fun setCommentFontPercent(context: Context, value: Int) =
        setFontPercent(context, KEY_COMMENT_FONT_PERCENT, value)

    private const val KEY_DISPLAY_MODE_MIGRATED = "kb_page.candidate_display_mode_migrated_v2"

    /**
     * 存量迁移（2026-12-21）：旧名「纵向显示」实为候选整块展开遮键盘，
     * 名实相反且真机误开后打字/删除/收起全被遮挡。改名「展开面板」后
     * 一次性复位为候选条，用户可在设置里重新选展开面板；只迁一次。
     */
    fun isDisplayVertical(context: Context): Boolean {
        val p = prefs(context)
        if (!p.getBoolean(KEY_DISPLAY_MODE_MIGRATED, false)) {
            p.edit {
                putBoolean(KEY_DISPLAY_VERTICAL, false)
                putBoolean(KEY_DISPLAY_MODE_MIGRATED, true)
            }
            return false
        }
        return p.getBoolean(KEY_DISPLAY_VERTICAL, false)
    }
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

    fun isShiftLockEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_SHIFT_LOCK, true)
    fun setShiftLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_SHIFT_LOCK, enabled) }
    }

    fun isKeyboardLogEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_KEYBOARD_LOG, false)
    fun setKeyboardLogEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_KEYBOARD_LOG, enabled) }
    }
}
