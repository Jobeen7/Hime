// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import com.jobeen.hime.skin.model.CskinSkinLayer
import com.jobeen.hime.skin.model.ImageContentMode
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.parseSkinHexColor

/**
 * Self-contained cell layer renderer combining [CskinKeyDrawable],
 * asynchronous bitmap decoding (`assetImage` / `fileImage`), and
 * pre-measured Canvas text drawing (zero measurement inside steady-state `onDraw`).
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
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textBounds = Rect()
    private val drawRect = RectF()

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

    // ---- 宿主兼容面（仓库旧调用方签名，逻辑仍走包内 bindLayers）----
    private var compatSource: List<CskinSkinLayer> = emptyList()
    private var compatLoader: ((String, Boolean, (Bitmap?) -> Unit) -> Unit)? = null

    var schemeName: String = ""
        set(value) { if (field != value) { field = value; rebindCompat() } }
    var returnKeyLabel: String = "换行"
        set(value) { if (field != value) { field = value; rebindCompat() } }

    constructor(
        context: Context,
        source: List<CskinSkinLayer>,
        requestImage: (SkinImageRef, ImageContentMode?, (Drawable?) -> Unit) -> Unit,
        @Suppress("UNUSED_PARAMETER") fontSnapshot: SkinSnapshot?,
    ) : this(context) {
        compatSource = source
        compatLoader = { ref, _, callback ->
            requestImage(SkinImageRef(ref, ref), null) { drawable ->
                callback((drawable as? BitmapDrawable)?.bitmap)
            }
        }
        rebindCompat()
    }

    private fun rebindCompat() {
        val loader = compatLoader ?: return
        if (compatSource.isEmpty()) return
        bindLayers(
            compatSource.map { layer ->
                val t = layer.text ?: return@map layer
                if (!t.contains('$')) layer else layer.copy(
                    text = t.replace("\$rimeSchemaName", schemeName)
                        .replace("\$returnKeyType", returnKeyLabel),
                )
            },
            loader,
        )
    }

    fun highlight(value: Boolean) {
        if (isPressed == value) return
        isPressed = value
        keyDrawable?.setPressedState(value)
        invalidate()
    }


    fun bindLayers(
        layers: List<CskinSkinLayer>,
        imageLoader: (ref: String, isAsset: Boolean, callback: (Bitmap?) -> Unit) -> Unit,
    ) {
        val density = resources.displayMetrics.density
        val scaledDensity = resources.displayMetrics.scaledDensity
        val gen = ++bindGeneration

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
                        lowerEdgeHeightPx = (if (lowerEdge != null) 1.5f * density else 0f),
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
                    val sizePx = ((layer.fontSize ?: 18.0).toFloat() * scaledDensity).coerceAtLeast(8f)
                    val isSymbol = layer.fontFamily == "material_symbols"
                    textPaint.typeface = if (isSymbol) Typeface.DEFAULT else Typeface.DEFAULT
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
                        isSymbolFont = isSymbol,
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
            d.setPressedState(isPressed)
            d.draw(canvas)
        }

        val w = width.toFloat()
        val h = height.toFloat()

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

        for (t in preparedTexts) {
            textPaint.textSize = t.fontSizePx
            textPaint.color = if (isPressed) t.highlightColor else t.normalColor
            val cx = w * t.biasX
            val cy = h * t.biasY + t.baselineOffsetY
            canvas.drawText(t.text, cx, cy, textPaint)
        }
    }

    private fun parseArgb(raw: String?, fallback: Int): Int {
        if (raw.isNullOrBlank()) return fallback
        return parseSkinHexColor(raw) ?: fallback
    }
}
