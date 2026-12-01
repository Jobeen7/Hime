// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.data.manager.KeyboardManager

/**
 * 符号补全三开关（E09，Hime 原生实现）。
 *
 * 旧的单开关 `keyboard.symbol_pairing_enabled`（默认开，Jime 侧遗留
 * 口径）已废弃，不再读写、不做迁移：本项以三开关为准重做。
 *
 * - enabled：总开关（默认关）。
 * - halfWidth：半角成对 ( ) [ ] { } " '（默认开）。
 * - fullWidth：全角成对（ ）［ ］｛ ｝《 》〈 〉「 」『 』【 】〔 〕
 *   〖 〗“ ”‘ ’（默认开）。
 * 与主题、Rime 方案无关，改完立即生效，不需要部署、不需要重启。
 */
data class SymbolPairingSettings(
    val enabled: Boolean = false,
    val halfWidth: Boolean = true,
    val fullWidth: Boolean = true,
)

object SymbolPairingPrefs {
    private const val KEY_ENABLED = "symbol_pairing.enabled"
    private const val KEY_HALF_WIDTH = "symbol_pairing.half_width"
    private const val KEY_FULL_WIDTH = "symbol_pairing.full_width"

    val DEFAULTS = SymbolPairingSettings()

    fun load(context: Context): SymbolPairingSettings {
        val prefs = context.getSharedPreferences(
            KeyboardManager.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        return SymbolPairingSettings(
            enabled = prefs.getBoolean(KEY_ENABLED, DEFAULTS.enabled),
            halfWidth = prefs.getBoolean(KEY_HALF_WIDTH, DEFAULTS.halfWidth),
            fullWidth = prefs.getBoolean(KEY_FULL_WIDTH, DEFAULTS.fullWidth),
        )
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_ENABLED, enabled) }
    }

    fun setHalfWidth(context: Context, halfWidth: Boolean) {
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_HALF_WIDTH, halfWidth) }
    }

    fun setFullWidth(context: Context, fullWidth: Boolean) {
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_FULL_WIDTH, fullWidth) }
    }
}
