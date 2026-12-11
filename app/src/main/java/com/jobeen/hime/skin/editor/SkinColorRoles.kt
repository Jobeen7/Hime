// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.data.keyboard.theme.KeyboardColors

/**
 * 配色角色键表（纯函数，可 JVM 单测）：
 * Hime 配色方案（[KeyboardColors.ColorScheme]）的每个颜色槽对应一个
 * 稳定的字符串角色键（如 `key_back_color`）。编辑器草稿、覆盖层、
 * 快照全部只用角色键说话，不直接碰 ColorScheme 字段；真机与预览
 * 都经同一张表把角色键解析回颜色值。
 *
 * 取色链（与真机语义同一条，不许借别的配色顶替）：
 * 当前配色槽 → 快照回退表 → 内置回退表 → 把键本身当 hex 解析 → 未解析。
 * 失败值不入缓存：一次失败若被缓存，之后配色变了也不会重算
 * （「改完不生效」的经典来源）。
 */
object SkinColorRoles {

    // ---- 角色键（Hime 原生命名；与方案字段一一对应） ----
    const val BACK = "back_color"
    const val KEYBOARD_BACK = "keyboard_back_color"
    const val KEY_BACK = "key_back_color"
    const val KEY_PRESSED = "key_pressed_color"
    const val KEY_BORDER = "key_border_color"
    const val SPECIAL_KEY_BACK = "special_key_back_color"
    const val SPECIAL_KEY_PRESSED = "special_key_pressed_color"
    const val SPECIAL_KEY_BORDER = "special_key_border_color"
    const val ACCENT_KEY_BACK = "accent_key_back_color"
    const val ACCENT_KEY_PRESSED = "accent_key_pressed_color"
    const val ACCENT_KEY_BORDER = "accent_key_border_color"
    const val KEY_TEXT = "key_text_color"
    const val SPECIAL_KEY_TEXT = "special_key_text_color"
    const val ACCENT_KEY_TEXT = "accent_key_text_color"
    const val ALT_TEXT = "alt_text_color"
    const val TEXT = "text_color"
    const val BORDER = "border_color"
    const val SHADOW = "shadow_color"
    const val PANEL_BACK = "panel_back_color"
    const val TOOLBAR_TEXT = "toolbar_text_color"
    const val TOOLBAR_ACTIVE = "toolbar_active_color"
    const val TOOLBAR_ICON = "toolbar_icon_color"
    const val TOOLBAR_PRESSED = "toolbar_pressed_color"
    const val CANDIDATE_BACK = "candidate_back_color"
    const val CANDIDATE_TEXT = "candidate_text_color"
    const val CANDIDATE_INDEX = "candidate_index_color"
    const val CANDIDATE_DIVIDER = "candidate_divider_color"
    const val CANDIDATE_COMMENT = "candidate_comment_color"
    const val CANDIDATE_PRESSED = "candidate_pressed_color"
    const val HILITED_CANDIDATE_BACK = "hilited_candidate_back_color"
    const val HILITED_CANDIDATE_TEXT = "hilited_candidate_text_color"
    const val PINNER_BACK = "pinner_back_color"
    const val PINNER_TEXT = "pinner_text_color"
    const val PINNER_SECONDARY_TEXT = "pinner_secondary_text_color"
    const val TOAST_BACK = "toast_back_color"
    const val TOAST_TEXT = "toast_text_color"

    /**
     * 内置回退表：角色键 → 回退角色键（不许跨配色借色，只沿这条链走）。
     * 与真机语义一致：缺失的键沿链回退到有值的键，链尾仍缺失才算未解析。
     */
    val BUILTIN_FALLBACK: Map<String, String> = mapOf(
        KEY_BACK to BACK,
        KEY_PRESSED to KEY_BACK,
        KEY_BORDER to BORDER,
        BORDER to BACK,
        SHADOW to BORDER,
        KEYBOARD_BACK to BORDER,
        KEY_TEXT to CANDIDATE_TEXT,
        CANDIDATE_TEXT to TEXT,
        TEXT to KEY_TEXT,
        SPECIAL_KEY_BACK to KEY_BACK,
        SPECIAL_KEY_PRESSED to KEY_PRESSED,
        SPECIAL_KEY_BORDER to KEY_BORDER,
        SPECIAL_KEY_TEXT to KEY_TEXT,
        ACCENT_KEY_BACK to HILITED_CANDIDATE_BACK,
        ACCENT_KEY_PRESSED to ACCENT_KEY_BACK,
        ACCENT_KEY_BORDER to KEY_BORDER,
        ACCENT_KEY_TEXT to HILITED_CANDIDATE_TEXT,
        HILITED_CANDIDATE_BACK to BACK,
        HILITED_CANDIDATE_TEXT to TEXT,
        ALT_TEXT to CANDIDATE_COMMENT,
        CANDIDATE_COMMENT to CANDIDATE_TEXT,
        CANDIDATE_INDEX to CANDIDATE_TEXT,
        CANDIDATE_DIVIDER to BORDER,
        CANDIDATE_PRESSED to CANDIDATE_BACK,
        CANDIDATE_BACK to BACK,
        PANEL_BACK to BACK,
        TOOLBAR_TEXT to CANDIDATE_TEXT,
        TOOLBAR_ACTIVE to HILITED_CANDIDATE_TEXT,
        TOOLBAR_ICON to KEY_TEXT,
        TOOLBAR_PRESSED to CANDIDATE_PRESSED,
        PINNER_BACK to KEY_BACK,
        PINNER_TEXT to ACCENT_KEY_TEXT,
        PINNER_SECONDARY_TEXT to ALT_TEXT,
        TOAST_BACK to SPECIAL_KEY_BACK,
        TOAST_TEXT to KEY_TEXT,
    )

    /** 全部角色键（供编辑器配色页枚举与校验）。 */
    val ALL_KEYS: Set<String> = setOf(
        BACK, KEYBOARD_BACK, KEY_BACK, KEY_PRESSED, KEY_BORDER,
        SPECIAL_KEY_BACK, SPECIAL_KEY_PRESSED, SPECIAL_KEY_BORDER,
        ACCENT_KEY_BACK, ACCENT_KEY_PRESSED, ACCENT_KEY_BORDER,
        KEY_TEXT, SPECIAL_KEY_TEXT, ACCENT_KEY_TEXT, ALT_TEXT, TEXT,
        BORDER, SHADOW, PANEL_BACK,
        TOOLBAR_TEXT, TOOLBAR_ACTIVE, TOOLBAR_ICON, TOOLBAR_PRESSED,
        CANDIDATE_BACK, CANDIDATE_TEXT, CANDIDATE_INDEX, CANDIDATE_DIVIDER,
        CANDIDATE_COMMENT, CANDIDATE_PRESSED,
        HILITED_CANDIDATE_BACK, HILITED_CANDIDATE_TEXT,
        PINNER_BACK, PINNER_TEXT, PINNER_SECONDARY_TEXT,
        TOAST_BACK, TOAST_TEXT,
    )

    /**
     * 纯 hex 解析：`#RRGGBB` / `#AARRGGBB` / `RRGGBB` / `0xAARRGGBB`。
     * 不依赖 android.graphics.Color（主机单测可用）。非法返回 null，
     * 不抛异常、不静默给黑。
     */
    fun parseHex(raw: String?): Int? {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        if (s.startsWith("0x", ignoreCase = true)) s = "#" + s.substring(2)
        if (!s.startsWith("#")) s = "#$s"
        val hex = s.substring(1)
        if (hex.length != 6 && hex.length != 8) return null
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return runCatching {
            when (hex.length) {
                6 -> 0xFF000000.toInt() or hex.toLong(16).toInt()
                else -> hex.toLong(16).toInt()
            }
        }.getOrNull()
    }

    /** 颜色值 → `#AARRGGBB`（编辑器行显示与覆盖层写出共用）。 */
    fun hexOf(color: Int): String = String.format("#%08X", color)

    /**
     * 配色方案 → 角色键表（hex 字符串）：快照/草稿/覆盖层的颜色槽
     * 一律用这张表表示；[roleMapToScheme] 是其逆。
     * 与 [roleMapToScheme] 互逆：往返后方案逐字段相等（见单测）。
     */
    fun schemeToRoleMap(scheme: KeyboardColors.ColorScheme): Map<String, String> {
        val p = scheme.panel
        val pin = scheme.pinner
        return mapOf(
            BACK to hexOf(scheme.background),
            KEYBOARD_BACK to hexOf(scheme.background),
            KEY_BACK to hexOf(scheme.keyBackground),
            KEY_PRESSED to hexOf(scheme.keyPressed),
            KEY_BORDER to hexOf(scheme.keyBorderStroke),
            SPECIAL_KEY_BACK to hexOf(scheme.specialKeyBackground),
            SPECIAL_KEY_PRESSED to hexOf(scheme.specialKeyPressed),
            SPECIAL_KEY_BORDER to hexOf(scheme.specialKeyBorderStroke),
            ACCENT_KEY_BACK to hexOf(scheme.accentKeyBackground),
            ACCENT_KEY_PRESSED to hexOf(scheme.accentKeyPressed),
            ACCENT_KEY_BORDER to hexOf(scheme.accentKeyBorderStroke),
            KEY_TEXT to hexOf(scheme.keyText),
            SPECIAL_KEY_TEXT to hexOf(scheme.specialKeyText),
            ACCENT_KEY_TEXT to hexOf(scheme.accentKeyText),
            ALT_TEXT to hexOf(scheme.altText),
            TEXT to hexOf(scheme.keyText),
            BORDER to hexOf(scheme.keyBorderStroke),
            SHADOW to hexOf(scheme.keyBorderStroke),
            PANEL_BACK to hexOf(p.background),
            TOOLBAR_TEXT to hexOf(p.toolbarText),
            TOOLBAR_ACTIVE to hexOf(p.toolbarActived),
            TOOLBAR_ICON to hexOf(p.toolbarIcon),
            TOOLBAR_PRESSED to hexOf(p.toolbarPressed),
            CANDIDATE_BACK to hexOf(p.candidateBackground),
            CANDIDATE_TEXT to hexOf(p.candidateText),
            CANDIDATE_INDEX to hexOf(p.candidateIndex),
            CANDIDATE_DIVIDER to hexOf(p.candidateDivider),
            CANDIDATE_COMMENT to hexOf(p.candidateComment ?: p.candidateIndex),
            CANDIDATE_PRESSED to hexOf(p.candidatePressed ?: p.candidateBackground),
            HILITED_CANDIDATE_BACK to hexOf(p.preferredBackground ?: p.candidateBackground),
            HILITED_CANDIDATE_TEXT to hexOf(p.preferredText ?: p.candidateText),
            PINNER_BACK to hexOf(pin.background),
            PINNER_TEXT to hexOf(pin.textColor),
            PINNER_SECONDARY_TEXT to hexOf(pin.secondaryTextColor),
            TOAST_BACK to hexOf(scheme.toastBackground),
            TOAST_TEXT to hexOf(scheme.toastText),
        )
    }

    /**
     * 角色键表 → 配色方案：以 [base] 为底（非颜色字段与未覆盖的颜色槽
     * 全部沿用 base），只把角色表里有的颜色槽写进去。非法 hex 跳过该槽，
     * 不拒整表。
     */
    /**
     * m21 同步注：wire 角色→方案字段的手写映射有三处，须同步改——
     * (1) 本函数 roleMapToScheme（包角色名：back_color/key_back_color…）；
     * (2) KeyboardColors.applySnapshotColors（外观短角色名：panel/key/…）；
     * (3) AppearanceStyleMapping.applyToScheme（同短角色名）。
     * 三处词汇不同（包名 vs 短名），未收敛到一张共享表——收敛须统一
     * 两套角色词汇并改已存格式，成本高于收益，本批取“钉同步注 +
     * 守门测试”口径：改任一处映射时，同步核对另外两处对应字段。
     */
    fun roleMapToScheme(
        base: KeyboardColors.ColorScheme,
        roles: Map<String, String>,
    ): KeyboardColors.ColorScheme {
        fun at(key: String, current: Int): Int = parseHex(roles[key]) ?: current
        val p = base.panel
        val pin = base.pinner
        return base.copy(
            background = at(BACK, base.background),
            keyBackground = at(KEY_BACK, base.keyBackground),
            keyPressed = at(KEY_PRESSED, base.keyPressed),
            keyBorderStroke = at(KEY_BORDER, base.keyBorderStroke),
            specialKeyBackground = at(SPECIAL_KEY_BACK, base.specialKeyBackground),
            specialKeyPressed = at(SPECIAL_KEY_PRESSED, base.specialKeyPressed),
            specialKeyBorderStroke = at(SPECIAL_KEY_BORDER, base.specialKeyBorderStroke),
            accentKeyBackground = at(ACCENT_KEY_BACK, base.accentKeyBackground),
            accentKeyPressed = at(ACCENT_KEY_PRESSED, base.accentKeyPressed),
            accentKeyBorderStroke = at(ACCENT_KEY_BORDER, base.accentKeyBorderStroke),
            keyText = at(KEY_TEXT, base.keyText),
            specialKeyText = at(SPECIAL_KEY_TEXT, base.specialKeyText),
            accentKeyText = at(ACCENT_KEY_TEXT, base.accentKeyText),
            altText = at(ALT_TEXT, base.altText),
            toastBackground = at(TOAST_BACK, base.toastBackground),
            toastText = at(TOAST_TEXT, base.toastText),
            panel = p.copy(
                background = at(PANEL_BACK, p.background),
                toolbarText = at(TOOLBAR_TEXT, p.toolbarText),
                toolbarActived = at(TOOLBAR_ACTIVE, p.toolbarActived),
                toolbarIcon = at(TOOLBAR_ICON, p.toolbarIcon),
                toolbarPressed = at(TOOLBAR_PRESSED, p.toolbarPressed),
                candidateBackground = at(CANDIDATE_BACK, p.candidateBackground),
                candidateText = at(CANDIDATE_TEXT, p.candidateText),
                candidateIndex = at(CANDIDATE_INDEX, p.candidateIndex),
                candidateDivider = at(CANDIDATE_DIVIDER, p.candidateDivider),
                candidateComment = parseHex(roles[CANDIDATE_COMMENT]) ?: p.candidateComment,
                candidatePressed = parseHex(roles[CANDIDATE_PRESSED]) ?: p.candidatePressed,
                preferredBackground = parseHex(roles[HILITED_CANDIDATE_BACK])
                    ?: p.preferredBackground,
                preferredText = parseHex(roles[HILITED_CANDIDATE_TEXT]) ?: p.preferredText,
            ),
            pinner = pin.copy(
                background = at(PINNER_BACK, pin.background),
                textColor = at(PINNER_TEXT, pin.textColor),
                secondaryTextColor = at(PINNER_SECONDARY_TEXT, pin.secondaryTextColor),
            ),
        )
    }

    /**
     * 外观 JSON wire 角色 → 编辑器角色（S25 导入用，纯函数）：
     * 按真机映射 `KeyboardColors.applySnapshotColors` 与本文件
     * [schemeToRoleMap] 的复合取——wire 角色先落到方案字段，再落到
     * 编辑器键。只翻“真机确实从该 wire 角色取值的槽”：
     * - panel → 背景/面板/候选背景；key → 按键底色/拼音条背景；
     * - pressed → 三档按压色 + 工具栏按压；border → 三档描边 +
     *   候选分隔线 + 文字描边；control → 功能键底色；
     * - accent → 强调键底色/工具栏激活；accentText → 强调键文字/
     *   拼音条文字；text → 按键文字/候选文字/工具栏文字；
     * - secondaryText → 功能键文字/副文字/候选序号/工具栏图标/
     *   拼音条副文字。
     * 不翻的（与真机一致，预览里走 base 回退）：`?:` 回退链上的
     * 首选候选色/候选注释/候选按压、Toast 色、阴影色（wire 无阴影
     * 角色，真机亦走 base）；`selected` 在真机映射里未用，不翻。
     * [backgroundColor] 只在 panel 缺席时补背景/键盘背景（与真机
     * `background = color("panel") ?: backgroundColor` 同口径）。
     */
    fun wireRolesToEditorRoles(
        colors: Map<String, String>,
        backgroundColor: String?,
    ): Map<String, String> {
        val out = linkedMapOf<String, String>()
        fun put(wire: String, vararg editor: String) {
            val value = colors[wire] ?: return
            for (key in editor) out[key] = value
        }
        put("panel", BACK, KEYBOARD_BACK, PANEL_BACK, CANDIDATE_BACK)
        put("key", KEY_BACK, PINNER_BACK)
        put("pressed", KEY_PRESSED, SPECIAL_KEY_PRESSED, ACCENT_KEY_PRESSED, TOOLBAR_PRESSED)
        put(
            "border", KEY_BORDER, SPECIAL_KEY_BORDER, ACCENT_KEY_BORDER,
            CANDIDATE_DIVIDER, BORDER,
        )
        put("control", SPECIAL_KEY_BACK)
        put("accent", ACCENT_KEY_BACK, TOOLBAR_ACTIVE)
        put("accentText", ACCENT_KEY_TEXT)
        // 悬浮条主文字取 text（普通键文字色），不用 accentText：悬浮条底是
        // key（普通键底），主文字须与 key 底深浅配套；accentText 是彩色
        // 重音键上的文字色（白色），浅色底上白字 on 白底几乎不可见
        // （2026-12-08 真机重影；与 PinnerColors.from / AppearanceStyleMapping
        // 的 text 口径一致，预览与真机才不分叉）。
        put("text", KEY_TEXT, TEXT, CANDIDATE_TEXT, TOOLBAR_TEXT, PINNER_TEXT)
        put(
            "secondaryText", SPECIAL_KEY_TEXT, ALT_TEXT, CANDIDATE_INDEX,
            TOOLBAR_ICON, PINNER_SECONDARY_TEXT,
        )
        if (!out.containsKey(BACK)) {
            backgroundColor?.let {
                out[BACK] = it
                out[KEYBOARD_BACK] = it
            }
        }
        return out
    }
}

/**
 * 纯取色解析器（可 JVM 单测）：
 * 当前配色槽 → 快照回退表 → 内置回退表 → 键本身当 hex 解析。
 * 每个实例只服务一个（配色，代次）：代次变化必须换新实例，不许
 * 在旧实例上改配色——缓存 key 里混入代次，旧缓存永不串味。
 * 失败值不入缓存。
 */
class SkinColorResolver(
    private val colors: Map<String, String>,
    private val fallbackColors: Map<String, String> = emptyMap(),
    val revision: Long = 0L,
) {
    private val cache = HashMap<String, Int>()

    /** 解析角色键；未解析返回 null（调用方决定兜底，不在此处给黑）。 */
    fun resolve(key: String): Int? {
        cache[key]?.let { return it }
        val value = resolveUncached(key, HashSet())
        if (value != null) cache[key] = value
        return value
    }

    fun cacheSize(): Int = cache.size

    private fun resolveUncached(key: String, seen: MutableSet<String>): Int? {
        if (!seen.add(key)) return null // 回退环：直接判未解析，不死循环
        // 1. 当前配色槽（值本身可能是另一个角色键的引用，如 "back_color"）。
        colors[key]?.let { raw ->
            parseChainValue(raw, seen)?.let { return it }
        }
        // 2. 快照回退表。
        fallbackColors[key]?.let { raw ->
            parseChainValue(raw, seen)?.let { return it }
        }
        // 3. 内置回退表。
        SkinColorRoles.BUILTIN_FALLBACK[key]?.let { next ->
            resolveUncached(next, seen)?.let { return it }
        }
        // 4. 键本身就是 hex（如 "#FF112233"）。
        return SkinColorRoles.parseHex(key)
    }

    private fun parseChainValue(raw: String, seen: MutableSet<String>): Int? {
        SkinColorRoles.parseHex(raw)?.let { return it }
        // 非 hex 值按角色键引用再走一轮（引用链同样防环）。
        if (raw in SkinColorRoles.ALL_KEYS) return resolveUncached(raw, seen)
        return null
    }
}
