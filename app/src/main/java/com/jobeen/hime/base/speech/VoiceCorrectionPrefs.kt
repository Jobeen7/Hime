// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

import android.content.Context
import androidx.core.content.edit

/** F11 语音纠错偏好：开关默认关；词表每行一条「错词 正词」。 */
data class VoiceCorrectionSettings(
    val enabled: Boolean = false,
    val rules: String = "",
)

object VoiceCorrectionPrefs {
    private const val PREFS_NAME = "voice_corrections"
    private const val KEY_ENABLED = "corrections.enabled"
    private const val KEY_RULES = "corrections.rules"

    val DEFAULTS = VoiceCorrectionSettings()

    fun load(context: Context): VoiceCorrectionSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return VoiceCorrectionSettings(
            enabled = prefs.getBoolean(KEY_ENABLED, DEFAULTS.enabled),
            rules = prefs.getString(KEY_RULES, DEFAULTS.rules) ?: DEFAULTS.rules,
        )
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_ENABLED, enabled) }
    }

    fun setRules(context: Context, rules: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(KEY_RULES, rules) }
    }
}
