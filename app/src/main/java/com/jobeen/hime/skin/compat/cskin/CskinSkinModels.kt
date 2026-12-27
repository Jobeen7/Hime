// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat.cskin

/**
 * Clean Cskin configuration, layout, button, and visual-effect models.
 *
 * Pure Kotlin models with zero Android framework dependencies so parsing,
 * validation, and state evaluation remain cleanly testable on the JVM.
 */

data class CskinSkinConfig(
    val schemaVersion: Int = 1,
    val name: String = "",
    val author: String = "",
    val fontFace: List<CskinFontFace> = emptyList(),
    val keySound: CskinKeySoundConfig? = null,
    val blur: CskinBlurConfig? = null,
    val shadow: CskinShadowConfig? = null,
    val alpha: Float = 1f,
    val candidateContextMenu: List<CskinCandidateMenuEntry> = emptyList(),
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

data class CskinBlurConfig(
    val enabled: Boolean = false,
    val radius: Float = 0f,
    val strength: Float = 0f,
    val tintColor: Int? = null,
    val tintAlpha: Float = 0.72f,
    val preferPublicWindow: Boolean = false,
) {
    fun sanitized(): CskinBlurConfig = copy(
        radius = radius.coerceIn(0f, 120f),
        strength = strength.coerceIn(0f, 100f),
        tintAlpha = tintAlpha.coerceIn(0f, 1f),
    )

    fun effectiveRadiusPx(density: Float): Int {
        val dp = if (radius > 0f) radius else (strength / 100f) * 32f
        return (dp * density).toInt().coerceIn(0, 200)
    }
}

data class CskinShadowConfig(
    val enabled: Boolean = true,
    val color: Int? = null,
    val radius: Float = 2f,
    val offsetX: Float = 0f,
    val offsetY: Float = 1f,
    val spread: Float = 0f,
) {
    fun sanitized(): CskinShadowConfig = copy(
        radius = radius.coerceIn(0f, 32f),
        offsetX = offsetX.coerceIn(-16f, 16f),
        offsetY = offsetY.coerceIn(-16f, 16f),
        spread = spread.coerceIn(-8f, 8f),
    )
}

data class CskinCandidateMenuEntry(
    val id: String = "",
    val title: String,
    val action: String = "select",
)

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
    val lowerEdgeHeight: Float = 1.5f,
    val borderColor: Int? = null,
    val borderSize: Float = 0f,
    val cornerRadius: Float = 0f,
    val continuousCorners: Boolean = true,
    val alpha: Float = 1f,
    val blur: CskinBlurConfig? = null,
    val shadow: CskinShadowConfig? = null,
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
    val type: String? = null,
    val dataSource: String? = null,
    val maxColumns: Int? = null,
)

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
    val alpha: Float = 1f,
    val blur: CskinBlurConfig? = null,
    val shadow: CskinShadowConfig? = null,
    val backgroundStyleName: String? = null,
    val toolbarBackgroundStyleName: String? = null,
    val panelBackgroundStyleName: String? = null,
    val candidateContextMenu: List<CskinCandidateMenuEntry> = emptyList(),
    val keyboardLayout: List<CskinLayoutNode> = emptyList(),
    val toolbarLayout: List<CskinLayoutNode> = emptyList(),
    val horizontalCandidatesLayout: List<CskinLayoutNode> = emptyList(),
    val verticalCandidatesLayout: List<CskinLayoutNode> = emptyList(),
    val buttons: Map<String, CskinButtonDef> = emptyMap(),
    val styles: Map<String, CskinStyleDef> = emptyMap(),
    val stackSizes: Map<String, CskinSize> = emptyMap(),
    val notifications: Map<String, Map<String, Any?>> = emptyMap(),
    val toolbarEntries: List<CskinToolbarEntry> = emptyList(),
    val topLevelKeyCount: Int = 0,
)

/**
 * Structured parse error hierarchy so callers can diagnose invalid skin files
 * cleanly without silently falling back to legacy converters.
 */
sealed interface CskinParseError {
    data object EmptyInput : CskinParseError
    data class SizeLimitExceeded(val bytes: Int, val limit: Int) : CskinParseError
    data class InvalidRoot(val reason: String) : CskinParseError
    data class YamlSyntaxError(val message: String) : CskinParseError
}

sealed interface CskinParseResult<out T> {
    data class Success<T>(val value: T, val warnings: List<String> = emptyList()) : CskinParseResult<T>
    data class Failure(val error: CskinParseError) : CskinParseResult<Nothing>
}

/**
 * Parses Cskin hex colors in `#RRGGBB` or CSS-order `#RRGGBBAA` (alpha last),
 * returning an Android ARGB Int. Ultra-low alpha values (e.g. `#FFFFFF03`)
 * are preserved verbatim instead of being coerced to opaque colors.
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

/** Multiplies a color's existing alpha channel by [multiplier] in 0..1. */
fun applyAlphaMultiplier(argb: Int, multiplier: Float): Int {
    val clamped = multiplier.coerceIn(0f, 1f)
    val a = ((argb ushr 24) and 0xFF)
    val outA = (a * clamped).toInt().coerceIn(0, 255)
    return (outA shl 24) or (argb and 0x00FFFFFF)
}
