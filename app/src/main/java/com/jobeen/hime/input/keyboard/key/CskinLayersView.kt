// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import androidx.core.content.res.ResourcesCompat
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import com.jobeen.hime.skin.model.CskinSkinLayer
import com.jobeen.hime.skin.model.ImageContentMode
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.parseSkinHexColor

/**
 * Self-contained cell layer renderer combining [CskinKeyDrawable],
 * asynchronous bitmap decoding (`assetImage` / `fileImage`), cached icon
 * font loading with crisp Canvas vector fallbacks (never feeding Private Use
 * Area codepoints into `Typeface.DEFAULT`), and pre-measured Canvas text.
 */
class CskinLayersView(context: Context) : View(context) {

    private data class PreparedText(
        val text: String,
        val normalColor: Int,
        val highlightColor: Int,
        val biasX: Float,
        val biasY: Float,
        val fontSizePx: Float,
        val isSymbolFont: Boolean,
        val vectorIconKind: String?,
        val baselineOffsetY: Float,
        val halfTextWidth: Float,
    )

    private data class PreparedImage(
        val ref: String,
        val isAsset: Boolean,
        val insetLeftPx: Float,
        val insetTopPx: Float,
        val insetRightPx: Float,
        val insetBottomPx: Float,
        var bitmap: Bitmap? = null,
    )

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val iconStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textBounds = Rect()
    private val drawRect = RectF()
    private val iconPath = Path()
    private val iconRect = RectF()

    private var keyDrawable: CskinKeyDrawable? = null
    private var bgInsetLeftPx = 0f
    private var bgInsetTopPx = 0f
    private var bgInsetRightPx = 0f
    private var bgInsetBottomPx = 0f
    private val preparedTexts = ArrayList<PreparedText>(2)
    private val preparedImages = ArrayList<PreparedImage>(1)
    private var bindGeneration = 0

    init {
        setWillNotDraw(false)
    }

    // 宿主适配：旧调用面（KeyView 键面层 / 窗口装饰层）。
    private var hostLayers: List<CskinSkinLayer>? = null
    private var hostImageRequest: ((SkinImageRef, ImageContentMode?, (Drawable?) -> Unit) -> Unit)? = null
    private var highlightPressed = false
    var schemeName: String = ""
        set(value) { field = value; hostLayers?.let { bindHostLayers(it) } }

    constructor(
        context: Context,
        layers: List<CskinSkinLayer>,
        imageRequest: (SkinImageRef, ImageContentMode?, (Drawable?) -> Unit) -> Unit,
        @Suppress("UNUSED_PARAMETER") snapshot: SkinSnapshot?,
    ) : this(context) {
        hostImageRequest = imageRequest
        bindHostLayers(layers)
    }

    fun highlight(pressed: Boolean) {
        if (highlightPressed != pressed) { highlightPressed = pressed; invalidate() }
    }

    private fun bindHostLayers(layers: List<CskinSkinLayer>) {
        hostLayers = layers
        val mapped = layers.map { layer ->
            val img = layer.normalImage
            when {
                img != null -> layer.copy(type = "assetImage", text = img.file)
                layer.text != null -> layer.copy(
                    text = layer.text.replace("\$rimeSchemaName", schemeName),
                )
                else -> layer
            }
        }
        val request = hostImageRequest
        bindLayers(mapped) { ref, _, callback ->
            if (request == null) callback(null) else request(
                SkinImageRef(file = ref, image = ""), null,
            ) { d -> callback((d as? BitmapDrawable)?.bitmap) }
        }
    }

    fun bindLayers(
        layers: List<CskinSkinLayer>,
        imageLoader: (ref: String, isAsset: Boolean, callback: (Bitmap?) -> Unit) -> Unit,
    ) {
        val density = resources.displayMetrics.density
        val scaledDensity = resources.displayMetrics.scaledDensity
        val gen = ++bindGeneration
        val symbolTypeface = loadSymbolTypeface(context)

        preparedTexts.clear()
        preparedImages.clear()
        keyDrawable = null

        for (layer in layers) {
            if (layer.phase == "background") {
                bgInsetLeftPx = (layer.insetLeft * density).toFloat()
                bgInsetTopPx = (layer.insetTop * density).toFloat()
                bgInsetRightPx = (layer.insetRight * density).toFloat()
                bgInsetBottomPx = (layer.insetBottom * density).toFloat()

                val normalColor = parseArgb(layer.normalColor, 0x00000000)
                val highlightColor = parseArgb(layer.highlightColor, normalColor)
                val lowerEdge = layer.lowerEdgeColor?.let { parseArgb(it, 0) }
                val highlightLowerEdge = layer.highlightLowerEdgeColor?.let { parseArgb(it, 0) } ?: lowerEdge
                val border = layer.borderColor?.let { parseArgb(it, 0) }

                keyDrawable = CskinKeyDrawable(
                    CskinKeyDrawable.Config(
                        normalColor = normalColor,
                        highlightColor = highlightColor,
                        lowerEdgeColor = lowerEdge,
                        highlightLowerEdgeColor = highlightLowerEdge,
                        lowerEdgeHeightPx = if (lowerEdge != null) 1.5f * density else 0f,
                        borderColor = border,
                        highlightBorderColor = layer.highlightBorderColor?.let { parseArgb(it, 0) } ?: border,
                        borderWidthPx = (layer.borderWidth * density).toFloat(),
                        cornerRadiusPx = (layer.cornerRadius * density).toFloat(),
                        continuousCorners = true,
                    ),
                )
                updateDrawableBounds()
                continue
            }

            when (layer.type) {
                "text" -> {
                    val label = layer.text.orEmpty()
                    if (label.isEmpty()) continue
                    val isSymbol = layer.fontFamily == "material_symbols" ||
                        layer.fontFamily?.startsWith("symbol:") == true
                    val hasPua = containsPrivateUseCodepoint(label)
                    val explicitVectorKind = layer.fontFamily
                        ?.takeIf { it.startsWith("symbol:") }
                        ?.removePrefix("symbol:")
                        ?.takeIf { it.isNotBlank() }

                    // If we have a PUA codepoint or symbol font marker and NO real icon typeface,
                    // NEVER feed it into Typeface.DEFAULT (which falls back to random CJK glyphs).
                    val vectorKind = when {
                        explicitVectorKind != null && (symbolTypeface == null || hasPua) -> explicitVectorKind
                        (isSymbol || hasPua) && symbolTypeface == null -> inferVectorKindFromGlyph(label)
                        else -> null
                    }
                    if ((isSymbol || hasPua) && symbolTypeface == null && vectorKind == null) {
                        // Drop unrenderable PUA glyph cleanly rather than showing garbled CJK text.
                        continue
                    }

                    val sizePx = ((layer.fontSize ?: 18.0).toFloat() * scaledDensity).coerceAtLeast(8f)
                    val activeTypeface = if (isSymbol || hasPua) symbolTypeface ?: Typeface.DEFAULT else Typeface.DEFAULT
                    textPaint.typeface = activeTypeface
                    textPaint.textSize = sizePx
                    textPaint.getTextBounds(label, 0, label.length, textBounds)
                    val fm = textPaint.fontMetrics
                    val baselineOffset = -(fm.ascent + fm.descent) * 0.5f

                    preparedTexts += PreparedText(
                        text = label,
                        normalColor = parseArgb(layer.normalColor, Color.WHITE),
                        highlightColor = parseArgb(layer.highlightColor, parseArgb(layer.normalColor, Color.WHITE)),
                        biasX = layer.biasX.toFloat().coerceIn(0f, 1f),
                        biasY = layer.biasY.toFloat().coerceIn(0f, 1f),
                        fontSizePx = sizePx,
                        isSymbolFont = isSymbol || hasPua,
                        vectorIconKind = vectorKind,
                        baselineOffsetY = baselineOffset,
                        halfTextWidth = textBounds.width() * 0.5f,
                    )
                }
                "assetImage", "fileImage" -> {
                    val ref = layer.text.orEmpty()
                    if (ref.isEmpty()) continue
                    val isAsset = layer.type == "assetImage"
                    val entry = PreparedImage(
                        ref = ref,
                        isAsset = isAsset,
                        insetLeftPx = (layer.insetLeft * density).toFloat(),
                        insetTopPx = (layer.insetTop * density).toFloat(),
                        insetRightPx = (layer.insetRight * density).toFloat(),
                        insetBottomPx = (layer.insetBottom * density).toFloat(),
                    )
                    preparedImages += entry
                    imageLoader(ref, isAsset) { bmp ->
                        if (gen == bindGeneration && bmp != null && !bmp.isRecycled) {
                            entry.bitmap = bmp
                            invalidate()
                        }
                    }
                }
            }
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateDrawableBounds()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        keyDrawable?.setPressedState(isPressed)
    }

    private fun updateDrawableBounds() {
        val d = keyDrawable ?: return
        val left = bgInsetLeftPx.toInt()
        val top = bgInsetTopPx.toInt()
        val right = (width - bgInsetRightPx).toInt().coerceAtLeast(left)
        val bottom = (height - bgInsetBottomPx).toInt().coerceAtLeast(top)
        d.setBounds(left, top, right, bottom)
    }

    override fun onDraw(canvas: Canvas) {
        val d = keyDrawable
        if (d != null) {
            d.setPressedState(isPressed || highlightPressed)
            d.draw(canvas)
        }

        val w = width.toFloat()
        val h = height.toFloat()
        val density = resources.displayMetrics.density

        for (img in preparedImages) {
            val bmp = img.bitmap ?: continue
            if (bmp.isRecycled) continue
            drawRect.set(
                img.insetLeftPx,
                img.insetTopPx,
                (w - img.insetRightPx).coerceAtLeast(img.insetLeftPx),
                (h - img.insetBottomPx).coerceAtLeast(img.insetTopPx),
            )
            if (drawRect.width() > 0f && drawRect.height() > 0f) {
                canvas.drawBitmap(bmp, null, drawRect, imagePaint)
            }
        }

        val symbolTypeface = loadSymbolTypeface(context)
        for (t in preparedTexts) {
            val color = if (isPressed || highlightPressed) t.highlightColor else t.normalColor
            val cx = w * t.biasX
            val cy = h * t.biasY

            if (t.vectorIconKind != null) {
                val r = (minOf(w, h) * 0.24f).coerceIn(7f * density, 13f * density)
                drawVectorIcon(canvas, t.vectorIconKind, cx, cy, r, color, density)
                continue
            }

            if (t.isSymbolFont && symbolTypeface == null) {
                continue
            }
            textPaint.typeface = if (t.isSymbolFont) symbolTypeface else Typeface.DEFAULT
            textPaint.textSize = t.fontSizePx
            textPaint.color = color
            canvas.drawText(t.text, cx, cy + t.baselineOffsetY, textPaint)
        }
    }

    private fun drawVectorIcon(
        canvas: Canvas,
        kind: String,
        cx: Float,
        cy: Float,
        r: Float,
        color: Int,
        density: Float,
    ) {
        iconStrokePaint.color = color
        iconStrokePaint.strokeWidth = (1.7f * density).coerceAtLeast(1.3f)
        iconPath.reset()
        when (kind) {
            "shift", "keyboard_capslock" -> {
                iconPath.moveTo(cx, cy - r * 0.85f)
                iconPath.lineTo(cx + r * 0.85f, cy + r * 0.05f)
                iconPath.lineTo(cx + r * 0.35f, cy + r * 0.05f)
                iconPath.lineTo(cx + r * 0.35f, cy + r * 0.78f)
                iconPath.lineTo(cx - r * 0.35f, cy + r * 0.78f)
                iconPath.lineTo(cx - r * 0.35f, cy + r * 0.05f)
                iconPath.lineTo(cx - r * 0.85f, cy + r * 0.05f)
                iconPath.close()
                canvas.drawPath(iconPath, iconStrokePaint)
            }
            "backspace" -> {
                iconPath.moveTo(cx - r * 0.95f, cy)
                iconPath.lineTo(cx - r * 0.4f, cy - r * 0.62f)
                iconPath.lineTo(cx + r * 0.9f, cy - r * 0.62f)
                iconPath.lineTo(cx + r * 0.9f, cy + r * 0.62f)
                iconPath.lineTo(cx - r * 0.4f, cy + r * 0.62f)
                iconPath.close()
                canvas.drawPath(iconPath, iconStrokePaint)
                canvas.drawLine(cx - r * 0.05f, cy - r * 0.28f, cx + r * 0.5f, cy + r * 0.28f, iconStrokePaint)
                canvas.drawLine(cx + r * 0.5f, cy - r * 0.28f, cx - r * 0.05f, cy + r * 0.28f, iconStrokePaint)
            }
            "space", "space_bar" -> {
                iconPath.moveTo(cx - r * 0.9f, cy - r * 0.2f)
                iconPath.lineTo(cx - r * 0.9f, cy + r * 0.3f)
                iconPath.lineTo(cx + r * 0.9f, cy + r * 0.3f)
                iconPath.lineTo(cx + r * 0.9f, cy - r * 0.2f)
                canvas.drawPath(iconPath, iconStrokePaint)
            }
            "enter", "keyboard_return" -> {
                iconPath.moveTo(cx + r * 0.75f, cy - r * 0.55f)
                iconPath.lineTo(cx + r * 0.75f, cy + r * 0.2f)
                iconPath.lineTo(cx - r * 0.7f, cy + r * 0.2f)
                canvas.drawPath(iconPath, iconStrokePaint)
                iconPath.reset()
                iconPath.moveTo(cx - r * 0.25f, cy - r * 0.25f)
                iconPath.lineTo(cx - r * 0.7f, cy + r * 0.2f)
                iconPath.lineTo(cx - r * 0.25f, cy + r * 0.65f)
                canvas.drawPath(iconPath, iconStrokePaint)
            }
            "settings" -> {
                canvas.drawCircle(cx, cy, r * 0.42f, iconStrokePaint)
                for (i in 0 until 6) {
                    val angle = Math.toRadians(60.0 * i)
                    val x1 = cx + (r * 0.52f * Math.cos(angle)).toFloat()
                    val y1 = cy + (r * 0.52f * Math.sin(angle)).toFloat()
                    val x2 = cx + (r * 0.85f * Math.cos(angle)).toFloat()
                    val y2 = cy + (r * 0.85f * Math.sin(angle)).toFloat()
                    canvas.drawLine(x1, y1, x2, y2, iconStrokePaint)
                }
            }
            "palette", "skin" -> {
                canvas.drawCircle(cx, cy, r * 0.8f, iconStrokePaint)
                canvas.drawCircle(cx - r * 0.3f, cy - r * 0.2f, r * 0.14f, iconStrokePaint)
                canvas.drawCircle(cx + r * 0.25f, cy - r * 0.28f, r * 0.14f, iconStrokePaint)
                canvas.drawCircle(cx + r * 0.3f, cy + r * 0.25f, r * 0.14f, iconStrokePaint)
            }
            "tune", "toggle" -> {
                canvas.drawLine(cx - r * 0.85f, cy - r * 0.35f, cx + r * 0.85f, cy - r * 0.35f, iconStrokePaint)
                canvas.drawLine(cx - r * 0.85f, cy + r * 0.35f, cx + r * 0.85f, cy + r * 0.35f, iconStrokePaint)
                canvas.drawCircle(cx - r * 0.25f, cy - r * 0.35f, r * 0.22f, iconStrokePaint)
                canvas.drawCircle(cx + r * 0.3f, cy + r * 0.35f, r * 0.22f, iconStrokePaint)
            }
            "sync", "update" -> {
                iconRect.set(cx - r * 0.72f, cy - r * 0.72f, cx + r * 0.72f, cy + r * 0.72f)
                canvas.drawArc(iconRect, -40f, 160f, false, iconStrokePaint)
                canvas.drawArc(iconRect, 140f, 160f, false, iconStrokePaint)
            }
            "vibration" -> {
                iconRect.set(cx - r * 0.35f, cy - r * 0.65f, cx + r * 0.35f, cy + r * 0.65f)
                canvas.drawRoundRect(iconRect, r * 0.15f, r * 0.15f, iconStrokePaint)
                canvas.drawLine(cx - r * 0.75f, cy - r * 0.35f, cx - r * 0.75f, cy + r * 0.35f, iconStrokePaint)
                canvas.drawLine(cx + r * 0.75f, cy - r * 0.35f, cx + r * 0.75f, cy + r * 0.35f, iconStrokePaint)
            }
            "transfer" -> {
                canvas.drawLine(cx - r * 0.75f, cy - r * 0.3f, cx + r * 0.75f, cy - r * 0.3f, iconStrokePaint)
                canvas.drawLine(cx + r * 0.4f, cy - r * 0.65f, cx + r * 0.75f, cy - r * 0.3f, iconStrokePaint)
                canvas.drawLine(cx - r * 0.75f, cy + r * 0.3f, cx + r * 0.75f, cy + r * 0.3f, iconStrokePaint)
                canvas.drawLine(cx - r * 0.4f, cy + r * 0.65f, cx - r * 0.75f, cy + r * 0.3f, iconStrokePaint)
            }
            "inline", "grid" -> {
                val gap = r * 0.18f
                val s = r * 0.68f
                canvas.drawRect(cx - s, cy - s, cx - gap, cy - gap, iconStrokePaint)
                canvas.drawRect(cx + gap, cy - s, cx + s, cy - gap, iconStrokePaint)
                canvas.drawRect(cx - s, cy + gap, cx - gap, cy + s, iconStrokePaint)
                canvas.drawRect(cx + gap, cy + gap, cx + s, cy + s, iconStrokePaint)
            }
            "keyboard" -> {
                iconRect.set(cx - r * 0.9f, cy - r * 0.55f, cx + r * 0.9f, cy + r * 0.55f)
                canvas.drawRoundRect(iconRect, r * 0.2f, r * 0.2f, iconStrokePaint)
                canvas.drawLine(cx - r * 0.5f, cy + r * 0.22f, cx + r * 0.5f, cy + r * 0.22f, iconStrokePaint)
            }
            "home" -> {
                iconPath.moveTo(cx - r * 0.8f, cy)
                iconPath.lineTo(cx, cy - r * 0.75f)
                iconPath.lineTo(cx + r * 0.8f, cy)
                canvas.drawPath(iconPath, iconStrokePaint)
                iconRect.set(cx - r * 0.55f, cy, cx + r * 0.55f, cy + r * 0.72f)
                canvas.drawRect(iconRect, iconStrokePaint)
            }
            else -> {
                canvas.drawCircle(cx, cy, r * 0.45f, iconStrokePaint)
            }
        }
    }

    private fun parseArgb(raw: String?, fallback: Int): Int {
        if (raw.isNullOrBlank()) return fallback
        return parseSkinHexColor(raw) ?: fallback
    }

    companion object {
        @Volatile
        private var cachedSymbolTypeface: Typeface? = null

        @Volatile
        private var symbolTypefaceLoaded = false

        private val ASSET_FONT_CANDIDATES = arrayOf(
            "fonts/MaterialSymbolsRounded.ttf",
            "fonts/material_symbols_rounded.ttf",
            "fonts/MaterialSymbolsOutlined.ttf",
            "fonts/material_symbols.ttf",
        )

        private val RES_FONT_CANDIDATES = arrayOf(
            "material_symbols_rounded",
            "material_symbols_outlined",
            "material_symbols",
        )

        fun loadSymbolTypeface(context: Context): Typeface? {
            if (symbolTypefaceLoaded) return cachedSymbolTypeface
            synchronized(this) {
                if (symbolTypefaceLoaded) return cachedSymbolTypeface
                symbolTypefaceLoaded = true
                val pkg = context.packageName
                for (name in RES_FONT_CANDIDATES) {
                    val resId = context.resources.getIdentifier(name, "font", pkg)
                    if (resId != 0) {
                        val tf = runCatching { ResourcesCompat.getFont(context, resId) }.getOrNull()
                        if (tf != null) {
                            cachedSymbolTypeface = tf
                            return tf
                        }
                    }
                }
                for (assetPath in ASSET_FONT_CANDIDATES) {
                    val tf = runCatching { Typeface.createFromAsset(context.assets, assetPath) }.getOrNull()
                    if (tf != null) {
                        cachedSymbolTypeface = tf
                        return tf
                    }
                }
                return null
            }
        }

        fun containsPrivateUseCodepoint(text: String): Boolean {
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                if (cp in 0xE000..0xF8FF || cp in 0xF0000..0xFFFFD || cp in 0x100000..0x10FFFD) {
                    return true
                }
                i += Character.charCount(cp)
            }
            return false
        }

        private fun inferVectorKindFromGlyph(text: String): String? {
            if (text.isEmpty()) return null
            return when (text.codePointAt(0)) {
                0xE14A, 0xE92E -> "backspace"
                0xE31E, 0xE5D8, 0xE318 -> "shift"
                0xE31B, 0xE8D2 -> "enter"
                0xE256 -> "space"
                0xE8B8, 0xE8B9 -> "settings"
                0xE40A -> "palette"
                0xE429, 0xE9B7 -> "tune"
                0xE627, 0xE863, 0xE923 -> "sync"
                0xE7F4, 0xE32C, 0xE87F -> "vibration"
                0xE8D4, 0xE8D5 -> "transfer"
                0xE9B0, 0xE8E8 -> "inline"
                0xE312 -> "keyboard"
                0xE88A -> "home"
                else -> null
            }
        }
    }
}
