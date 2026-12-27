// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.impl

import android.content.Context
import android.view.MotionEvent
import android.view.ViewGroup
import com.jobeen.hime.input.keyboard.key.CskinAssetImageDecoder
import com.jobeen.hime.input.keyboard.key.CskinBackdropBlur
import com.jobeen.hime.input.keyboard.key.CskinLayersView
import com.jobeen.hime.input.keyboard.key.CskinShadowLayer
import com.jobeen.hime.skin.compat.cskin.CskinAlignment
import com.jobeen.hime.skin.compat.cskin.CskinButtonDef
import com.jobeen.hime.skin.compat.cskin.CskinDimension
import com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument
import com.jobeen.hime.skin.compat.cskin.CskinLayoutNode
import com.jobeen.hime.skin.compat.cskin.CskinStyleDef
import com.jobeen.hime.skin.compat.cskin.CskinStyleType
import com.jobeen.hime.skin.compat.cskin.applyAlphaMultiplier
import com.jobeen.hime.skin.icon.CskinIconGlyphMapper
import com.jobeen.hime.skin.model.CskinSkinLayer
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.formatSkinHexColor
import com.jobeen.hime.skin.runtime.CskinContrastGuard
import com.jobeen.hime.skin.runtime.CskinDynamicTextResolver
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.skin.runtime.CskinStateEvaluator
import com.jobeen.hime.skin.runtime.KeyActionMapping
import java.io.File
import kotlin.math.abs

data class CskinRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom
}

data class CskinCellPlacement(
    val buttonName: String,
    val hitRect: CskinRect,
    val visualRect: CskinRect,
)

sealed interface CskinKeyAction {
    data class Text(val text: String) : CskinKeyAction
    data class Command(val name: String, val value: String? = null) : CskinKeyAction
    data class OpenUrl(val url: String) : CskinKeyAction
    data class Blocked(val reason: String) : CskinKeyAction
    data object None : CskinKeyAction
}

fun isAllowedCskinOpenUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (!trimmed.startsWith("https://", ignoreCase = true)) return false
    val host = trimmed.substring(8).substringBefore('/').substringBefore('?')
    return host.isNotBlank() && host.contains('.')
}

object CskinLayoutGeometry {

    fun layout(
        nodes: List<CskinLayoutNode>,
        document: CskinLayoutDocument,
        width: Float,
        height: Float,
    ): List<CskinCellPlacement> {
        if (nodes.isEmpty() || width <= 0f || height <= 0f) return emptyList()
        val out = ArrayList<CskinCellPlacement>(nodes.size * 4)
        val topVertical = !(nodes.isNotEmpty() && nodes.all { it is CskinLayoutNode.VStack })
        layoutList(
            nodes = nodes,
            document = document,
            rect = CskinRect(0f, 0f, width, height),
            vertical = topVertical,
            out = out,
        )
        return out
    }

    private fun layoutList(
        nodes: List<CskinLayoutNode>,
        document: CskinLayoutDocument,
        rect: CskinRect,
        vertical: Boolean,
        out: MutableList<CskinCellPlacement>,
    ) {
        if (nodes.isEmpty()) return
        val totalSpan = if (vertical) rect.height else rect.width
        val explicit = FloatArray(nodes.size) { Float.NaN }
        var used = 0f
        var autoCount = 0

        for (i in nodes.indices) {
            val dim = dimensionFor(nodes[i], document, vertical)
            val resolved = dim.resolve(totalSpan)
            if (resolved != null && resolved >= 0f) {
                explicit[i] = resolved
                used += resolved
            } else {
                autoCount++
            }
        }

        val remaining = (totalSpan - used).coerceAtLeast(0f)
        val autoSpan = if (autoCount > 0) remaining / autoCount else 0f
        val scale = if (autoCount == 0 && used > 0f && abs(used - totalSpan) > 0.5f) {
            totalSpan / used
        } else {
            1f
        }

        var cursor = if (vertical) rect.top else rect.left
        for (i in nodes.indices) {
            val rawSpan = if (explicit[i].isNaN()) autoSpan else explicit[i] * scale
            val span = rawSpan.coerceAtLeast(0f)
            val childRect = if (vertical) {
                CskinRect(rect.left, cursor, rect.right, cursor + span)
            } else {
                CskinRect(cursor, rect.top, cursor + span, rect.bottom)
            }
            when (val node = nodes[i]) {
                is CskinLayoutNode.HStack -> layoutList(node.subviews, document, childRect, false, out)
                is CskinLayoutNode.VStack -> layoutList(node.subviews, document, childRect, true, out)
                is CskinLayoutNode.Cell -> out += placement(node.buttonName, document, childRect)
            }
            cursor += span
        }
    }

    private fun dimensionFor(
        node: CskinLayoutNode,
        document: CskinLayoutDocument,
        vertical: Boolean,
    ): CskinDimension = when (node) {
        is CskinLayoutNode.HStack -> {
            val sz = node.styleName?.let { document.stackSizes[it] }
            if (vertical) sz?.height ?: CskinDimension.Auto else sz?.width ?: CskinDimension.Auto
        }
        is CskinLayoutNode.VStack -> {
            val sz = node.styleName?.let { document.stackSizes[it] }
            if (vertical) sz?.height ?: CskinDimension.Auto else sz?.width ?: CskinDimension.Auto
        }
        is CskinLayoutNode.Cell -> {
            val sz = document.buttons[node.buttonName]?.size
            if (vertical) sz?.height ?: CskinDimension.Auto else sz?.width ?: CskinDimension.Auto
        }
    }

    fun placement(
        buttonName: String,
        document: CskinLayoutDocument,
        hitRect: CskinRect,
    ): CskinCellPlacement {
        val bounds = document.buttons[buttonName]?.bounds
            ?: return CskinCellPlacement(buttonName, hitRect, hitRect)

        val vw = (bounds.width.resolve(hitRect.width) ?: hitRect.width).coerceIn(0f, hitRect.width)
        val vh = (bounds.height.resolve(hitRect.height) ?: hitRect.height).coerceIn(0f, hitRect.height)
        val dx = hitRect.width - vw
        val dy = hitRect.height - vh

        val left = when (bounds.alignment) {
            CskinAlignment.LEFT_TOP, CskinAlignment.LEFT, CskinAlignment.LEFT_BOTTOM -> hitRect.left
            CskinAlignment.RIGHT_TOP, CskinAlignment.RIGHT, CskinAlignment.RIGHT_BOTTOM -> hitRect.left + dx
            else -> hitRect.left + dx * 0.5f
        }
        val top = when (bounds.alignment) {
            CskinAlignment.LEFT_TOP, CskinAlignment.CENTER_TOP, CskinAlignment.RIGHT_TOP -> hitRect.top
            CskinAlignment.LEFT_BOTTOM, CskinAlignment.CENTER_BOTTOM, CskinAlignment.RIGHT_BOTTOM -> hitRect.top + dy
            else -> hitRect.top + dy * 0.5f
        }
        return CskinCellPlacement(
            buttonName = buttonName,
            hitRect = hitRect,
            visualRect = CskinRect(left, top, left + vw, top + vh),
        )
    }

    fun hitTest(placements: List<CskinCellPlacement>, x: Float, y: Float): CskinCellPlacement? {
        for (i in placements.lastIndex downTo 0) {
            val p = placements[i]
            if (p.hitRect.contains(x, y)) return p
        }
        return null
    }
}

object CskinActionResolver {

    fun resolve(button: CskinButtonDef, state: CskinInputState): CskinKeyAction {
        val effective = CskinStateEvaluator.effectiveOverride(button, state)
        if (effective.disabled == true) return CskinKeyAction.None
        val resolved = resolveRaw(effective.action)
        if (resolved !is CskinKeyAction.None) return resolved
        return when (button.name.lowercase()) {
            "alphabeticbutton", "englishbutton" -> CskinKeyAction.Command("keyboardType", "alphabetic")
            "numericbutton", "numberbutton" -> CskinKeyAction.Command("keyboardType", "numeric")
            "pinyinbutton" -> CskinKeyAction.Command("keyboardType", "pinyin")
            else -> CskinKeyAction.None
        }
    }

    fun resolveRaw(action: Any?): CskinKeyAction = when (action) {
        null -> CskinKeyAction.None
        is String -> resolveStringAction(action)
        is Map<*, *> -> resolveMapAction(action)
        else -> CskinKeyAction.None
    }

    private fun resolveStringAction(raw: String): CskinKeyAction {
        val s = raw.trim()
        if (s.isEmpty()) return CskinKeyAction.None
        return when {
            s.startsWith("#") -> CskinKeyAction.Command(s)
            s.equals("space", ignoreCase = true) -> CskinKeyAction.Command("space")
            s.equals("backspace", ignoreCase = true) -> CskinKeyAction.Command("backspace")
            s.equals("return", ignoreCase = true) || s.equals("enter", ignoreCase = true) ->
                CskinKeyAction.Command("enter")
            s.equals("shift", ignoreCase = true) -> CskinKeyAction.Command("shift")
            else -> CskinKeyAction.Command(s)
        }
    }

    private fun resolveMapAction(m: Map<*, *>): CskinKeyAction {
        m["character"]?.toString()?.let { return CskinKeyAction.Text(it) }
        m["symbol"]?.toString()?.let { return CskinKeyAction.Text(it) }
        m["shortcut"]?.toString()?.let { return CskinKeyAction.Command(it) }
        m["floatKeyboardType"]?.toString()?.let {
            return CskinKeyAction.Command("floatKeyboardType", it)
        }
        m["keyboardType"]?.toString()?.let {
            return CskinKeyAction.Command("keyboardType", it)
        }
        m["openURL"]?.toString()?.let { rawUrl ->
            val url = rawUrl.trim()
            return when {
                isAllowedCskinOpenUrl(url) -> CskinKeyAction.OpenUrl(url)
                url.contains("keyboardSkins") || url.contains("finder") ||
                    url.contains("/wifi") || url.contains("/feedback") ->
                    CskinKeyAction.Command("settings", url)
                else -> CskinKeyAction.Blocked("Disallowed URL scheme")
            }
        }
        m["sendKeys"]?.toString()?.let { return CskinKeyAction.Command("sendKeys", it) }
        return CskinKeyAction.None
    }
}

object CskinVisuals {

    fun padColor(argb: Int, dark: Boolean): Int = argb

    fun isLowAlpha(argb: Int?): Boolean = CskinContrastGuard.isLowAlpha(argb)

    fun ensureContrast(foreground: Int, background: Int): Int =
        CskinContrastGuard.ensureContrast(foreground, background, dark = false)

    fun toolbarIconKind(style: CskinStyleDef): String? =
        CskinIconGlyphMapper.toolbarIconKind(style)

    fun glyphFor(style: CskinStyleDef): String? =
        CskinIconGlyphMapper.glyphFor(style)

    fun compositeOverPad(argb: Int, dark: Boolean): Int {
        val surface = if (dark) 0xFF1C1C1E.toInt() else 0xFFD1D4D9.toInt()
        return CskinContrastGuard.compositeOver(argb, surface)
    }
}

object CskinCellLayers {

    private const val DEFAULT_CORNER_RADIUS = 8.5f
    private const val DEFAULT_INSET_H = 3.0f
    private const val DEFAULT_INSET_TOP = 5.0f
    private const val DEFAULT_INSET_BOTTOM = 5.0f

    fun layersFor(
        button: CskinButtonDef,
        document: CskinLayoutDocument,
        state: CskinInputState,
        schemeName: String,
        dark: Boolean,
    ): List<CskinSkinLayer> {
        val effective = CskinStateEvaluator.effectiveOverride(button, state)
        val out = ArrayList<CskinSkinLayer>(4)

        val bgStyle = effective.backgroundStyle?.let { document.styles[it] }
        if (bgStyle != null) {
            out += buildBackgroundLayer(bgStyle, document, dark)
        }

        val fgNames = effective.foregroundStyles.orEmpty() +
            listOfNotNull(button.swipeUpForegroundStyle)
        for (fgName in fgNames) {
            val fgStyle = document.styles[fgName] ?: continue
            out += buildForegroundLayers(
                buttonName = button.name,
                style = fgStyle,
                bgColor = bgStyle?.normalColor ?: if (dark) 0xFF1C1C1E.toInt() else 0xFFD1D4D9.toInt(),
                state = state,
                schemeName = schemeName,
                dark = dark,
            )
        }
        return out
    }

    private fun buildBackgroundLayer(
        style: CskinStyleDef,
        document: CskinLayoutDocument,
        dark: Boolean,
    ): CskinSkinLayer {
        val effectiveAlpha = (style.alpha * document.alpha).coerceIn(0f, 1f)
        val rawNormal = style.normalColor ?: 0x00000000
        val normalArgb = applyAlphaMultiplier(rawNormal, effectiveAlpha)
        val highlightArgb = applyAlphaMultiplier(style.highlightColor ?: rawNormal, effectiveAlpha)
        val lowerEdgeArgb = style.normalLowerEdgeColor?.let { applyAlphaMultiplier(it, effectiveAlpha) }
            ?: if (CskinContrastGuard.isLowAlpha(normalArgb)) null else CskinContrastGuard.shade(normalArgb, 0.78f)
        val highlightEdgeArgb = style.highlightLowerEdgeColor?.let { applyAlphaMultiplier(it, effectiveAlpha) }
            ?: lowerEdgeArgb

        val shadow = style.shadow ?: document.shadow
        val shadowEnabled = (shadow?.enabled ?: true) && !CskinContrastGuard.isLowAlpha(normalArgb)
        val shadowColor = if (shadowEnabled) {
            shadow?.color ?: if (dark) 0x40000000 else 0x2E000000
        } else {
            null
        }

        val hasDeclaredInsets = style.insets.left != 0f || style.insets.right != 0f ||
            style.insets.top != 0f || style.insets.bottom != 0f
        val insetL = if (hasDeclaredInsets) style.insets.left else DEFAULT_INSET_H
        val insetR = if (hasDeclaredInsets) style.insets.right else DEFAULT_INSET_H
        val insetT = if (hasDeclaredInsets) style.insets.top else DEFAULT_INSET_TOP
        val insetB = if (hasDeclaredInsets) style.insets.bottom else DEFAULT_INSET_BOTTOM

        val cornerRadius = if (style.cornerRadius > 0f) style.cornerRadius else DEFAULT_CORNER_RADIUS

        return CskinSkinLayer(
            type = if (style.normalImageRef != null || style.assetImageName != null) "image" else "geometry",
            phase = "background",
            normalColor = formatSkinHexColor(normalArgb),
            highlightColor = formatSkinHexColor(highlightArgb),
            lowerEdgeColor = lowerEdgeArgb?.let(::formatSkinHexColor),
            highlightLowerEdgeColor = highlightEdgeArgb?.let(::formatSkinHexColor),
            borderWidth = style.borderSize.toDouble(),
            borderColor = style.borderColor?.let(::formatSkinHexColor),
            cornerRadius = cornerRadius.toDouble(),
            shadowColor = shadowColor?.let(::formatSkinHexColor),
            shadowRadius = if (shadowEnabled) (shadow?.radius ?: 2f).toDouble() else 0.0,
            shadowOffsetX = if (shadowEnabled) (shadow?.offsetX ?: 0f).toDouble() else 0.0,
            shadowOffsetY = if (shadowEnabled) (shadow?.offsetY ?: 1f).toDouble() else 0.0,
            insetLeft = insetL.toDouble(),
            insetRight = insetR.toDouble(),
            insetTop = insetT.toDouble(),
            insetBottom = insetB.toDouble(),
        )
    }

    private fun buildForegroundLayers(
        buttonName: String,
        style: CskinStyleDef,
        bgColor: Int,
        state: CskinInputState,
        schemeName: String,
        dark: Boolean,
    ): List<CskinSkinLayer> {
        val rawFg = style.normalColor ?: if (dark) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
        val fgColor = CskinContrastGuard.ensureContrast(rawFg, bgColor, dark = dark)
        val fgHighlight = style.highlightColor?.let {
            CskinContrastGuard.ensureContrast(it, bgColor, dark = dark)
        } ?: fgColor

        return when (style.type) {
            CskinStyleType.SYSTEM_IMAGE -> {
                val glyph = CskinIconGlyphMapper.glyphFor(style)
                val vectorKind = inferSemanticVectorKind(buttonName, style)
                if (glyph == null && vectorKind == null) {
                    // 数字面返回键图标缺失兜底「返回」（宿主适配）
                    if (buttonName.contains("goto", ignoreCase = true) ||
                        buttonName.contains("return", ignoreCase = true)
                    ) {
                        return listOf(
                            CskinSkinLayer(
                                type = "text", phase = "foreground", text = "返回",
                                fontSize = 16.0, fontWeight = 300,
                                normalColor = formatSkinHexColor(fgColor),
                                highlightColor = formatSkinHexColor(fgHighlight),
                                biasX = style.centerX.toDouble(),
                                biasY = style.centerY.toDouble(),
                            ),
                        )
                    }
                    return emptyList()
                }
                listOf(
                    CskinSkinLayer(
                        type = "text",
                        phase = "foreground",
                        text = glyph ?: " ",
                        // Carry explicit semantic vector hint so CskinLayersView draws crisp Canvas icons
                        // whenever no real icon font Typeface is bundled.
                        fontFamily = if (vectorKind != null) "symbol:$vectorKind" else "material_symbols",
                        fontSize = style.fontSize.toDouble(),
                        normalColor = formatSkinHexColor(fgColor),
                        highlightColor = formatSkinHexColor(fgHighlight),
                        biasX = style.centerX.toDouble(),
                        biasY = style.centerY.toDouble(),
                    ),
                )
            }
            CskinStyleType.ASSET_IMAGE, CskinStyleType.FILE_IMAGE -> {
                val ref = style.normalImageRef ?: style.assetImageName
                // 中/En 错落文字兜底（宿主适配：资产图缺失时清晰渲染）
                if (ref != null && (ref.contains("chineseState") || ref.contains("englishState"))) {
                    val zhMain = ref.contains("chineseState")
                    return listOf(
                        CskinSkinLayer(
                            type = "text", phase = "foreground",
                            text = if (zhMain) "中" else "En",
                            fontSize = 16.0, fontWeight = 300,
                            normalColor = formatSkinHexColor(fgColor),
                            highlightColor = formatSkinHexColor(fgHighlight),
                            biasX = 0.38, biasY = 0.42,
                        ),
                        CskinSkinLayer(
                            type = "text", phase = "foreground",
                            text = if (zhMain) "En" else "中",
                            fontSize = 12.0, fontWeight = 300,
                            normalColor = formatSkinHexColor(fgColor),
                            highlightColor = formatSkinHexColor(fgHighlight),
                            biasX = 0.64, biasY = 0.68,
                        ),
                    )
                }
                if (ref.isNullOrBlank()) return emptyList()
                listOf(
                    CskinSkinLayer(
                        type = if (style.type == CskinStyleType.ASSET_IMAGE) "assetImage" else "fileImage",
                        phase = "foreground",
                        text = ref,
                        normalColor = formatSkinHexColor(fgColor),
                        highlightColor = formatSkinHexColor(fgHighlight),
                        biasX = style.centerX.toDouble(),
                        biasY = style.centerY.toDouble(),
                        insetLeft = style.insets.left.toDouble(),
                        insetRight = style.insets.right.toDouble(),
                        insetTop = style.insets.top.toDouble(),
                        insetBottom = style.insets.bottom.toDouble(),
                    ),
                )
            }
            CskinStyleType.TEXT -> {
                val template = style.text.orEmpty()
                val resolved = if (template.contains('$')) {
                    val primary = KeyActionMapping.resolveForegroundLiveText(
                        template,
                        mapOf(
                            "schemeName" to schemeName,
                            "returnKeyType" to state.returnKeyLabel.ifBlank { "换行" },
                        ),
                    )
                    if (primary.contains('$')) {
                        CskinDynamicTextResolver.resolve(template, state, schemeName)
                    } else {
                        primary
                    }
                } else {
                    template
                }
                if (resolved.isEmpty()) return emptyList()
                listOf(
                    CskinSkinLayer(
                        type = "text",
                        phase = "foreground",
                        text = resolved,
                        fontSize = (style.fontSize * 0.92f).toDouble(),
                        fontWeight = 300,
                        normalColor = formatSkinHexColor(fgColor),
                        highlightColor = formatSkinHexColor(fgHighlight),
                        biasX = style.centerX.toDouble(),
                        biasY = style.centerY.toDouble(),
                    ),
                )
            }
            CskinStyleType.GEOMETRY -> emptyList()
        }
    }

    private fun inferSemanticVectorKind(buttonName: String, style: CskinStyleDef): String? {
        val hint = "${buttonName}_${style.androidSystemImage.orEmpty()}_${style.iosSystemImage.orEmpty()}_${style.name}"
            .lowercase()
        return when {
            hint.contains("shift") || hint.contains("caps") -> "shift"
            hint.contains("backspace") || hint.contains("delete") -> "backspace"
            hint.contains("space") -> "space"
            hint.contains("enter") || hint.contains("return") -> "enter"
            hint.contains("setting") || hint.contains("gear") || hint.contains("app") -> "settings"
            hint.contains("skin") || hint.contains("palette") || hint.contains("theme") -> "palette"
            hint.contains("tune") || hint.contains("toggle") || hint.contains("switch") || hint.contains("adjust") -> "tune"
            hint.contains("update") || hint.contains("sync") || hint.contains("refresh") -> "sync"
            hint.contains("vibrat") || hint.contains("haptic") -> "vibration"
            hint.contains("transfer") || hint.contains("wifi") || hint.contains("finder") -> "transfer"
            hint.contains("inline") || hint.contains("embed") || hint.contains("grid") -> "inline"
            hint.contains("hexagon") -> "hexagon"
            hint.contains("goto") -> null
            hint.contains("keyboard") || hint.contains("key") -> "keyboard"
            hint.contains("home") -> "home"
            else -> null
        }
    }
}

class CskinLayoutKeyboard(
    context: Context,
    private var document: CskinLayoutDocument,
    private val snapshot: SkinSnapshot? = null,
    private val onAction: (String, CskinKeyAction) -> Unit = { _, _ -> },
    private var dark: Boolean = false,
    private var schemeName: String = "",
    private val fillHeight: Boolean = false,
) : ViewGroup(context) {

    private var state: CskinInputState = CskinInputState()
    private var placements: List<CskinCellPlacement> = emptyList()
    private val shadowLayer = CskinShadowLayer(context)
    private val cellViews = ArrayList<CskinLayersView>()
    private var activeButtonName: String? = null
    private var skinBaseDir: File? = null

    init {
        clipChildren = false
        clipToPadding = false
        addView(shadowLayer)
        applyBackdrop()
    }

    fun setSkinBaseDir(dir: File?) {
        if (skinBaseDir != dir) {
            skinBaseDir = dir
            rebuildCells()
        }
    }

    fun name(): String = "CskinLayoutKeyboard"

    fun updateDocument(newDocument: CskinLayoutDocument) {
        document = newDocument
        applyBackdrop()
        rebuildCells()
        requestLayout()
    }

    fun updateState(newState: CskinInputState) {
        if (state == newState) return
        state = newState
        rebuildCells()
        invalidate()
    }

    fun updateAppearance(newDark: Boolean, newSchemeName: String) {
        if (dark == newDark && schemeName == newSchemeName) return
        dark = newDark
        schemeName = newSchemeName
        applyBackdrop()
        rebuildCells()
        invalidate()
    }

    private fun applyBackdrop() {
        val bgStyle = document.backgroundStyleName?.let { document.styles[it] }
        val fallbackTint = bgStyle?.normalColor ?: if (dark) 0xCC1C1C1E.toInt() else 0xCCD1D4D9.toInt()
        val blur = bgStyle?.blur ?: document.blur
        if (blur != null && blur.enabled) {
            CskinBackdropBlur.apply(
                host = this,
                blurConfig = blur,
                tintFallbackColor = fallbackTint,
                cornerRadiusPx = (bgStyle?.cornerRadius ?: 0f) * resources.displayMetrics.density,
            )
        } else if (bgStyle?.normalColor != null) {
            setBackgroundColor(applyAlphaMultiplier(bgStyle.normalColor, document.alpha))
        } else {
            background = null
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val specHeight = MeasureSpec.getSize(heightMeasureSpec)
        val height = when {
            fillHeight && specHeight > 0 -> specHeight
            heightMode == MeasureSpec.EXACTLY -> specHeight
            else -> (document.keyboardHeight * density).toInt().coerceAtLeast(1)
        }
        setMeasuredDimension(width, height)

        val wDp = width / density
        val hDp = height / density
        placements = CskinLayoutGeometry.layout(document.keyboardLayout, document, wDp, hDp)
        ensureCellPool(placements.size)

        for (i in placements.indices) {
            val p = placements[i]
            val cw = (p.visualRect.width * density).toInt().coerceAtLeast(0)
            val ch = (p.visualRect.height * density).toInt().coerceAtLeast(0)
            cellViews[i].measure(
                MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY),
            )
        }
        shadowLayer.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val density = resources.displayMetrics.density
        shadowLayer.layout(0, 0, r - l, b - t)
        val shadowSpecs = ArrayList<CskinShadowLayer.ShadowSpec>(placements.size)

        for (i in placements.indices) {
            val p = placements[i]
            val left = (p.visualRect.left * density).toInt()
            val top = (p.visualRect.top * density).toInt()
            val right = (p.visualRect.right * density).toInt()
            val bottom = (p.visualRect.bottom * density).toInt()
            cellViews[i].layout(left, top, right, bottom)

            val button = document.buttons[p.buttonName] ?: continue
            val effective = CskinStateEvaluator.effectiveOverride(button, state)
            val bgStyle = effective.backgroundStyle?.let { document.styles[it] } ?: continue
            val shadow = bgStyle.shadow ?: document.shadow ?: continue
            if (!shadow.enabled || CskinContrastGuard.isLowAlpha(bgStyle.normalColor)) continue

            val insetL = (if (bgStyle.insets.left != 0f) bgStyle.insets.left else 3f) * density
            val insetR = (if (bgStyle.insets.right != 0f) bgStyle.insets.right else 3f) * density
            val insetT = (if (bgStyle.insets.top != 0f) bgStyle.insets.top else 4f) * density
            val insetB = (if (bgStyle.insets.bottom != 0f) bgStyle.insets.bottom else 5f) * density
            val corner = (if (bgStyle.cornerRadius > 0f) bgStyle.cornerRadius else 8.5f) * density

            shadowSpecs += CskinShadowLayer.ShadowSpec(
                left = left + insetL,
                top = top + insetT,
                right = right - insetR,
                bottom = bottom - insetB,
                cornerRadiusPx = corner,
                continuousCorners = bgStyle.continuousCorners,
                color = shadow.color ?: if (dark) 0x40000000 else 0x2E000000,
                blurRadiusPx = shadow.radius * density,
                offsetXPx = shadow.offsetX * density,
                offsetYPx = shadow.offsetY * density,
                spreadPx = shadow.spread * density,
            )
        }
        shadowLayer.updateShadows(shadowSpecs)
    }

    private fun ensureCellPool(count: Int) {
        while (cellViews.size < count) {
            val view = CskinLayersView(context)
            cellViews += view
            addView(view)
        }
        while (cellViews.size > count) {
            val removed = cellViews.removeAt(cellViews.lastIndex)
            removeView(removed)
        }
        rebuildCells()
    }

    private fun rebuildCells() {
        val density = resources.displayMetrics.density
        for (i in placements.indices) {
            if (i >= cellViews.size) break
            val p = placements[i]
            val button = document.buttons[p.buttonName] ?: continue
            val layers = CskinCellLayers.layersFor(button, document, state, schemeName, dark)
            val targetW = (p.visualRect.width * density).toInt().coerceAtLeast(16)
            val targetH = (p.visualRect.height * density).toInt().coerceAtLeast(16)
            cellViews[i].bindLayers(layers) { ref, isAsset, callback ->
                CskinAssetImageDecoder.loadAsync(
                    context = context,
                    skinBaseDir = skinBaseDir,
                    ref = ref,
                    targetWidthPx = targetW,
                    targetHeightPx = targetH,
                    isAsset = isAsset,
                    callback = callback,
                )
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val density = resources.displayMetrics.density
        val xDp = event.x / density
        val yDp = event.y / density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = CskinLayoutGeometry.hitTest(placements, xDp, yDp)
                activeButtonName = hit?.buttonName
                setCellPressed(activeButtonName, true)
                return hit != null
            }
            MotionEvent.ACTION_MOVE -> {
                val hit = CskinLayoutGeometry.hitTest(placements, xDp, yDp)
                if (hit?.buttonName != activeButtonName) {
                    setCellPressed(activeButtonName, false)
                    activeButtonName = hit?.buttonName
                    setCellPressed(activeButtonName, true)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val name = activeButtonName
                setCellPressed(name, false)
                activeButtonName = null
                if (name != null) {
                    val button = document.buttons[name]
                    if (button != null) {
                        val action = CskinActionResolver.resolve(button, state)
                        onAction(name, action)
                    }
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                setCellPressed(activeButtonName, false)
                activeButtonName = null
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun setCellPressed(buttonName: String?, pressed: Boolean) {
        if (buttonName == null) return
        val idx = placements.indexOfFirst { it.buttonName == buttonName }
        if (idx in cellViews.indices) {
            cellViews[idx].isPressed = pressed
            cellViews[idx].invalidate()
        }
    }

    override fun performClick(): Boolean = super.performClick()
}
