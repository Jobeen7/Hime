// SPDX-License-Identifier: GPL-3.0-only

package com.jobeen.hime.skin.appearance

import com.jobeen.hime.skin.model.SkinStyle

/**
 * 内置外观预设：预设 = 一组 [SkinStyle] 值（深浅两套颜色表 + 字形 + 键帽 + 间距）。
 *
 * 色值表移植自 GPL-3.0-only 上游实现的预设表（10 角色 × 深浅两套，含对比度
 * 校验口径）；预设 id 与显示名均为本项目自有，不沿用上游命名。
 * 预设是只读的：用户改动不直接写预设，而是写入草稿、经覆盖层应用
 * （见 SkinOverlayStore）；内置预设不可删除。
 */
object AppearancePresets {

    /** 壁纸取色生成的配色在激活表里占用的 id（基线为空样式，覆盖层即自身）。 */
    const val WALLPAPER_ID: String = "wallpaper"

    /** 预设条目：id 稳定不变，显示名由界面层取字符串资源。 */
    data class Preset(
        val id: String,
        val style: SkinStyle,
    )

    val ALL: List<Preset> = listOf(
        Preset(
            id = "preset-moyun",
            style = styleOf(
                light = mapOf(
                    "panel" to "#ECEFEA",
                    "key" to "#FFFFFF",
                    "control" to "#DDE3DA",
                    "accent" to "#2A593F",
                    "accentText" to "#FFFFFF",
                    "text" to "#191D1A",
                    "candidateText" to "#191D1A",
                    "secondaryText" to "#586159",
                    "specialKeyText" to "#586159",
                    "selected" to "#D8E6DB",
                    "pressed" to "#D2DDD3",
                    "border" to "#D5DDD4",
                ),
                dark = mapOf(
                    "panel" to "#121513",
                    "key" to "#454D47",
                    "control" to "#383E3A",
                    "accent" to "#8FD7AA",
                    "accentText" to "#003820",
                    "text" to "#E2E5E0",
                    "candidateText" to "#E2E5E0",
                    "secondaryText" to "#B4BEB5",
                    "specialKeyText" to "#B4BEB5",
                    "selected" to "#1C3426",
                    "pressed" to "#57635A",
                    "border" to "#272C28",
                ),
                // 深色下键帽靠描边区分，加 1dp 边框。
                borderWidth = 1.0,
            ),
        ),
        Preset(
            id = "preset-sumo",
            style = styleOf(
                light = mapOf(
                    "panel" to "#E5E7EB",
                    "key" to "#FFFFFF",
                    "control" to "#D1D5DB",
                    "accent" to "#2B2D33",
                    "accentText" to "#FFFFFF",
                    "text" to "#111827",
                    "candidateText" to "#111827",
                    "secondaryText" to "#4B5563",
                    "specialKeyText" to "#4B5563",
                    "selected" to "#D1D5DB",
                    "pressed" to "#9CA3AF",
                ),
                dark = mapOf(
                    "panel" to "#141518",
                    "key" to "#43464F",
                    "control" to "#353841",
                    "accent" to "#3A6EA5",
                    "accentText" to "#FFFFFF",
                    "text" to "#F2F3F5",
                    "candidateText" to "#F2F3F5",
                    "secondaryText" to "#FFFFFF",
                    "specialKeyText" to "#FFFFFF",
                    "selected" to "#3A6EA5",
                    "pressed" to "#555A65",
                ),
            ),
        ),
        Preset(
            id = "preset-zhuqing",
            style = styleOf(
                light = mapOf(
                    "panel" to "#DDE8E0",
                    "key" to "#FFFFFF",
                    "control" to "#C3D6C8",
                    "accent" to "#2E7D5B",
                    "accentText" to "#FFFFFF",
                    "text" to "#1E2A23",
                    "candidateText" to "#1E2A23",
                    "secondaryText" to "#4C5E53",
                    "specialKeyText" to "#4C5E53",
                    "selected" to "#BFDCCB",
                    "pressed" to "#B3CBBB",
                ),
                dark = mapOf(
                    "panel" to "#1B2520",
                    "key" to "#3F5348",
                    "control" to "#33433A",
                    "accent" to "#368461",
                    "accentText" to "#FFFFFF",
                    "text" to "#EEF5F0",
                    "candidateText" to "#EEF5F0",
                    "secondaryText" to "#FFFFFF",
                    "specialKeyText" to "#FFFFFF",
                    "selected" to "#2F5F48",
                    "pressed" to "#52695B",
                ),
            ),
        ),
        Preset(
            id = "preset-nuanzhi",
            style = styleOf(
                light = mapOf(
                    "panel" to "#EDE6DA",
                    "key" to "#FFFCF6",
                    "control" to "#DCD1BF",
                    "accent" to "#B0622A",
                    "accentText" to "#FFFFFF",
                    "text" to "#2E261D",
                    "candidateText" to "#2E261D",
                    "secondaryText" to "#6A5C4B",
                    "specialKeyText" to "#6A5C4B",
                    "selected" to "#EAD3BC",
                    "pressed" to "#D6C9B4",
                ),
                dark = mapOf(
                    "panel" to "#2A2520",
                    "key" to "#524940",
                    "control" to "#433B33",
                    "accent" to "#AA6531",
                    "accentText" to "#FFFFFF",
                    "text" to "#F6EFE6",
                    "candidateText" to "#F6EFE6",
                    "secondaryText" to "#C9BBAA",
                    "specialKeyText" to "#C9BBAA",
                    "selected" to "#6A4A30",
                    "pressed" to "#685D53",
                ),
            ),
        ),
        Preset(
            id = "preset-xingkong",
            style = styleOf(
                light = mapOf(
                    "panel" to "#DCE4EC",
                    "key" to "#FFFFFF",
                    "control" to "#C5D3E3",
                    "accent" to "#1A56DB",
                    "accentText" to "#FFFFFF",
                    "text" to "#0F1E36",
                    "candidateText" to "#0F1E36",
                    "secondaryText" to "#465975",
                    "specialKeyText" to "#465975",
                    "selected" to "#C7D8ED",
                    "pressed" to "#B5C8DE",
                ),
                dark = mapOf(
                    "panel" to "#111827",
                    "key" to "#394659",
                    "control" to "#2E3748",
                    "accent" to "#3472D8",
                    "accentText" to "#FFFFFF",
                    "text" to "#F3F4F6",
                    "candidateText" to "#F3F4F6",
                    "secondaryText" to "#A9BAD3",
                    "specialKeyText" to "#A9BAD3",
                    "selected" to "#28436B",
                    "pressed" to "#495972",
                ),
            ),
        ),
        Preset(
            id = "preset-muzi",
            style = styleOf(
                light = mapOf(
                    "panel" to "#E8E3EE",
                    "key" to "#FFFFFF",
                    "control" to "#D5CDDE",
                    "accent" to "#7E3AF2",
                    "accentText" to "#FFFFFF",
                    "text" to "#261A35",
                    "candidateText" to "#261A35",
                    "secondaryText" to "#635570",
                    "specialKeyText" to "#635570",
                    "selected" to "#DDD4E8",
                    "pressed" to "#C5BDD0",
                ),
                dark = mapOf(
                    "panel" to "#1A1625",
                    "key" to "#4C3E60",
                    "control" to "#3A314C",
                    "accent" to "#9B4EE3",
                    "accentText" to "#FFFFFF",
                    "text" to "#F3EEF9",
                    "candidateText" to "#F3EEF9",
                    "secondaryText" to "#BDB2CC",
                    "specialKeyText" to "#BDB2CC",
                    "selected" to "#4E3A63",
                    "pressed" to "#625575",
                ),
            ),
        ),
    )

    /** 内置预设 id（只读，不可删除）。 */
    val BUILT_IN_IDS: Set<String> = ALL.map { it.id }.toSet()

    fun byId(id: String): Preset? = ALL.firstOrNull { it.id == id }

    fun isBuiltIn(id: String): Boolean = id in BUILT_IN_IDS

    /** 默认预设：首个。 */
    val default: Preset get() = ALL.first()

    private fun styleOf(
        light: Map<String, String>,
        dark: Map<String, String>,
        borderWidth: Double = 0.0,
    ): SkinStyle = SkinStyle(
        colors = light,
        darkColors = dark,
        typography = SkinStyle.Typography(
            family = "system",
            keySize = 22.0,
            secondarySize = 11.0,
            candidateSize = 18.0,
        ),
        keycap = SkinStyle.Keycap(cornerRadius = 8.0, borderWidth = borderWidth, shadow = "none"),
        spacing = SkinStyle.Spacing(visualInsetX = 0.75, visualInsetY = 2.5),
    )
}
