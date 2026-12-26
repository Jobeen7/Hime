// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import com.jobeen.hime.skin.model.ImageContentMode
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.CskinSkinLayer
import com.jobeen.hime.skin.model.DynamicTextSource
import com.jobeen.hime.skin.model.resolvePeerVariables
import com.jobeen.hime.skin.icon.MaterialSymbols
import com.jobeen.hime.skin.runtime.SkinFontRuntime
import kotlin.math.hypot
import java.util.IdentityHashMap

/** One view for a key's ordered source layers. Image decoding stays in SkinImageStore. */
internal class CskinLayersView(
    context: Context,
    source: List<CskinSkinLayer>,
    requestImage: (SkinImageRef, ImageContentMode?, (Drawable?) -> Unit) -> Unit,
    private val fontSnapshot: SkinSnapshot?,
) : View(context) {
    /** 当前方案名（$rimeSchemaName 解析用；宿主在方案变化时更新）。 */
    var schemeName: String = ""
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** 回车键文案（$returnKeyType 解析用）；空回落换行，禁空白蓝底。 */
    var returnKeyLabel: String = "换行"
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private val layers = orderedCskinLayers(source, false)
    private val pressedLayers = orderedCskinLayers(source, true)
    private val images = mutableMapOf<CskinLayerImageKey, Drawable>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val edgePath = Path()
    private val gradients = IdentityHashMap<CskinSkinLayer, Shader?>()
    private val pressedGradients = IdentityHashMap<CskinSkinLayer, Shader?>()
    private val fonts = IdentityHashMap<CskinSkinLayer, Typeface>()
    private val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
    private var highlighted = false

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        layers.filter { it.type == "text" }.forEach { layer ->
            fonts[layer] = if (layer.fontFamily == "material-symbols") {
                MaterialSymbols.typeface(context) ?: Typeface.DEFAULT
            } else {
                SkinFontRuntime.typefaceFor(
                    context, fontSnapshot, layer.fontFamily, Typeface.NORMAL, Typeface.DEFAULT, layer.text, layer.fontWeight,
                )
            }
        }
        if (layers.any { it.shadowRadius > 0.0 && cskinLayerColor(it.shadowColor) != null }) {
            // Paint shadow layers require software rendering on older Android releases.
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }
        layers.flatMap { layer ->
            listOfNotNull(cskinLayerImageKey(layer.normalImage, layer), cskinLayerImageKey(layer.highlightImage, layer))
        }.distinct().forEach { key ->
            requestImage(key.ref, key.mode) { drawable ->
                drawable?.let { images[key] = it }
                invalidate()
            }
        }
    }

    fun highlight(value: Boolean) {
        if (highlighted == value) return
        highlighted = value
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        gradients.clear()
        pressedGradients.clear()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (layer in if (highlighted) pressedLayers else layers) {
            val b = cskinLayerBounds(layer, width.toFloat(), height.toFloat(), density)
            if (b.width <= 0f || b.height <= 0f) continue
            rect.set(b.left, b.top, b.right, b.bottom)
            when (layer.type) {
                "image" -> {
                    val preferred = if (highlighted) layer.highlightImage ?: layer.normalImage else layer.normalImage
                    val drawable = cskinLayerImageKey(preferred, layer)?.let(images::get)
                        ?: cskinLayerImageKey(layer.normalImage, layer)?.let(images::get) ?: continue
                    drawable.setBounds(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
                    drawable.draw(canvas)
                }
                "geometry" -> drawGeometry(canvas, layer)
                "text" -> drawText(canvas, layer)
            }
        }
    }

    private fun drawGeometry(canvas: Canvas, layer: CskinSkinLayer) {
        val (sourceFill, border) = cskinLayerColors(layer, highlighted)
        val gradientColors = cskinLayerGradientColors(layer, highlighted)
        val fill = sourceFill ?: gradientColors.singleOrNull()
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        // Paint alpha also modulates a shader: a transparent placeholder would
        // make every gradient stop invisible even when those stops are opaque.
        paint.color = fill ?: 0xFFFFFFFF.toInt()
        val gradientCache = if (highlighted) pressedGradients else gradients
        if (!gradientCache.containsKey(layer)) {
            val colors = gradientColors
            var shader: Shader? = null
            if (colors.size >= 2) {
            val stops = layer.gradientStops.takeIf { positions ->
                positions.size == colors.size && positions.all { it.isFinite() && it in 0.0..1.0 } &&
                    positions.zipWithNext().all { (a, b) -> a <= b }
            }?.map(Double::toFloat)?.toFloatArray()
            val x1 = rect.left + rect.width() * layer.gradientStartX.toFloat()
            val y1 = rect.top + rect.height() * layer.gradientStartY.toFloat()
            val x2 = rect.left + rect.width() * layer.gradientEndX.toFloat()
            val y2 = rect.top + rect.height() * layer.gradientEndY.toFloat()
            if (listOf(x1, y1, x2, y2).all(Float::isFinite)) {
                shader = when (layer.gradientKind.lowercase()) {
                    "radial" -> RadialGradient(x1, y1, hypot(x2 - x1, y2 - y1).coerceAtLeast(1f), colors.toIntArray(), stops, Shader.TileMode.CLAMP)
                    "conic", "sweep" -> SweepGradient(x1, y1, colors.toIntArray(), stops)
                    else -> LinearGradient(x1, y1, x2, y2, colors.toIntArray(), stops, Shader.TileMode.CLAMP)
                }
            }
            }
            gradientCache[layer] = shader
        }
        paint.shader = gradientCache[layer]
        cskinLayerColor(layer.shadowColor)?.let { color ->
            val radius = layer.shadowRadius.takeIf { it.isFinite() }?.coerceIn(0.0, 25.0)?.toFloat() ?: 0f
            if (radius > 0f) paint.setShadowLayer(
                radius * density,
                (layer.shadowOffsetX.takeIf(Double::isFinite) ?: 0.0).toFloat() * density,
                (layer.shadowOffsetY.takeIf(Double::isFinite) ?: 0.0).toFloat() * density,
                color,
            )
        }
        val radius = ((layer.cornerRadius.takeIf(Double::isFinite) ?: 0.0).coerceIn(0.0, 100.0) * density).toFloat()
        if (fill != null || paint.shader != null) canvas.drawRoundRect(rect, radius, radius, paint)
        paint.clearShadowLayer()
        paint.shader = null
        val edge = if (highlighted) layer.highlightLowerEdgeColor ?: layer.lowerEdgeColor else layer.lowerEdgeColor
        cskinLayerColor(edge)?.let { color ->
            edgePath.reset()
            edgePath.addRoundRect(rect, radius, radius, Path.Direction.CW)
            val saved = canvas.save()
            canvas.clipPath(edgePath)
            paint.color = color
            canvas.drawRect(rect.left, rect.bottom - density.coerceAtMost(rect.height()), rect.right, rect.bottom, paint)
            canvas.restoreToCount(saved)
        }
        val stroke = ((layer.borderWidth.takeIf(Double::isFinite) ?: 0.0).coerceIn(0.0, 8.0) * density).toFloat()
        if (border != null && stroke > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.color = border
            val inset = stroke / 2f
            rect.inset(inset, inset)
            canvas.drawRoundRect(rect, (radius - inset).coerceAtLeast(0f), (radius - inset).coerceAtLeast(0f), paint)
        }
    }

    private fun drawText(canvas: Canvas, layer: CskinSkinLayer) {
        val raw = layer.text ?: return
        // 全路径最后一道：方案名/回车文案一并解析，禁原文绘制；
        // $returnKeyType 无供给回落换行，禁只画蓝底。
        val label = returnKeyLabel.takeIf { it.isNotBlank() } ?: "换行"
        val text = resolvePeerVariables(
            raw,
            mapOf(
                DynamicTextSource.SCHEME_NAME.jsonName to schemeName,
                DynamicTextSource.RETURN_KEY_TYPE.jsonName to label,
            ),
        ).ifEmpty { if (raw.contains("\$returnKeyType")) label else "" }
        if (text.isEmpty()) return
        paint.reset()
        paint.isAntiAlias = true
        paint.color = cskinLayerColors(layer, highlighted).first
            ?.takeIf { (it ushr 24) != 0 } ?: 0xFFFFFFFF.toInt()
        paint.textSize = ((layer.fontSize?.takeIf(Double::isFinite) ?: 16.0).coerceIn(4.0, 96.0) * density).toFloat()
        paint.typeface = fonts[layer] ?: Typeface.DEFAULT
        paint.textAlign = Paint.Align.CENTER
        // center 声明（biasX/biasY）决定落位：图标 y=0.4、文字
        // y=0.7、上划提示 y=0.23，不再全部居中叠画。
        val cx = rect.left + rect.width() *
            (layer.biasX.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)?.toFloat()
                ?: 0.5f)
        val cy = rect.top + rect.height() *
            (layer.biasY.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)?.toFloat()
                ?: 0.5f)
        canvas.drawText(text, cx, cy - (paint.descent() + paint.ascent()) / 2f, paint)
    }
}
