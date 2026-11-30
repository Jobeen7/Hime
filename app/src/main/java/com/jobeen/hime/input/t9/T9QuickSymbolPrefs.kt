// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.t9

import android.content.Context

/**
 * 九宫格快捷符号持久化（C18）：SharedPreferences 存整列字符串。
 *
 * 与符号栏存储同口径（`symbol_bar` 偏好）：未改动即无文件，读到
 * 空值或非法值回默认列，不崩溃、不写盘。解析是纯函数，可单测。
 */
object T9QuickSymbolPrefs {
    const val PREFS_NAME: String = "t9_quick_symbols"
    const val KEY_SYMBOLS: String = "symbols"

    /** 读存下的列；无文件或非法值回默认列。 */
    fun load(context: Context): T9QuickSymbolSnapshot =
        parseStored(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_SYMBOLS, null),
        )

    /** 存整列；与现存值相同不写盘。 */
    fun save(context: Context, snapshot: T9QuickSymbolSnapshot) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_SYMBOLS, null) == snapshot.symbols) return
        prefs.edit().putString(KEY_SYMBOLS, snapshot.symbols).apply()
    }

    /** 存下的原始字符串 → 快照：空值／非法值回默认列。 */
    fun parseStored(raw: String?): T9QuickSymbolSnapshot {
        if (raw == null) return T9QuickSymbolSnapshot()
        if (!T9QuickSymbolStore.isValid(raw)) return T9QuickSymbolSnapshot()
        if (raw.toSet().size != raw.length) return T9QuickSymbolSnapshot()
        return T9QuickSymbolSnapshot(symbols = raw)
    }
}
