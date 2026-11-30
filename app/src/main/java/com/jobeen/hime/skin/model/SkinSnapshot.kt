// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.model

import com.jobeen.hime.skin.layout.LayoutModel
import java.io.File
import kotlinx.serialization.Serializable

/**
 * 统一皮肤快照（F10 契约模型，见 f10-plan.md §2.1）。
 *
 * 本文件是 F10 多格式直读与皮肤章各编辑器（E11/F06/C26）共用的快照类型：
 * C26 的外观预设 = 一组 [SkinStyle] 值；C26 只读写外观半边，不碰布局半边。
 * F10 落地时以其快照工厂为准适配：若 F10 的同名类型字段有出入，合入时以
 * F10 为准改本文件的调用方，不另建第二套快照模型。
 */
data class SkinSnapshot(
    /** 导入后分配的稳定 id（skins/<id>/ 目录名）。 */
    val skinId: String,
    val name: String,
    val source: SkinSource,
    /** 源文件 sha256：缓存失效依据。 */
    val sourceHash: String,
    /** 快照代次：每次重建 +1。 */
    val generation: Int,
    /** 布局半边：复用现有 LayoutModel。 */
    val layout: LayoutModel,
    /** 外观半边：见 [SkinStyle]。 */
    val style: SkinStyle,
    /** 解包/提取后的资产目录（skins/<id>/assets）。 */
    val assetDir: File,
)

enum class SkinSource {
    BDS,
    TRIME_YAML,
    APPEARANCE_JSON,
    HIME_JSON,
}

/**
 * 外观半边：颜色、深浅变体、字体、圆角、间距、候选栏、资产。
 *
 * 颜色角色名与外观 JSON 的 10 个角色一致：
 * panel / key / control / accent / accentText / text / secondaryText /
 * pressed / selected / border。深浅两套分开存：[colors] 为浅色，
 * [darkColors] 为深色。
 */
@Serializable
data class SkinStyle(
    val colors: Map<String, String> = emptyMap(),
    val darkColors: Map<String, String> = emptyMap(),
    /** 资产逻辑 id（经 SkinImageStore 解析），null = 无背景图。 */
    val backgroundImage: String? = null,
    val backgroundColor: String? = null,
    val typography: Typography = Typography(),
    val keycap: Keycap = Keycap(),
    val spacing: Spacing = Spacing(),
    /** 具名键面样式（键名 -> 样式）。 */
    val keyStyles: Map<String, KeyFaceStyle> = emptyMap(),
) {
    @Serializable
    data class Typography(
        val family: String = "system",
        val weight: String = "medium",
        /** 键字号 sp，域 16..28。 */
        val keySize: Double = 22.0,
        /** 次级字号 sp，域 10..16。 */
        val secondarySize: Double = 11.0,
        /** 候选字号 sp，域 16..30。 */
        val candidateSize: Double = 20.0,
    )

    @Serializable
    data class Keycap(
        /** 圆角 dp，域 0..16。 */
        val cornerRadius: Double = 6.0,
        /** 边框宽 dp，域 0..2；0 = 无边框。 */
        val borderWidth: Double = 0.0,
        /** 阴影：none / subtle。 */
        val shadow: String = "subtle",
    )

    @Serializable
    data class Spacing(
        /** 键内横向留白 dp，域 0..6。 */
        val visualInsetX: Double = 2.0,
        /** 键内纵向留白 dp，域 0..6。 */
        val visualInsetY: Double = 2.0,
    )

    /** 取对应深浅的颜色表（缺失角色调用方用基线值回落，不在此抛错）。 */
    fun colorsFor(dark: Boolean): Map<String, String> = if (dark) darkColors else colors

    /**
     * 角色级合并：[patch] 非空的角色覆盖 [base]，空表 = 不覆盖。
     * 覆盖层文件是“补丁”时用 JSON 级深合并（见 AppearanceJsonMerge）；
     * 本函数用于两个完整样式的合成。
     */
    fun mergedOver(base: SkinStyle): SkinStyle = SkinStyle(
        colors = base.colors + colors,
        darkColors = base.darkColors + darkColors,
        backgroundImage = backgroundImage ?: base.backgroundImage,
        backgroundColor = backgroundColor ?: base.backgroundColor,
        typography = typography,
        keycap = keycap,
        spacing = spacing,
        keyStyles = base.keyStyles + keyStyles,
    )

    /** 校验：返回全部问题（空 = 合法）。非法色值只记问题，不静默丢弃。 */
    fun validate(): List<String> {
        val issues = mutableListOf<String>()
        for ((mode, table) in listOf("light" to colors, "dark" to darkColors)) {
            for ((role, value) in table) {
                if (role !in ROLE_NAMES) issues += "variants.$mode.colors.$role: 未知角色"
                if (!isValidHex(value)) issues += "variants.$mode.colors.$role: 非法色值 $value"
            }
        }
        if (typography.keySize !in 16.0..28.0) issues += "typography.keySize 越界"
        if (typography.secondarySize !in 10.0..16.0) issues += "typography.secondarySize 越界"
        if (typography.candidateSize !in 16.0..30.0) issues += "typography.candidateSize 越界"
        if (keycap.cornerRadius !in 0.0..16.0) issues += "keycap.cornerRadius 越界"
        if (keycap.borderWidth !in 0.0..2.0) issues += "keycap.borderWidth 越界"
        if (keycap.shadow != "none" && keycap.shadow != "subtle") issues += "keycap.shadow 非法"
        if (spacing.visualInsetX !in 0.0..6.0) issues += "spacing.visualInsetX 越界"
        if (spacing.visualInsetY !in 0.0..6.0) issues += "spacing.visualInsetY 越界"
        return issues
    }

    companion object {
        /** 外观 JSON 的 10 个颜色角色。 */
        val ROLE_NAMES: List<String> = listOf(
            "panel", "key", "control", "accent", "accentText",
            "text", "secondaryText", "pressed", "selected", "border",
        )

        /** #RRGGBB 或 #AARRGGBB。 */
        fun isValidHex(value: String): Boolean {
            if (!value.startsWith("#")) return false
            val body = value.substring(1)
            if (body.length != 6 && body.length != 8) return false
            return body.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        }

        /** 解析 #RRGGBB/#AARRGGBB 为 ARGB Int；非法返回 null（调用方保留基线值）。 */
        fun parseHex(value: String): Int? {
            if (!isValidHex(value)) return null
            val body = value.substring(1)
            val argb = if (body.length == 6) "FF$body" else body
            return argb.toLongOrNull(16)?.toInt()
        }

        /** 空样式：作壁纸取色的合并基线（壁纸样式本身是完整样式，合并后即自身）。 */
        val EMPTY: SkinStyle = SkinStyle()
    }
}

/** 具名键面样式：角色名 -> #RRGGBB。 */
@Serializable
data class KeyFaceStyle(
    val colors: Map<String, String> = emptyMap(),
)
