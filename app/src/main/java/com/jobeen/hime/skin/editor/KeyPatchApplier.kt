// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.model.KeyStyleRole

/**
 * 单键补丁应用器（纯函数，可 JVM 单测；施工方案 §2.3 第 3 条）：
 * 把草稿/覆盖层的单键补丁打到一份 KeyDef 行结构上。
 *
 * 为什么走「重建一份布局打补丁」而不是改内存对象：
 * 键颜色字段只在键盘构造时读一次，改内存对象不会重排——
 * 所以这里永远返回新复制的 KeyDef，外观副本上的皮肤色槽
 * 由本函数写；出厂外观永不原地修改（KeyDef 的设计原意）。
 *
 * 定位 [KeyLayoutGeometry.KeyPath]：布局 id + 行 + 列（列是行内
 * 原始下标，含跨行键，与预览命中、草稿补丁同一口径）。
 * 字段 = [KeyStyleRole.jsonName]；值是颜色串（#RRGGBB 或配色
 * 角色引用，经 [resolveColor] 解析）或 null（删除该字段，回到继承）。
 * 越界定位与非法值跳过该条，不拒整批、不崩。
 */
object KeyPatchApplier {

    /** 对一整份行结构打补丁；无本布局的补丁时原样返回同一对象。 */
    fun apply(
        layoutId: String,
        keyLayout: List<List<KeyDef>>,
        patches: Map<KeyLayoutGeometry.KeyPath, Map<String, String?>>,
        resolveColor: (String) -> Int?,
    ): List<List<KeyDef>> {
        val mine = patches.filterKeys { it.layoutId == layoutId }
        if (mine.isEmpty()) return keyLayout
        return keyLayout.mapIndexed { r, row ->
            row.mapIndexed { c, def ->
                val patch = mine[KeyLayoutGeometry.KeyPath(layoutId, r, c)]
                    ?: return@mapIndexed def
                applyToDef(def, patch, resolveColor)
            }
        }
    }

    /** 对单个 KeyDef 打补丁（返回新副本；无有效字段时返回原对象）。 */
    fun applyToDef(
        def: KeyDef,
        patch: Map<String, String?>,
        resolveColor: (String) -> Int?,
    ): KeyDef {
        var appearance = def.appearance
        var changed = false
        for ((field, value) in patch) {
            val role = KeyStyleRole.byJsonName(field) ?: continue
            val parsed = value?.let { resolveColor(it) }
            // null 值 = 删除字段；非法值（解析不到）= 跳过该字段。
            if (value != null && parsed == null) continue
            val next = applyRole(appearance, role, parsed)
            if (next !== appearance) {
                appearance = next
                changed = true
            }
        }
        if (!changed) return def
        return KeyDef(appearance, def.behaviors, def.popups, def.id).also { it.copyDefVarsFrom(def) }
    }

    private fun applyRole(
        appearance: KeyDef.Appearance,
        role: KeyStyleRole,
        value: Int?,
    ): KeyDef.Appearance {
        val current = readRole(appearance, role)
        if (current == value) return appearance
        val copy = copyAppearance(appearance)
        when (role) {
            KeyStyleRole.FACE -> copy.skinFaceColor = value
            KeyStyleRole.PRESSED -> copy.skinPressedColor = value
            KeyStyleRole.TEXT -> copy.skinTextColor = value
            KeyStyleRole.ALT_TEXT -> copy.skinAltTextColor = value
            KeyStyleRole.BORDER -> copy.skinBorderColor = value
            KeyStyleRole.ICON -> copy.skinIconTintColor = value
            KeyStyleRole.PRESSED_BORDER -> copy.skinPressedBorderColor = value
            KeyStyleRole.LOWER_EDGE -> copy.skinLowerEdgeColor = value
            KeyStyleRole.PRESSED_LOWER_EDGE -> copy.skinPressedLowerEdgeColor = value
            KeyStyleRole.PRESSED_TEXT -> copy.skinPressedTextColor = value
        }
        return copy
    }

    private fun readRole(appearance: KeyDef.Appearance, role: KeyStyleRole): Int? =
        when (role) {
            KeyStyleRole.FACE -> appearance.skinFaceColor
            KeyStyleRole.PRESSED -> appearance.skinPressedColor
            KeyStyleRole.TEXT -> appearance.skinTextColor
            KeyStyleRole.ALT_TEXT -> appearance.skinAltTextColor
            KeyStyleRole.BORDER -> appearance.skinBorderColor
            KeyStyleRole.ICON -> appearance.skinIconTintColor
            KeyStyleRole.PRESSED_BORDER -> appearance.skinPressedBorderColor
            KeyStyleRole.LOWER_EDGE -> appearance.skinLowerEdgeColor
            KeyStyleRole.PRESSED_LOWER_EDGE -> appearance.skinPressedLowerEdgeColor
            KeyStyleRole.PRESSED_TEXT -> appearance.skinPressedTextColor
        }

    /** 外观深复制：同子类、同构造参数，再抄全部皮肤 var 槽位。 */
    fun copyAppearance(source: KeyDef.Appearance): KeyDef.Appearance {
        val copy = when (source) {
            is KeyDef.Appearance.AltText -> KeyDef.Appearance.AltText(
                displayText = source.displayText,
                altText = source.altText,
                altTextTranslationY = source.altTextTranslationY,
                mainTextTranslationY = source.mainTextTranslationY,
                altTextSize = source.altTextSize,
                textSize = source.textSize,
                textStyle = source.textStyle,
                percentWidth = source.percentWidth,
                variant = source.variant,
                border = source.border,
                margin = source.margin,
                viewId = source.viewId,
                visibility = source.visibility,
                rowSpan = source.rowSpan,
                alignSpanEnd = source.alignSpanEnd,
                spanCol = source.spanCol,
                spanColEnd = source.spanColEnd,
                spanStart = source.spanStart,
            )
            is KeyDef.Appearance.ImageText -> KeyDef.Appearance.ImageText(
                displayText = source.displayText,
                textSize = source.textSize,
                textStyle = source.textStyle,
                src = source.src,
                percentWidth = source.percentWidth,
                variant = source.variant,
                border = source.border,
                margin = source.margin,
                viewId = source.viewId,
                rowSpan = source.rowSpan,
                alignSpanEnd = source.alignSpanEnd,
                spanCol = source.spanCol,
                spanColEnd = source.spanColEnd,
                spanStart = source.spanStart,
            )
            is KeyDef.Appearance.Image -> KeyDef.Appearance.Image(
                src = source.src,
                percentWidth = source.percentWidth,
                variant = source.variant,
                border = source.border,
                margin = source.margin,
                viewId = source.viewId,
                rowSpan = source.rowSpan,
                alignSpanEnd = source.alignSpanEnd,
                iconSizeDp = source.iconSizeDp,
            )
            is KeyDef.Appearance.SidePannel -> KeyDef.Appearance.SidePannel(
                rowSpan = source.rowSpan,
                visableRow = source.visableRow,
                percentWidth = source.percentWidth,
                variant = source.variant,
                border = source.border,
                margin = source.margin,
                viewId = source.viewId,
                dualColumnInLandscape = source.dualColumnInLandscape,
            )
            is KeyDef.Appearance.Text -> KeyDef.Appearance.Text(
                displayText = source.displayText,
                textSize = source.textSize,
                textStyle = source.textStyle,
                percentWidth = source.percentWidth,
                variant = source.variant,
                border = source.border,
                margin = source.margin,
                viewId = source.viewId,
                visibility = source.visibility,
                rowSpan = source.rowSpan,
                alignSpanEnd = source.alignSpanEnd,
                spanCol = source.spanCol,
                spanColEnd = source.spanColEnd,
                spanStart = source.spanStart,
            )
        }
        copy.skinFaceColor = source.skinFaceColor
        copy.skinPressedColor = source.skinPressedColor
        copy.skinTextColor = source.skinTextColor
        copy.skinPressedTextColor = source.skinPressedTextColor
        copy.skinAltTextColor = source.skinAltTextColor
        copy.skinBorderColor = source.skinBorderColor
        copy.skinGradient = source.skinGradient
        copy.skinPressedGradient = source.skinPressedGradient
        copy.skinShadow = source.skinShadow
        copy.skinInnerShadow = source.skinInnerShadow
        copy.skinBorderWidthDp = source.skinBorderWidthDp
        copy.skinPressedBorderColor = source.skinPressedBorderColor
        copy.skinLowerEdgeColor = source.skinLowerEdgeColor
        copy.skinPressedLowerEdgeColor = source.skinPressedLowerEdgeColor
        copy.skinLowerEdgeHeightDp = source.skinLowerEdgeHeightDp
        copy.skinCornerRadiusDp = source.skinCornerRadiusDp
        copy.skinCornerCurve = source.skinCornerCurve
        copy.skinVisibleBounds = source.skinVisibleBounds
        copy.skinAnimations = source.skinAnimations
        copy.skinUppercasedTextColor = source.skinUppercasedTextColor
        copy.skinCapsLockedTextColor = source.skinCapsLockedTextColor
        copy.skinSwipeUpTextColor = source.skinSwipeUpTextColor
        copy.skinSwipeDownTextColor = source.skinSwipeDownTextColor
        copy.skinShowSwipeIndicators = source.skinShowSwipeIndicators
        copy.skinUppercasedTextSize = source.skinUppercasedTextSize
        copy.skinCapsLockedTextSize = source.skinCapsLockedTextSize
        copy.skinSwipeUpTextSize = source.skinSwipeUpTextSize
        copy.skinSwipeDownTextSize = source.skinSwipeDownTextSize
        copy.skinIconTintColor = source.skinIconTintColor
        copy.skinTextSize = source.skinTextSize
        copy.skinAltTextSize = source.skinAltTextSize
        copy.skinHInsetDp = source.skinHInsetDp
        copy.skinVInsetDp = source.skinVInsetDp
        copy.skinLeftInsetDp = source.skinLeftInsetDp
        copy.skinRightInsetDp = source.skinRightInsetDp
        copy.skinTopInsetDp = source.skinTopInsetDp
        copy.skinBottomInsetDp = source.skinBottomInsetDp
        copy.skinImageAssetId = source.skinImageAssetId
        copy.skinFaceContentMode = source.skinFaceContentMode
        copy.skinFaceSpriteRef = source.skinFaceSpriteRef
        copy.skinTopText = source.skinTopText
        copy.skinAltTextFromSkin = source.skinAltTextFromSkin
        copy.skinKeyAnimation = source.skinKeyAnimation
        copy.skinContentBiasX = source.skinContentBiasX
        copy.skinContentBiasY = source.skinContentBiasY
        copy.skinHeightFactor = source.skinHeightFactor
        copy.skinForegroundLayers = source.skinForegroundLayers
        copy.skinCskinLayers = source.skinCskinLayers
        copy.skinFontSnapshot = source.skinFontSnapshot
        copy.skinFontFamily = source.skinFontFamily
        copy.skinAltFontFamily = source.skinAltFontFamily
        copy.skinFontWeight = source.skinFontWeight
        copy.skinAltFontWeight = source.skinAltFontWeight
        copy.skinHidePrimaryText = source.skinHidePrimaryText
        copy.skinSpriteMaps = source.skinSpriteMaps
        copy.symbolZoneSymbols = source.symbolZoneSymbols
        copy.skinHintSymbolsStyle = source.skinHintSymbolsStyle
        copy.skinHintSymbolsGridStyle = source.skinHintSymbolsGridStyle
        copy.skinHintBubble = source.skinHintBubble
        copy.skinIconSymbol = source.skinIconSymbol
        copy.skinIconSizeDp = source.skinIconSizeDp
        copy.skinPressedIconSymbol = source.skinPressedIconSymbol
        copy.skinPressedImageAssetId = source.skinPressedImageAssetId
        copy.skinPressedFaceContentMode = source.skinPressedFaceContentMode
        copy.skinPressedFaceSpriteRef = source.skinPressedFaceSpriteRef
        copy.skinDynamicText = source.skinDynamicText
        copy.skinDynamicFallback = source.skinDynamicFallback
        return copy
    }

    /** 补丁值解析：hex 直解，否则按配色角色键走解析器；都解不出返回 null。 */
    fun defaultResolveColor(resolver: SkinColorResolver): (String) -> Int? = { raw ->
        SkinColorRoles.parseHex(raw) ?: resolver.resolve(raw)
    }
}
