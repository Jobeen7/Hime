// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.model

import java.io.File

/**
 * 统一皮肤快照（F10 契约，见 f10-plan.md §2.1；本文件由 F09b 按契约
 * 先行落下，F10 落地时以其实现为准合并——形状与契约一致，不另起模型）。
 *
 * 快照是只读值对象：解析期（导入/激活）一次性建成并缓存；键盘热路径
 * 只 peek，不解析、不扫目录、不解码大图。来源文件永远是真相：
 * sourceHash 变化即缓存失效重建；generation 每次重建 +1。
 */
data class SkinSnapshot(
    /** 导入后分配的稳定 id（skins/<id>/ 目录名；内置包为 pack:<slug>）。 */
    val skinId: String,
    val name: String,
    val source: SkinSource,
    /** 源文件 sha256：缓存失效依据。 */
    val sourceHash: String,
    /** 快照代次：每次重建 +1（诊断行与编辑器据此反映快照状态）。 */
    val generation: Int,
    /** 布局半边：复用现有 LayoutModel。 */
    val layout: com.jobeen.hime.skin.layout.LayoutModel,
    /** 外观半边。 */
    val style: SkinStyle,
    /** 解包/提取后的资产目录（skins/<id>/assets；内置包无解包目录时为空目录）。 */
    val assetDir: File,
)

/** 快照来源；BUNDLED_THEME 为 F09b 内置主题包新增，其余四项与 F10 契约一致。 */
enum class SkinSource {
    BDS,
    TRIME_YAML,
    SONGYAN_JSON,
    HIME_JSON,
    BUNDLED_THEME,
}

data class SkinStyle(
    /** 角色名 -> #RRGGBB（浅色槽）。 */
    val colors: Map<String, String>,
    /** 角色名 -> #RRGGBB（深色槽；单变体包为空）。 */
    val darkColors: Map<String, String>,
    /** 背景图资产逻辑 id（经 SkinImageStore 解析；null = 纯色背景）。 */
    val backgroundImage: String?,
    val backgroundColor: String?,
    val typography: Typography,
    val keycap: Keycap,
    val spacing: Spacing,
    /** 具名键面样式（诊断行的 no-key-styles 分支即指此表）。 */
    val keyStyles: Map<String, KeyFaceStyle>,
)

data class Typography(
    val keySizeSp: Float? = null,
    val secondarySizeSp: Float? = null,
    val candidateSizeSp: Float? = null,
    val family: String? = null,
)

data class Keycap(
    val cornerRadiusDp: Float? = null,
    val borderWidthDp: Float? = null,
    val shadow: Boolean? = null,
)

data class Spacing(
    val visualInsetXDdp: Float? = null,
    val visualInsetYDp: Float? = null,
)

data class KeyFaceStyle(
    val background: String? = null,
    val textColor: String? = null,
)
