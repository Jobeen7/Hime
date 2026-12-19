// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.StyledKeyDrawable
import com.jobeen.hime.input.keyboard.key.borderedKeyBackgroundDrawable
import com.jobeen.hime.skin.model.KeyGradient
import kotlin.math.roundToInt

/**
 * 键面共享核心（施工方案 §2.3 第 2 条）：
 * 把 KeyView 的键绘制拆成「决议（纯函数）+ 绘制（同一份 Drawable）」，
 * 真机 KeyView 与编辑器预览都调它。
 *
 * - 决议 [resolveFace]：与 KeyView.setupBackgroundWithPress /
 *   strokeColorFor / defaultMainTextColor 逐字同义的纯函数；
 *   KeyView 本身改调它，真机行为零变化；
 * - 绘制 [stateDrawable]：按键态构造与真机完全相同的 Drawable
 *   （平面走 borderedKeyBackgroundDrawable，样式面走
 *   StyledKeyDrawable）；预览把同一 Drawable 画进同一几何矩形，
 *   背景/配色一期即同源，不留「未同源」尾巴；
 * - 文字：主文字色与真机同口径（图标染色 > 皮肤文字色 > 变体色），
 *   字号按 DIP 计（与 TextKeyView 同口径——注意不是 SP），
 *   放不下时走同一纯函数 [com.jobeen.hime.input.keyboard.key.confirmLabelFitSize] 缩字。
 * - 态：键面只有常态/按压两态 Drawable（贴图四槽实为常态／按压 +
 *   左连／右连选型，见 KeyFaceStyle）；禁用态只有整体透明度 0.3
 *   一种表现（KeyView.setEnabled），无贴图／颜色分支；选中态是
 *   候选的概念，键面没有“选中”态。
 */
object KeyFacePainter {

    /** 一键的全部绘制决议（纯数据，可单测、可比对）。 */
    data class KeyFace(
        val fillColor: Int,
        val pressedColor: Int,
        val strokeColor: Int,
        val pressedStrokeColor: Int,
        val strokeWidthDp: Float,
        val radiusDp: Float,
        val hasShape: Boolean,
        val styled: Boolean,
        val gradient: KeyGradient?,
        val pressedGradient: KeyGradient?,
        val shadowNormal: com.jobeen.hime.skin.model.KeyShadowLayer?,
        val shadowPressed: com.jobeen.hime.skin.model.KeyShadowLayer?,
        val lowerEdgeColor: Int?,
        val pressedLowerEdgeColor: Int?,
        val innerShadowNormal: com.jobeen.hime.skin.model.KeyShadowLayer?,
        val innerShadowPressed: com.jobeen.hime.skin.model.KeyShadowLayer?,
        val continuous: Boolean,
        val textColor: Int,
        val pressedTextColor: Int,
        val altTextColor: Int?,
        /** 全局键阴影（快照阴影页；单键样式阴影优先于它）。 */
        val globalShadowColor: Int?,
        val globalShadowDp: Float,
        val globalShadowDyDp: Float,
        /** 主文字全局缩放（快照字号页；1 = 不缩放）。 */
        val textScale: Float,
    ) {
        /** 本键是否画阴影（单键样式阴影或全局阴影任一生效）。 */
        val hasShadow: Boolean
            get() = (shadowNormal != null || shadowPressed != null) ||
                (globalShadowColor != null && globalShadowDp > 0f)
    }

    /**
     * 键面决议：与 KeyView.setupBackgroundWithPress + strokeColorFor
     * + BaseKeyboard.defaultMainTextColor 同义。
     *
     * @param backgroundOverride 运行时覆盖（最优先；null = 无覆盖）
     * @param bordered 键是否有边框形（KeyView 实例变量，默认 true）
     * @param borderStroke 描边是否绘制（KeyView 实例变量，默认 true）
     */
    fun resolveFace(
        colors: KeyboardColors.ColorScheme,
        def: KeyDef,
        backgroundOverride: Int? = null,
        bordered: Boolean = true,
        borderStroke: Boolean = true,
        modifierState: com.jobeen.hime.skin.runtime.KeyColorChain.State =
            com.jobeen.hime.skin.runtime.KeyColorChain.State(),
    ): KeyFace = resolveFace(
        colors, def.appearance, backgroundOverride, bordered, borderStroke,
        modifierState,
    )

    /** 同上，入参为外观（KeyView.def 即外观）。 */
    fun resolveFace(
        colors: KeyboardColors.ColorScheme,
        appearance: KeyDef.Appearance,
        backgroundOverride: Int? = null,
        bordered: Boolean = true,
        borderStroke: Boolean = true,
        modifierState: com.jobeen.hime.skin.runtime.KeyColorChain.State =
            com.jobeen.hime.skin.runtime.KeyColorChain.State(),
    ): KeyFace {
        val a = appearance
        // 单键样式色优先；无样式时与原逻辑逐字节一致。
        val variantFace = when (a.variant) {
            KeyDef.Appearance.Variant.Normal,
            KeyDef.Appearance.Variant.AltForeground -> colors.keyBackground
            KeyDef.Appearance.Variant.Alternative -> colors.specialKeyBackground
            KeyDef.Appearance.Variant.Accent -> colors.accentKeyBackground
            KeyDef.Appearance.Variant.None -> Color.TRANSPARENT
        }
        // 逐键颜色优先级链（补缺批成文）：theme<keyType<键 colors
        // <modifierActive<modifierLocked<pressed，经 KeyColorChain
        // 解析；运行时覆盖仍最优先。modifier 层由外观槽位供色，
        // 状态由调用方经 modifierState 传入（缺省未激活）。
        val pressedVariant = when (a.variant) {
            KeyDef.Appearance.Variant.Normal,
            KeyDef.Appearance.Variant.AltForeground -> colors.keyPressed
            KeyDef.Appearance.Variant.Alternative -> colors.specialKeyPressed
            KeyDef.Appearance.Variant.Accent -> colors.accentKeyPressed
            KeyDef.Appearance.Variant.None -> Color.TRANSPARENT
        }
        val chainLayers = com.jobeen.hime.skin.runtime.KeyColorChain.Layers(
            theme = mapOf(
                com.jobeen.hime.skin.model.KeyStyleRole.FACE to colors.keyBackground,
                com.jobeen.hime.skin.model.KeyStyleRole.PRESSED to colors.keyPressed,
            ),
            keyType = mapOf(
                com.jobeen.hime.skin.model.KeyStyleRole.FACE to variantFace,
                com.jobeen.hime.skin.model.KeyStyleRole.PRESSED to pressedVariant,
            ),
            key = buildMap {
                a.skinFaceColor?.let {
                    put(com.jobeen.hime.skin.model.KeyStyleRole.FACE, it)
                }
                a.skinPressedColor?.let {
                    put(com.jobeen.hime.skin.model.KeyStyleRole.PRESSED, it)
                }
            },
            modifierActive = buildMap {
                a.skinModifierActiveFaceColor?.let {
                    put(com.jobeen.hime.skin.model.KeyStyleRole.FACE, it)
                }
            },
            modifierLocked = buildMap {
                a.skinModifierLockedFaceColor?.let {
                    put(com.jobeen.hime.skin.model.KeyStyleRole.FACE, it)
                }
            },
        )
        val fill = backgroundOverride ?: com.jobeen.hime.skin.runtime
            .KeyColorChain.resolve(
                com.jobeen.hime.skin.model.KeyStyleRole.FACE,
                chainLayers, modifierState,
            ) ?: variantFace
        val pressed = com.jobeen.hime.skin.runtime.KeyColorChain.resolve(
            com.jobeen.hime.skin.model.KeyStyleRole.PRESSED,
            chainLayers,
            modifierState.copy(pressed = true),
        ) ?: pressedVariant
        val hasShape = (bordered && a.border != KeyDef.Appearance.Border.Off) ||
            a.border == KeyDef.Appearance.Border.On
        // 样式几何面（渐变/阴影/内阴影/描边/圆角/下边缘任一指定）→ 样式键面；
        // 全无时与原逻辑逐字节一致（旧形）。全局阴影开启时同样走
        // 样式键面（StyledKeyDrawable 画阴影），无阴影时恒为旧形。
        // 内阴影须进样式面，否则 resolveFace 只记决议、stateDrawable
        // 仍走旧形，两路都不画内阴影（D12 内阴影验收即成空断言）。
        val globalShadowActive = colors.keyShadowColor != null && colors.keyShadowDp > 0f
        val styled = a.skinGradient != null || a.skinPressedGradient != null ||
            a.skinShadow != null || a.skinInnerShadow != null || a.skinBorderWidthDp != null ||
            a.skinPressedBorderColor != null || a.skinLowerEdgeColor != null ||
            a.skinPressedLowerEdgeColor != null ||
            a.skinCornerRadiusDp != null || a.skinCornerCurve != null ||
            globalShadowActive
        val strokeWidthDp = a.skinBorderWidthDp ?: colors.keyBorderWidthDp
        val radiusDp = a.skinCornerRadiusDp ?: colors.cornerRadius
        // 主文字色：图标染色 > 皮肤文字色 > 变体色（与 TextKeyView 构造期同口径）。
        val textColor = a.skinIconTintColor ?: a.skinTextColor ?: when (a.variant) {
            KeyDef.Appearance.Variant.Normal,
            KeyDef.Appearance.Variant.AltForeground -> colors.keyText
            KeyDef.Appearance.Variant.Alternative -> colors.specialKeyText
            KeyDef.Appearance.Variant.Accent -> colors.accentKeyText
            KeyDef.Appearance.Variant.None -> colors.keyText
        }
        return KeyFace(
            fillColor = fill,
            pressedColor = pressed,
            strokeColor = strokeColorFor(colors, a, pressed = false, borderStroke),
            pressedStrokeColor = strokeColorFor(colors, a, pressed = true, borderStroke),
            strokeWidthDp = strokeWidthDp,
            radiusDp = radiusDp,
            hasShape = hasShape,
            styled = styled,
            gradient = a.skinGradient,
            pressedGradient = a.skinPressedGradient,
            shadowNormal = a.skinShadow?.normal,
            shadowPressed = a.skinShadow?.pressed ?: a.skinShadow?.normal,
            lowerEdgeColor = a.skinLowerEdgeColor,
            pressedLowerEdgeColor = a.skinPressedLowerEdgeColor ?: a.skinLowerEdgeColor,
            innerShadowNormal = a.skinInnerShadow?.normal,
            innerShadowPressed = a.skinInnerShadow?.pressed ?: a.skinInnerShadow?.normal,
            continuous = a.skinCornerCurve ==
                com.jobeen.hime.skin.model.KeyCornerCurve.CONTINUOUS,
            textColor = textColor,
            pressedTextColor = a.skinPressedTextColor ?: textColor,
            altTextColor = a.skinAltTextColor,
            globalShadowColor = colors.keyShadowColor,
            globalShadowDp = colors.keyShadowDp,
            globalShadowDyDp = colors.keyShadowDyDp,
            textScale = colors.keyTextScale,
        )
    }

    /** 描边色：与 KeyView.strokeColorFor 同义（按压描边未指定时回落常态描边）。 */
    fun strokeColorFor(
        colors: KeyboardColors.ColorScheme,
        appearance: KeyDef.Appearance,
        pressed: Boolean,
        borderStroke: Boolean = true,
    ): Int {
        var strokeColor = if (pressed) {
            appearance.skinPressedBorderColor ?: appearance.skinBorderColor
        } else {
            appearance.skinBorderColor
        } ?: when (appearance.variant) {
            KeyDef.Appearance.Variant.Alternative -> colors.specialKeyBorderStroke
            KeyDef.Appearance.Variant.Accent -> colors.accentKeyBorderStroke
            else -> colors.keyBorderStroke
        }
        if (!borderStroke) strokeColor = Color.TRANSPARENT
        return strokeColor
    }

    /** 主文字默认色：与 BaseKeyboard.defaultMainTextColor 同义（供预览与单测共用）。 */
    fun defaultMainTextColor(
        colors: KeyboardColors.ColorScheme,
        appearance: KeyDef.Appearance,
    ): Int = appearance.skinIconTintColor ?: appearance.skinTextColor ?: when (appearance.variant) {
        KeyDef.Appearance.Variant.Normal,
        KeyDef.Appearance.Variant.AltForeground -> colors.keyText
        KeyDef.Appearance.Variant.Alternative -> colors.specialKeyText
        KeyDef.Appearance.Variant.Accent -> colors.accentKeyText
        KeyDef.Appearance.Variant.None -> colors.keyText
    }

    /**
     * 按态键面 Drawable：与 KeyView.setupBackgroundWithPress 构造的
     * normalBg/pressedBg 同物（同类、同参）。真机侧直接用它组装
     * LayerDrawable；预览侧直接画它。
     *
     * 边距以像素传入：真机传 KeyView 的四边内缩；预览传 0 并把矩形
     * 预先内缩——两种画法逐像素一致（Drawable 只在 bounds 内画，
     * 圆角为绝对值，不随 bounds 变）。
     */
    fun stateDrawable(
        face: KeyFace,
        pressed: Boolean,
        density: Float,
        hMarginLeftPx: Int = 0,
        vMarginTopPx: Int = 0,
        hMarginRightPx: Int = 0,
        vMarginBottomPx: Int = 0,
    ): Drawable {
        val radiusPx = face.radiusDp * density
        val strokeWidthPx = (face.strokeWidthDp * density).roundToInt()
            .coerceAtLeast(0)
        val fill = if (pressed) face.pressedColor else face.fillColor
        val stroke = if (pressed) face.pressedStrokeColor else face.strokeColor
        // 无边框键（与 KeyView.setupBackgroundWithPress 同口径）：
        // 常态全透明、按压态纯按压色——样式面/全局阴影也不改变
        // 这一分支（真机旧逻辑即如此，预览必须与之一致）。
        if (!face.hasShape) {
            return if (pressed) {
                InsetDrawable(
                    ColorDrawable(fill),
                    hMarginLeftPx, vMarginTopPx, hMarginRightPx, vMarginBottomPx,
                )
            } else {
                ColorDrawable(Color.TRANSPARENT)
            }
        }
        return if (face.styled) {
            styledDrawable(face, pressed, radiusPx, strokeWidthPx, density)
                .withInsets(hMarginLeftPx, vMarginTopPx, hMarginRightPx, vMarginBottomPx)
        } else {
            borderedKeyBackgroundDrawable(
                fill, stroke, radiusPx, strokeWidthPx,
                hMarginLeftPx, vMarginTopPx, hMarginRightPx, vMarginBottomPx,
            )
        }
    }

    private fun styledDrawable(
        face: KeyFace,
        pressed: Boolean,
        radiusPx: Float,
        strokeWidthPx: Int,
        density: Float,
    ): Drawable {
        val gradient = if (pressed) face.pressedGradient else face.gradient
        val shadow = (if (pressed) face.shadowPressed else face.shadowNormal)
            ?: face.globalShadowColor?.takeIf { face.globalShadowDp > 0f }?.let {
                com.jobeen.hime.skin.model.KeyShadowLayer(
                    color = it,
                    opacity = 1f,
                    radiusDp = face.globalShadowDp,
                    offsetXDp = 0f,
                    offsetYDp = face.globalShadowDyDp,
                )
            }
        val innerShadow = if (pressed) face.innerShadowPressed else face.innerShadowNormal
        val lowerEdge = if (pressed) face.pressedLowerEdgeColor else face.lowerEdgeColor
        val fill = if (pressed) face.pressedColor else face.fillColor
        val stroke = if (pressed) face.pressedStrokeColor else face.strokeColor
        // 与 KeyView.styledFaceDrawable 同参：阴影半径/偏移按 dp→px 换算，
        // 下边缘条固定 1dp（对端只给颜色、不给厚度）。
        return StyledKeyDrawable(
            solidColor = fill,
            gradient = gradient,
            cornerRadiusPx = radiusPx,
            strokeWidthPx = strokeWidthPx,
            strokeColor = stroke,
            continuous = face.continuous,
            shadowColor = shadow?.effectiveColor(),
            shadowRadiusPx = shadow?.let { it.radiusDp * density } ?: 0f,
            shadowDxPx = shadow?.let { it.offsetXDp * density } ?: 0f,
            shadowDyPx = shadow?.let { it.offsetYDp * density } ?: 0f,
            lowerEdgeColor = lowerEdge,
            lowerEdgeHeightPx = if (lowerEdge != null) {
                density.toInt().coerceAtLeast(1)
            } else {
                0
            },
            innerShadowColor = innerShadow?.effectiveColor(),
            innerShadowRadiusPx = innerShadow?.let { it.radiusDp * density } ?: 0f,
            innerShadowDxPx = innerShadow?.let { it.offsetXDp * density } ?: 0f,
            innerShadowDyPx = innerShadow?.let { it.offsetYDp * density } ?: 0f,
        )
    }

    private fun Drawable.withInsets(l: Int, t: Int, r: Int, b: Int): Drawable =
        if (l == 0 && t == 0 && r == 0 && b == 0) {
            this
        } else {
            android.graphics.drawable.LayerDrawable(arrayOf(this)).apply {
                setLayerInset(0, l, t, r, b)
            }
        }

    /**
     * 预览画一键：同一 Drawable、同一几何矩形。
     * [rect] 已是键的最终矩形（含键间距内缩）；[density] 用于 dp→px。
     */
    fun drawFace(
        canvas: Canvas,
        rect: RectF,
        face: KeyFace,
        pressed: Boolean,
        density: Float,
    ) {
        if (rect.isEmpty) return
        val d = stateDrawable(face, pressed, density)
        d.setBounds(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        d.draw(canvas)
    }

    /** 预览画主文字：居中、DIP 字号、与真机同色；字号放不下时同函数缩字。 */
    fun drawLabel(
        canvas: Canvas,
        rect: RectF,
        text: String,
        textSizeDp: Float,
        textColor: Int,
        typeface: Typeface?,
        density: Float,
        paint: Paint,
    ) {
        if (text.isEmpty() || rect.isEmpty) return
        val keyWidthDp = rect.width() / density
        val fittedDp = com.jobeen.hime.input.keyboard.key.confirmLabelFitSize(
            keyWidthDp, textSizeDp,
        )
        paint.reset()
        paint.isAntiAlias = true
        paint.color = textColor
        paint.typeface = typeface
        paint.textAlign = Paint.Align.CENTER
        // m10：DIP→px 须用传入的 density（与上方的 keyWidthDp 同口径），
        // 不用 Resources.getSystem().displayMetrics（系统密度与编辑器
        // 画布密度不一致时，字号与键宽缩放脱节、预览与真机像素差）。
        paint.textSize = fittedDp * density
        val fm = paint.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, rect.centerX(), baseline, paint)
    }

    /** 键的显示文字：Text/ImageText 取 displayText；纯图标键与侧栏无文字。 */
    fun labelOf(def: KeyDef): String = when (val a = def.appearance) {
        is KeyDef.Appearance.Text -> a.displayText
        else -> ""
    }

    /**
     * 键的图标资源：纯图标键与图文键取 src，其余 0（无图标）。
     * 预览此前只画文字，纯图标键（上档/退格/回车/中英）全是空白键，
     * 与真机不符；真机 ImageKeyView 画的就是这份 src。
     */
    fun iconSrcOf(def: KeyDef): Int = when (val a = def.appearance) {
        is KeyDef.Appearance.Image -> a.src
        is KeyDef.Appearance.ImageText -> a.src
        else -> 0
    }

    /** 图标绘制边（dp）：iconSizeDp 有值取它，否则 24（真机同口径）。 */
    fun iconSizeDpOf(def: KeyDef): Float = when (val a = def.appearance) {
        is KeyDef.Appearance.Image -> a.iconSizeDp ?: 24f
        else -> 24f
    }

    /** 副文字（字母键标点提示）：AltText 取 altText，其余空。 */
    fun altLabelOf(def: KeyDef): String = when (val a = def.appearance) {
        is KeyDef.Appearance.AltText -> a.altText
        else -> ""
    }

    /** 副文字字号（dp）：skinAltTextSize 优先，否则 altTextSize。 */
    fun altLabelSizeDpOf(def: KeyDef): Float = when (val a = def.appearance) {
        is KeyDef.Appearance.AltText -> a.skinAltTextSize ?: a.altTextSize
        else -> 11f
    }

    /** 键的主文字请求字号（dp）：skinTextSize 优先，否则外观字号。 */
    fun labelSizeDpOf(def: KeyDef): Float = when (val a = def.appearance) {
        is KeyDef.Appearance.Text -> a.skinTextSize ?: a.textSize
        else -> 16f
    }
}
