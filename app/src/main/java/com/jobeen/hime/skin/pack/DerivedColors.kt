// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import kotlin.math.roundToInt

/**
 * 衍生色运算器（E 项 Jsonnet 运算层，最小可用）。
 *
 * 评估结论（依据见本文件末尾“评估”一节，不写成已定）：
 * 对照皮肤只用三个纯函数算衍生色——`mix` 线性混色、`press` 按下加重、
 * `setLuma` 按亮度压字色，外加一组固定比例常量。完整解释器不必要：
 * 皮肤源码里除这三个函数外没有变量、循环、条件分支与 stdlib 调用
 * （`hue()` 只是记录字面量，`Style.resolve()` 是深浅二选一，与
 * Hime 的浅/深双变体同构），编译后 YAML 的全部衍生色值都由这三个
 * 函数复现（单测以编译后 YAML 为地面真值逐项断言）。
 *
 * 与现有颜色工具的区别（不要混用）：
 * - [compositeColors] 是 src-over 合成（带 alpha 加权），不是线性混色；
 * - `WallpaperPalette.luminance` 是 WCAG 相对亮度（线性化 + 权重
 *   0.2126/0.7152/0.0722），而这里的 [luma] 是 sRGB 经验权重
 *   0.299/0.587/0.114——对照皮肤的字色压亮用的就是后者，换权重
 *   会算出另一组字色。
 *
 * 口径：全部纯函数，不透明 ARGB（alpha 恒 0xFF）；输入色值来自
 * 主题包色表，运算不读 assets、不碰磁盘、不改渲染路径。
 * 覆盖范围：混色 / 亮度压字色 / 单色相 12 档衍生 / 单色相主题
 * 21 角色映射。不覆盖：任意表达式、条件样式、渐变字段——
 * 对照皮肤内置 12 套 0 次渐变使用，条件样式是 A/F 两项的范围。
 */
object DerivedColors {

    /** 浅色键面字目标亮度（白键上够黑）。 */
    const val INK_LUMA_LIGHT = 130.0

    /** 深色键面字目标亮度（石色键上够亮）。 */
    const val INK_LUMA_DARK = 170.0

    /** 按下加重比例（浅向黑 / 深向白）。 */
    private const val PRESS_T = 0.12

    /** 淡彩底：云白里掺色相的比例；按下再掺三成。 */
    private const val PALE_T = 0.20
    private const val PALE_PRESSED_T = 0.32

    /** 白键彩色下边缘：云白里掺色相（浅 / 深）。 */
    private const val RIM_T_LIGHT = 0.38
    private const val RIM_T_DARK = 0.52

    /** 白键按下透出的淡彩：云白里掺色相（浅 / 深）。 */
    private const val FACE_T_LIGHT = 0.12
    private const val FACE_T_DARK = 0.26

    /** 白键按下时的字：在字色上再重一档（浅向黑 / 深向白）。 */
    private const val INK_DEEP_T_LIGHT = 0.22
    private const val INK_DEEP_T_DARK = 0.18

    /** 墨色功能键底：墨里掺色相（浅 / 深）。 */
    private const val STONE_T_LIGHT = 0.15
    private const val STONE_T_DARK = 0.22

    /**
     * 两色按比例线性混色（sRGB 通道 0–255 线性插值，半值进位，四舍五入
     * 后截断到 0–255；t=0 全取 [a]，t=1 全取 [b]；alpha 恒不透明）。
     */
    fun mix(a: Int, b: Int, t: Double): Int {
        fun channel(shift: Int): Int {
            val av = (a shr shift) and 0xFF
            val bv = (b shr shift) and 0xFF
            return (av * (1.0 - t) + bv * t).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** 感知亮度（0–255），sRGB 经验权重 0.299/0.587/0.114。 */
    fun luma(argb: Int): Double =
        0.299 * ((argb shr 16) and 0xFF) +
            0.587 * ((argb shr 8) and 0xFF) +
            0.114 * (argb and 0xFF)

    /**
     * 把一个色调到指定亮度：太亮向黑压，太暗向白提，色相与彼此的关系不动。
     * 纯黑（亮度 0）按比例向白提；其余按亮度差在黑白之间插值。
     */
    fun setLuma(argb: Int, target: Double): Int {
        val l = luma(argb)
        return when {
            l <= 0.0 -> mix(argb, 0xFFFFFFFF.toInt(), target / 255.0)
            l > target -> mix(argb, 0xFF000000.toInt(), 1.0 - target / l)
            else -> mix(argb, 0xFFFFFFFF.toInt(), (target - l) / (255.0 - l))
        }
    }

    /**
     * 按下加重（一对色：浅色向黑压、深色向白提，各 [PRESS_T]；
     * 两边都是“离底板更远一档”）。返回（浅色按下色，深色按下色）。
     */
    fun press(light: Int, dark: Int): Pair<Int, Int> =
        mix(light, 0xFF000000.toInt(), PRESS_T) to
            mix(dark, 0xFFFFFFFF.toInt(), PRESS_T)

    /** 单一变体（浅色或深色）由一档原色派生的 12 档色。 */
    data class HueDerived(
        /** 纯色功能键底 = 原色本身。 */
        val base: Int,
        /** 纯色键按下：加重一档。 */
        val basePressed: Int,
        /** 淡彩键底：云白里掺两成色相。 */
        val pale: Int,
        /** 淡彩键按下：色相再掺三成。 */
        val palePressed: Int,
        /** 白键彩色下边缘（键盘的“织纹”）。 */
        val rim: Int,
        /** 白键按下时透出的淡彩。 */
        val face: Int,
        /** 本列字色：色相调到统一亮度（浅 130 / 深 170）。 */
        val chroma: Int,
        /** 白键上的字 = 字色；角标与字同色。 */
        val ink: Int,
        /** 白键按下时的字 / 淡彩键上的字：在字色上再重一档。 */
        val inkDeep: Int,
        /** 墨色功能键底：墨里掺色相。 */
        val stone: Int,
        /** 墨色功能键按下：加重一档。 */
        val stonePressed: Int,
    )

    /**
     * 一档色相的浅/深双变体衍生（返回浅色在前、深色在后）。
     * [cloud] 白键底、[graphite] 墨色功能键底，各按变体传入。
     */
    fun deriveHuePair(
        lightBase: Int,
        darkBase: Int,
        cloudLight: Int,
        cloudDark: Int,
        graphiteLight: Int,
        graphiteDark: Int,
    ): Pair<HueDerived, HueDerived> {
        fun one(
            base: Int, cloud: Int, graphite: Int,
            inkLumaTarget: Double, pressToward: Int,
            rimT: Double, faceT: Double, stoneT: Double, inkDeepT: Double,
        ): HueDerived {
            val chroma = setLuma(base, inkLumaTarget)
            val stone = mix(graphite, base, stoneT)
            return HueDerived(
                base = base,
                basePressed = mix(base, pressToward, PRESS_T),
                pale = mix(cloud, base, PALE_T),
                palePressed = mix(cloud, base, PALE_PRESSED_T),
                rim = mix(cloud, base, rimT),
                face = mix(cloud, base, faceT),
                chroma = chroma,
                ink = chroma,
                inkDeep = mix(chroma, pressToward, inkDeepT),
                stone = stone,
                stonePressed = mix(stone, pressToward, PRESS_T),
            )
        }
        // 浅色向黑加重，深色向白提；其余比例按变体取对照皮肤的定值。
        val light = one(
            base = lightBase, cloud = cloudLight, graphite = graphiteLight,
            inkLumaTarget = INK_LUMA_LIGHT, pressToward = 0xFF000000.toInt(),
            rimT = RIM_T_LIGHT, faceT = FACE_T_LIGHT,
            stoneT = STONE_T_LIGHT, inkDeepT = INK_DEEP_T_LIGHT,
        )
        val dark = one(
            base = darkBase, cloud = cloudDark, graphite = graphiteDark,
            inkLumaTarget = INK_LUMA_DARK, pressToward = 0xFFFFFFFF.toInt(),
            rimT = RIM_T_DARK, faceT = FACE_T_DARK,
            stoneT = STONE_T_DARK, inkDeepT = INK_DEEP_T_DARK,
        )
        return light to dark
    }

    /**
     * 单色相主题的中性色（浅/深成对；色值取自对照皮肤的中性色表，
     * 调用方传入——运算器本身不规定任一套中性色）。
     */
    data class ThemeNeutrals(
        /** 键盘底板 / 候选栏底。 */
        val weaveLight: Int, val weaveDark: Int,
        /** 主键面 / 候选底 / 剪贴条目。 */
        val cloudLight: Int, val cloudDark: Int,
        /** 空格键面。 */
        val paperLight: Int, val paperDark: Int,
        /** 墨色功能键底（stone 的混色起点）。 */
        val graphiteLight: Int, val graphiteDark: Int,
        /** 分割线。 */
        val dividerLight: Int, val dividerDark: Int,
        /** 候选字 / 键面字基色。 */
        val inkFaceLight: Int, val inkFaceDark: Int,
        /** 候选注释 / 工具栏图标。 */
        val inkQuietLight: Int, val inkQuietDark: Int,
        /** 候选序号。 */
        val inkFaintLight: Int, val inkFaintDark: Int,
        /** 纯色键 / 墨色键上的字。 */
        val inkOnColorLight: Int, val inkOnColorDark: Int,
    )

    /** 按下遮罩 alpha（0x33，与既有深色主题的半透明按下遮罩同口径）。 */
    private const val PRESS_HIGHLIGHT_ALPHA = 0x33

    /**
     * 单色相主题 21 个必填角色的映射（取 [isDark] 侧变体）：
     * 底板/栏底 = 织色，键面 = 云白，键面字 = 运算出的色相字色，
     * 强调键底 = 原色，功能键底 = 运算出的墨色掺色，
     * 按下遮罩 = 按下加重色套半透明 alpha，描边沿用内置口径取 0。
     * 返回的键集合与 [ThemePackParser.REQUIRED_COLOR_ROLES] 完全一致。
     */
    fun deriveThemeRoles(
        isDark: Boolean,
        baseLight: Int,
        baseDark: Int,
        neutrals: ThemeNeutrals,
    ): Map<String, Int> {
        val (lightHue, darkHue) = deriveHuePair(
            baseLight, baseDark,
            neutrals.cloudLight, neutrals.cloudDark,
            neutrals.graphiteLight, neutrals.graphiteDark,
        )
        val hue = if (isDark) darkHue else lightHue
        fun pick(light: Int, dark: Int): Int = if (isDark) dark else light
        val base = pick(baseLight, baseDark)
        val inkOnColor = pick(neutrals.inkOnColorLight, neutrals.inkOnColorDark)
        val pressed = hue.basePressed
        val pressHighlight =
            (PRESS_HIGHLIGHT_ALPHA shl 24) or (pressed and 0x00FFFFFF)
        return mapOf(
            "backgroundColor" to pick(neutrals.weaveLight, neutrals.weaveDark),
            "barColor" to pick(neutrals.weaveLight, neutrals.weaveDark),
            "keyboardColor" to pick(neutrals.weaveLight, neutrals.weaveDark),
            "keyBackgroundColor" to pick(neutrals.cloudLight, neutrals.cloudDark),
            "keyTextColor" to hue.chroma,
            "candidateTextColor" to pick(neutrals.inkFaceLight, neutrals.inkFaceDark),
            "candidateLabelColor" to pick(neutrals.inkFaintLight, neutrals.inkFaintDark),
            "candidateCommentColor" to pick(neutrals.inkQuietLight, neutrals.inkQuietDark),
            "altKeyBackgroundColor" to hue.stone,
            "altKeyTextColor" to inkOnColor,
            "accentKeyBackgroundColor" to base,
            "accentKeyTextColor" to inkOnColor,
            "keyPressHighlightColor" to pressHighlight,
            "keyShadowColor" to 0,
            "popupBackgroundColor" to pick(neutrals.cloudLight, neutrals.cloudDark),
            "popupTextColor" to pick(neutrals.inkFaceLight, neutrals.inkFaceDark),
            "spaceBarColor" to pick(neutrals.paperLight, neutrals.paperDark),
            "dividerColor" to pick(neutrals.dividerLight, neutrals.dividerDark),
            "clipboardEntryColor" to pick(neutrals.cloudLight, neutrals.cloudDark),
            "genericActiveBackgroundColor" to base,
            "genericActiveForegroundColor" to inkOnColor,
        )
    }
}
