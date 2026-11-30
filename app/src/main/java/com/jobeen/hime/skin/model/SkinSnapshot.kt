// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.model

import com.jobeen.hime.skin.layout.LayoutModel
import java.io.File

/**
 * 统一皮肤快照（施工方案 §2.2 / F10 计划 §2.1 的契约类型）：
 * 解析期（导入/激活）一次性建成并缓存的只读值对象；键盘热路径只
 * peek，不解析、不扫目录、不解码大图。
 *
 * 本文件是 E11 与 F10 共用的契约：F10 落地时以此类型为准接解析器，
 * 不另建第二套快照模型。E11 在此之上只加编辑器侧的覆盖层与草稿，
 * 不改快照本身的形状。
 */
enum class SkinSource {
    /** 百度皮肤包（.bds）。 */
    BDS,
    /** Trime YAML 主题（.yaml）。 */
    TRIME_YAML,
    /** 外观/布局 JSON（.appearance.json / .layout.json）。 */
    APPEARANCE_JSON,
    /** Hime 自有 JSON。 */
    HIME_JSON,
}

/** 字号组（sp）：主字/副字/候选字/字体族。 */
data class Typography(
    val keySizeSp: Float = 22f,
    val secondarySizeSp: Float = 11f,
    val candidateSizeSp: Float = 20f,
    val family: String? = null,
)

/** 键帽组：圆角/描边宽/阴影（dp）。阴影默认关闭（0），开启后才生效。 */
data class Keycap(
    val cornerRadiusDp: Float = 5f,
    val borderWidthDp: Float = 1f,
    val shadowDp: Float = 0f,
    val shadowDyDp: Float = 0f,
)

/** 间距组：键视觉内缩（dp）。 */
data class Spacing(
    val visualInsetXDp: Float = 3f,
    val visualInsetYDp: Float = 4f,
)

/**
 * 具名键面样式：角色名 → 取值字符串（#RRGGBB 或配色角色引用）。
 * 与 [KeyStyleRole] 的角色一一对应；null 角色 = 该角色保持方案默认。
 */
data class KeyFaceStyle(
    val face: String? = null,
    val pressed: String? = null,
    val text: String? = null,
    val altText: String? = null,
    val border: String? = null,
    val icon: String? = null,
)

/** 外观半边：颜色（深浅两槽分开存）+ 背景 + 字号 + 键帽 + 间距 + 具名键面样式。 */
data class SkinStyle(
    val colors: Map<String, String> = emptyMap(),
    val darkColors: Map<String, String> = emptyMap(),
    val backgroundImage: String? = null,
    val backgroundColor: String? = null,
    val typography: Typography = Typography(),
    val keycap: Keycap = Keycap(),
    val spacing: Spacing = Spacing(),
    val keyStyles: Map<String, KeyFaceStyle> = emptyMap(),
)

/**
 * 统一皮肤快照。
 *
 * @param skinId 导入后分配的稳定 id（skins/<id>/ 目录名）
 * @param sourceHash 源文件 sha256：缓存失效依据
 * @param generation 快照代次：每次重建 +1（诊断行与编辑器据此反映快照状态）
 * @param layout 布局半边：复用现有 [LayoutModel]
 * @param style 外观半边
 * @param assetDir 解包/提取后的资产目录（skins/<id>/assets）
 */
data class SkinSnapshot(
    val skinId: String,
    val name: String,
    val source: SkinSource,
    val sourceHash: String,
    val generation: Int,
    val layout: LayoutModel?,
    val style: SkinStyle,
    val assetDir: File?,
)
