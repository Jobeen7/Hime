// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.data.manager.KeyboardManager

/**
 * 输入行为偏好（外部皮肤「输入行为」页口径）：
 *
 * - doubleSpacePeriod：双击空格输入句号（默认开）。
 * - spaceBetweenCjkDigit：中文与数字间添加空格（默认关）。
 * - spaceBetweenCjkLatin：中文与英文间添加空格（默认关）。
 * - returnToMainKeyboard：非符号键盘上屏下列符号后返回主键盘（默认开）。
 * - returnSymbols：触发返回主键盘的符号集合。
 * - correctionDynamicArea / correctionHotStrength / correctionDebug：
 *   「纠错」页的动态按键区、热区强度（0 轻 / 1 标准 / 2 强）、调试模式。
 */
object InputBehaviorPrefs {
    private const val KEY_DOUBLE_SPACE_PERIOD = "input_behavior.double_space_period"
    private const val KEY_SPACE_CJK_DIGIT = "input_behavior.space_cjk_digit"
    private const val KEY_SPACE_CJK_LATIN = "input_behavior.space_cjk_latin"
    private const val KEY_RETURN_TO_MAIN = "input_behavior.return_to_main_keyboard"
    private const val KEY_RETURN_SYMBOLS = "input_behavior.return_symbols"
    private const val KEY_CORRECTION_DYNAMIC_AREA = "input_behavior.correction_dynamic_area"
    private const val KEY_CORRECTION_HOT_STRENGTH = "input_behavior.correction_hot_strength"
    private const val KEY_CORRECTION_DEBUG = "input_behavior.correction_debug"

    val DEFAULT_RETURN_SYMBOLS: List<String> =
        listOf(",", ":", ";", "#", "，", "。", "：", "、", "；")

    private fun prefs(context: Context) =
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)

    fun isDoubleSpacePeriodEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DOUBLE_SPACE_PERIOD, true)

    fun setDoubleSpacePeriodEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_DOUBLE_SPACE_PERIOD, enabled) }
    }

    fun isSpaceBetweenCjkDigitEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPACE_CJK_DIGIT, false)

    fun setSpaceBetweenCjkDigitEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_SPACE_CJK_DIGIT, enabled) }
    }

    fun isSpaceBetweenCjkLatinEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPACE_CJK_LATIN, false)

    fun setSpaceBetweenCjkLatinEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_SPACE_CJK_LATIN, enabled) }
    }

    fun isReturnToMainKeyboardEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_RETURN_TO_MAIN, true)

    fun setReturnToMainKeyboardEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_RETURN_TO_MAIN, enabled) }
    }

    fun returnSymbols(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_RETURN_SYMBOLS, null) ?: return DEFAULT_RETURN_SYMBOLS
        return raw.split("\u0001").filter { it.isNotEmpty() }
    }

    fun setReturnSymbols(context: Context, symbols: List<String>) {
        prefs(context).edit { putString(KEY_RETURN_SYMBOLS, symbols.joinToString("\u0001")) }
    }

    fun isCorrectionDynamicAreaEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CORRECTION_DYNAMIC_AREA, true)

    fun setCorrectionDynamicAreaEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_CORRECTION_DYNAMIC_AREA, enabled) }
    }

    fun correctionHotStrength(context: Context): Int =
        prefs(context).getInt(KEY_CORRECTION_HOT_STRENGTH, 1)

    fun setCorrectionHotStrength(context: Context, strength: Int) {
        prefs(context).edit { putInt(KEY_CORRECTION_HOT_STRENGTH, strength) }
    }

    fun isCorrectionDebugEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CORRECTION_DEBUG, false)

    fun setCorrectionDebugEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_CORRECTION_DEBUG, enabled) }
    }
}
