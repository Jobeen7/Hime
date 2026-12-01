// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.data.manager.KeyboardManager

/**
 * 自动标点偏好（E06，Hime 原生实现）。
 *
 * 与主题、Rime 方案无关，改完立即生效，不需要部署、不需要重启。
 *
 * - enabled：总开关（默认关——模型需另下载约 72MB，未装模型时
 *   开关开了也不触发，只提示下载）。
 * - enders：段界字符（默认句末标点 + 换行）。
 * - fallbackHanzi：「≥N 汉字无标点」兜底的阈值（默认 60；0 = 关闭兜底）。
 * - minHanzi／maxHanzi：送模型一段的最少／最多汉字数（默认 2／200；
 *   超长段只取尾部 maxHanzi 个汉字送模型）。
 */
data class AutoPunctSettings(
    val enabled: Boolean = false,
    val enders: Set<String> = AutoPunctPrefs.DEFAULT_ENDERS,
    val fallbackHanzi: Int = AutoPunctPrefs.DEFAULT_FALLBACK_HANZI,
    val minHanzi: Int = AutoPunctPrefs.DEFAULT_MIN_HANZI,
    val maxHanzi: Int = AutoPunctPrefs.DEFAULT_MAX_HANZI,
)

object AutoPunctPrefs {
    private const val KEY_ENABLED = "auto_punct.enabled"
    private const val KEY_ENDERS = "auto_punct.enders"
    private const val KEY_FALLBACK = "auto_punct.fallback_hanzi"
    private const val KEY_MIN = "auto_punct.min_hanzi"
    private const val KEY_MAX = "auto_punct.max_hanzi"

    /** 默认段界：句末标点 + 换行。 */
    val DEFAULT_ENDERS: Set<String> = linkedSetOf("。", "？", "！", "?", "!", "\n")

    /** 「≥N 汉字无标点」兜底的默认值。 */
    const val DEFAULT_FALLBACK_HANZI = 60

    const val DEFAULT_MIN_HANZI = 2
    const val DEFAULT_MAX_HANZI = 200

    val DEFAULTS = AutoPunctSettings()

    fun load(context: Context): AutoPunctSettings {
        val prefs = context.getSharedPreferences(
            KeyboardManager.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        return AutoPunctSettings(
            enabled = prefs.getBoolean(KEY_ENABLED, DEFAULTS.enabled),
            enders = prefs.getStringSet(KEY_ENDERS, null)?.toSet() ?: DEFAULTS.enders,
            fallbackHanzi = prefs.getInt(KEY_FALLBACK, DEFAULTS.fallbackHanzi),
            minHanzi = prefs.getInt(KEY_MIN, DEFAULTS.minHanzi),
            maxHanzi = prefs.getInt(KEY_MAX, DEFAULTS.maxHanzi),
        )
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_ENABLED, enabled) }
    }

    fun setEnders(context: Context, enders: Set<String>) {
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putStringSet(KEY_ENDERS, enders) }
    }

    fun setFallbackHanzi(context: Context, fallbackHanzi: Int) {
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_FALLBACK, fallbackHanzi) }
    }

    fun setMinHanzi(context: Context, minHanzi: Int) {
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_MIN, minHanzi) }
    }

    fun setMaxHanzi(context: Context, maxHanzi: Int) {
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_MAX, maxHanzi) }
    }
}
