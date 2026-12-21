// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat.cskin

/**
 * 外部皮肤（Cskin）`.cskin` / `.hskin` 皮肤模型：配置、布局文档、按键与样式。
 *
 * 这些模型只承载解析结果，不依赖 Android 框架类型（颜色以 ARGB Int 表示，
 * 尺寸以 pt/dp 数值与比例表示），供单元测试与转换器共用。
 */

data class CskinSkinConfig(
    val schemaVersion: Int = 1,
    val name: String = "",
    val author: String = "",
    val fontFace: List<CskinFontFace> = emptyList(),
    val keySound: CskinKeySoundConfig? = null,
    val keyboards: Map<String, CskinDeviceRoutes> = emptyMap(),
)

data class CskinFontFace(
    val url: String? = null,
    val name: String? = null,
    val ranges: List<IntRange> = emptyList(),
)

data class CskinKeySoundConfig(
    val input: String? = null,
    val delete: String? = null,
    val system: String? = null,
    val actions: List<Pair<Map<String, Any?>, String>> = emptyList(),
)

data class CskinDeviceRoutes(
    val phone: CskinOrientationRoutes? = null,
    val pad: CskinOrientationRoutes? = null,
)

data class CskinOrientationRoutes(
    val portrait: String? = null,
    val landscape: String? = null,
    val floating: String? = null,
)

/** 尺寸量：固定 pt、比例（占父容器）或自动。 */
sealed interface CskinDimension {
    data class Fixed(val pt: Float) : CskinDimension
    data class Fraction(val ratio: Float) : CskinDimension
    data object Auto : CskinDimension

    fun resolve(total: Float): Float? = when (this) {
        is Fixed -> pt
        is Fraction -> total * ratio
        Auto -> null
    }
}

data class CskinSize(
    val width: CskinDimension = CskinDimension.Auto,
    val height: CskinDimension = CskinDimension.Auto,
)

enum class CskinAlignment {
    LEFT_TOP, CENTER_TOP, RIGHT_TOP,
    LEFT, CENTER, RIGHT,
    LEFT_BOTTOM, CENTER_BOTTOM, RIGHT_BOTTOM,
}

/** 点击热区与可视区域分离声明（`bounds`）。 */
data class CskinBounds(
    val width: CskinDimension = CskinDimension.Fraction(1f),
    val height: CskinDimension = CskinDimension.Fraction(1f),
    val alignment: CskinAlignment = CskinAlignment.CENTER,
)

data class CskinInsets(
    val top: Float = 0f,
    val left: Float = 0f,
    val bottom: Float = 0f,
    val right: Float = 0f,
)

sealed interface CskinLayoutNode {
    data class HStack(
        val styleName: String? = null,
        val subviews: List<CskinLayoutNode> = emptyList(),
    ) : CskinLayoutNode

    data class VStack(
        val styleName: String? = null,
        val subviews: List<CskinLayoutNode> = emptyList(),
    ) : CskinLayoutNode

    data class Cell(val buttonName: String) : CskinLayoutNode
}

enum class CskinStyleType {
    GEOMETRY, TEXT, SYSTEM_IMAGE, ASSET_IMAGE, FILE_IMAGE,
}

data class CskinStyleDef(
    val name: String,
    val type: CskinStyleType,
    val normalColor: Int? = null,
    val highlightColor: Int? = null,
    val normalLowerEdgeColor: Int? = null,
    val highlightLowerEdgeColor: Int? = null,
    val borderColor: Int? = null,
    val borderSize: Float = 0f,
    val cornerRadius: Float = 0f,
    val insets: CskinInsets = CskinInsets(),
    val text: String? = null,
    val fontSize: Float = 18f,
    val fontWeight: String? = null,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val androidSystemImage: String? = null,
    val iosSystemImage: String? = null,
    val assetImageName: String? = null,
    val normalImageRef: String? = null,
    val highlightImageRef: String? = null,
)

/**
 * 按键覆盖项（基础 / 状态 / 大写 / 锁定 / 预编辑态通用）。
 * `clear*` 表示源文件显式写 `~` 或 null 清空继承值（Schema v2 语义）。
 */
data class CskinButtonOverride(
    val backgroundStyle: String? = null,
    val foregroundStyles: List<String>? = null,
    val clearForeground: Boolean = false,
    val action: Any? = null,
    val repeatAction: Any? = null,
    val swipeUpAction: Any? = null,
    val swipeDownAction: Any? = null,
    val clearSwipeUp: Boolean = false,
    val clearSwipeDown: Boolean = false,
    val hintStyle: String? = null,
    val clearHintStyle: Boolean = false,
    val hintSymbolsStyle: String? = null,
    val clearHintSymbolsStyle: Boolean = false,
    val disabled: Boolean? = null,
    val zPosition: Float? = null,
    val pressedZPosition: Float? = null,
) {
    /** 覆盖项是否为空（无任何有效字段）。 */
    fun isEmpty(): Boolean =
        backgroundStyle == null && foregroundStyles == null && !clearForeground &&
            action == null && repeatAction == null &&
            swipeUpAction == null && swipeDownAction == null &&
            !clearSwipeUp && !clearSwipeDown &&
            hintStyle == null && !clearHintStyle &&
            hintSymbolsStyle == null && !clearHintSymbolsStyle &&
            disabled == null && zPosition == null && pressedZPosition == null
}

data class CskinWhenCondition(
    val rimeOptionName: String? = null,
    val rimeOptionValue: Boolean = true,
    val rimeSchemas: Set<String>? = null,
    val returnKeyTypes: Set<Int>? = null,
    val returnKeyEnabled: Boolean? = null,
    val hasText: Boolean? = null,
    val preediting: Boolean? = null,
    val skinStateKey: String? = null,
    val skinStateValues: Set<String>? = null,
    val symbolicKeyboardLocked: Boolean? = null,
)

data class CskinStateRule(
    val whenCondition: CskinWhenCondition,
    val overrideData: CskinButtonOverride,
    val uppercased: CskinButtonOverride? = null,
    val capsLocked: CskinButtonOverride? = null,
    val preediting: CskinButtonOverride? = null,
)

data class CskinButtonDef(
    val name: String,
    val size: CskinSize = CskinSize(),
    val bounds: CskinBounds? = null,
    val base: CskinButtonOverride,
    val uppercased: CskinButtonOverride? = null,
    val capsLocked: CskinButtonOverride? = null,
    val preediting: CskinButtonOverride? = null,
    val split: CskinButtonOverride? = null,
    val splitSize: CskinSize? = null,
    val states: List<CskinStateRule> = emptyList(),
    val animations: List<String> = emptyList(),
    val hintStyle: String? = null,
    val hintSymbolsStyle: String? = null,
    val swipeUpForegroundStyle: String? = null,
    val swipeDownForegroundStyle: String? = null,
    /** 集合类单元格类型（如 horizontalSymbols 工具栏横滑区）。 */
    val type: String? = null,
    val dataSource: String? = null,
    val maxColumns: Int? = null,
)

/** 工具栏横滑数据源条目（horizontalSymbols*DataSource）。 */
data class CskinToolbarEntry(
    val label: String = "",
    val action: Any? = null,
    val styleName: String? = null,
)

data class CskinLayoutDocument(
    val preeditHeight: Float = 24f,
    val toolbarHeight: Float = 44f,
    val keyboardHeight: Float = 216f,
    val floatTargetScaleX: Float = 1f,
    val floatTargetScaleY: Float = 1f,
    val floatKeyboardAlpha: Float = 0.95f,
    val floatKeyboardLocked: Boolean = false,
    val keyboardLayout: List<CskinLayoutNode> = emptyList(),
    val toolbarLayout: List<CskinLayoutNode> = emptyList(),
    val horizontalCandidatesLayout: List<CskinLayoutNode> = emptyList(),
    val verticalCandidatesLayout: List<CskinLayoutNode> = emptyList(),
    val buttons: Map<String, CskinButtonDef> = emptyMap(),
    val styles: Map<String, CskinStyleDef> = emptyMap(),
    val stackSizes: Map<String, CskinSize> = emptyMap(),
    val notifications: Map<String, Map<String, Any?>> = emptyMap(),
    val toolbarEntries: List<CskinToolbarEntry> = emptyList(),
    /** 顶层键总数（含样式、通知、栈尺寸与按键），诊断与样本核对用。 */
    val topLevelKeyCount: Int = 0,
)

/**
 * 解析外部皮肤色值：`#RRGGBB` / `#RRGGBBAA`（alpha 在末尾，CSS 口径）/
 * 缺 `#` 容错；返回 ARGB Int。无法解析返回 null。
 */
fun parseCskinColor(raw: Any?): Int? {
    var s = raw?.toString()?.trim() ?: return null
    if (s.startsWith("#")) s = s.substring(1)
    if (s.isEmpty() || !s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
        return null
    }
    return when (s.length) {
        6 -> (0xFF shl 24) or s.toInt(16)
        8 -> {
            val rgb = s.substring(0, 6).toInt(16)
            val a = s.substring(6, 8).toInt(16)
            (a shl 24) or rgb
        }
        else -> null
    }
}
