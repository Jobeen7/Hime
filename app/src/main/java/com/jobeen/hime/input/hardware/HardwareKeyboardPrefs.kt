// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.hardware

import android.content.Context

/**
 * 硬件键盘选项持久化（C05）：SharedPreferences 存布尔键与固定边、
 * 直通应用集，口径与九宫格快捷符号偏好一致——未改动即无文件，
 * 读到空值或异型值回默认值，不崩溃、不写盘。
 *
 * 纯解析 [parse] 可 JVM 单测：偏好里混入异型值（如旧版把布尔键
 * 存为字符串）时逐项回默认，不整份丢弃。
 */
object HardwareKeyboardPrefs {
    const val PREFS_NAME: String = "hardware_keyboard"
    private const val PREFIX = "hardware_keyboard_"

    const val KEY_CTRL_SPACE = "ctrl_space"
    const val KEY_SHIFT_TAP = "shift_tap"
    const val KEY_FOLLOW_CURSOR = "follow_cursor"
    const val KEY_AVOID_EDITOR = "avoid_editor"
    const val KEY_DOCK_EDGE = "dock_edge"
    const val KEY_PAGE_MINUS_EQUALS = "page_minus_equals"
    const val KEY_PAGE_BRACKETS = "page_brackets"
    const val KEY_PAGE_COMMA_PERIOD = "page_comma_period"
    const val KEY_BOTTOM_BAR = "bottom_bar"
    const val KEY_ASSOCIATION_IN_WINDOW = "association_in_window"
    const val KEY_GAME_PASSTHROUGH = "game_passthrough"
    const val KEY_TOOL_SHORTCUTS = "tool_shortcuts"
    const val KEY_LOCK_POSITION = "lock_position"
    const val KEY_FIXED_EDGE = "fixed_edge"
    const val KEY_PASSTHROUGH_APPS = "passthrough_apps"
    const val KEY_LAST_APP = "last_app"

    /** 布尔开关键全集：[set] 只接受这些键，键名写错即抛，不静默存错键。 */
    val BOOLEAN_KEYS: Set<String> = setOf(
        KEY_CTRL_SPACE, KEY_SHIFT_TAP, KEY_FOLLOW_CURSOR, KEY_AVOID_EDITOR,
        KEY_DOCK_EDGE, KEY_PAGE_MINUS_EQUALS, KEY_PAGE_BRACKETS,
        KEY_PAGE_COMMA_PERIOD, KEY_BOTTOM_BAR, KEY_ASSOCIATION_IN_WINDOW,
        KEY_GAME_PASSTHROUGH, KEY_TOOL_SHORTCUTS, KEY_LOCK_POSITION,
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 读整份选项；无文件回默认。 */
    fun load(context: Context): HardwareKeyboardOptions {
        val p = prefs(context)
        val raw = mutableMapOf<String, Any?>()
        for (key in BOOLEAN_KEYS) raw[key] = p.all[PREFIX + key]
        raw[KEY_FIXED_EDGE] = p.getString(PREFIX + KEY_FIXED_EDGE, null)
        @Suppress("UNCHECKED_CAST")
        raw[KEY_PASSTHROUGH_APPS] =
            p.getStringSet(PREFIX + KEY_PASSTHROUGH_APPS, null)
        return parse(raw)
    }

    /** 存一个布尔开关；与现存值相同不写盘。 */
    fun set(context: Context, key: String, enabled: Boolean) {
        require(key in BOOLEAN_KEYS) { "unknown hardware keyboard key: $key" }
        val p = prefs(context)
        if (p.all[PREFIX + key] == enabled) return
        p.edit().putBoolean(PREFIX + key, enabled).apply()
    }

    /** null = 自由拖动：删掉这个键，回到原来的默认。 */
    fun setFixedEdge(context: Context, edge: HardwareToolbarEdge?) {
        val editor = prefs(context).edit()
        if (edge == null) editor.remove(PREFIX + KEY_FIXED_EDGE)
        else editor.putString(PREFIX + KEY_FIXED_EDGE, edge.key)
        editor.apply()
    }

    /** 打开或关掉某个应用的直通；存一份新的集合，不改读到的那份。 */
    fun setPassthroughApp(context: Context, packageName: String, enabled: Boolean) {
        val p = prefs(context)
        val apps = p.getStringSet(PREFIX + KEY_PASSTHROUGH_APPS, null)
            ?.toMutableSet() ?: mutableSetOf()
        if (enabled) apps += packageName else apps -= packageName
        p.edit().putStringSet(PREFIX + KEY_PASSTHROUGH_APPS, apps).apply()
    }

    /** 最近一次用外接键盘打字的应用，设置页拿来给用户勾直通；没记过时为 null。 */
    fun lastApp(context: Context): String? =
        prefs(context).getString(PREFIX + KEY_LAST_APP, null)

    fun noteLastApp(context: Context, packageName: String) {
        val p = prefs(context)
        if (p.getString(PREFIX + KEY_LAST_APP, null) != packageName) {
            p.edit().putString(PREFIX + KEY_LAST_APP, packageName).apply()
        }
    }

    /**
     * 存下的原始值 → 选项：逐项安全取，异型值回该项默认。
     * [raw] 的键是不带前缀的短键（[load] 已去前缀）。
     */
    fun parse(raw: Map<String, Any?>): HardwareKeyboardOptions {
        fun bool(key: String, default: Boolean): Boolean =
            (raw[key] as? Boolean) ?: default
        @Suppress("UNCHECKED_CAST")
        val apps = (raw[KEY_PASSTHROUGH_APPS] as? Set<String>)
            ?.filter { it.isNotBlank() }?.toSet().orEmpty()
        return HardwareKeyboardOptions(
            ctrlSpace = bool(KEY_CTRL_SPACE, true),
            shiftTap = bool(KEY_SHIFT_TAP, true),
            followCursor = bool(KEY_FOLLOW_CURSOR, true),
            avoidEditor = bool(KEY_AVOID_EDITOR, true),
            dockAtEdge = bool(KEY_DOCK_EDGE, true),
            pageMinusEquals = bool(KEY_PAGE_MINUS_EQUALS, true),
            pageBrackets = bool(KEY_PAGE_BRACKETS, true),
            pageCommaPeriod = bool(KEY_PAGE_COMMA_PERIOD, true),
            bottomBar = bool(KEY_BOTTOM_BAR, false),
            associationInWindow = bool(KEY_ASSOCIATION_IN_WINDOW, false),
            gamePassthrough = bool(KEY_GAME_PASSTHROUGH, false),
            toolShortcuts = bool(KEY_TOOL_SHORTCUTS, true),
            lockPosition = bool(KEY_LOCK_POSITION, false),
            fixedEdge = HardwareToolbarEdge.fromKey(raw[KEY_FIXED_EDGE] as? String),
            passthroughApps = apps,
        )
    }
}
