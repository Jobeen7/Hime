// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import kotlin.math.min

/**
 * Single self-contained styled keycap Drawable (Layer 3: Drawing & Blur).
 *
 * Supports solid and gradient fills, cubic-Bezier continuous rounded corners
 * (`0.75r` control distance), path-clipped `lowerEdge` bottom bevels, inner
 * sheen/border strokes, and press-state tint/scale without requiring per-key
 * software layers for outer shadows (outer shadows live on [CskinShadowLayer]).
 */
class CskinKeyDrawable(
    private val config: Config,
) : Drawable() {

    enum class GradientKind { LINEAR, RADIAL, SWEEP }

    data class Config(
        val normalColor: Int = 0x00000000,
        val highlightColor: Int = normalColor,
        val lowerEdgeColor: Int? = null,
        val highlightLowerEdgeColor: Int? = lowerEdgeColor,
        val lowerEdgeHeightPx: Float = 0f,
        val borderColor: Int? = null,
        val highlightBorderColor: Int? = borderColor,
        val borderWidthPx: Float = 0f,
        val cornerRadiusPx: Float = 0f,
        val continuousCorners: Boolean = true,
        val gradientColors: IntArray? = null,
        val highlightGradientColors: IntArray? = null,
        val gradientStops: FloatArray? = null,
        val gradientKind: GradientKind = GradientKind.LINEAR,
        val gradientStartX: Float = 0f,
        val gradientStartY: Float = 0f,
        val gradientEndX: Float = 1f,
        val gradientEndY: Float = 1f,
    )

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val clipPath = Path()
    private val drawBounds = RectF()
    private val edgeRect = RectF()
    private var pressed = false
    private var masterAlpha = 255

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        drawBounds.set(bounds)
        rebuildPath()
        rebuildShader()
    }

    override fun onStateChange(state: IntArray): Boolean {
        val nowPressed = state.contains(android.R.attr.state_pressed)
        if (nowPressed != pressed) {
            pressed = nowPressed
            rebuildShader()
            invalidateSelf()
            return true
        }
        return false
    }

    override fun isStateful(): Boolean = true

    fun setPressedState(isPressed: Boolean) {
        if (pressed != isPressed) {
            pressed = isPressed
            rebuildShader()
            invalidateSelf()
        }
    }

    private fun rebuildPath() {
        clipPath.reset()
        if (drawBounds.isEmpty) return
        val maxR = min(drawBounds.width(), drawBounds.height()) * 0.5f
        val r = config.cornerRadiusPx.coerceIn(0f, maxR)
        if (config.continuousCorners && r > 0.5f) {
            addContinuousRoundRect(clipPath, drawBounds, r)
        } else {
            clipPath.addRoundRect(drawBounds, r, r, Path.Direction.CW)
        }
    }

    private fun rebuildShader() {
        val colors = if (pressed && config.highlightGradientColors != null) {
            config.highlightGradientColors
        } else {
            config.gradientColors
        }
        if (colors == null || colors.size < 2 || drawBounds.isEmpty) {
            fillPaint.shader = null
            return
        }
        val w = drawBounds.width()
        val h = drawBounds.height()
        val sx = drawBounds.left + config.gradientStartX * w
        val sy = drawBounds.top + config.gradientStartY * h
        val ex = drawBounds.left + config.gradientEndX * w
        val ey = drawBounds.top + config.gradientEndY * h
        val stops = config.gradientStops?.takeIf { it.size == colors.size }
        fillPaint.shader = when (config.gradientKind) {
            GradientKind.LINEAR -> LinearGradient(sx, sy, ex, ey, colors, stops, Shader.TileMode.CLAMP)
            GradientKind.RADIAL -> RadialGradient(
                drawBounds.centerX(),
                drawBounds.centerY(),
                (min(w, h) * 0.5f).coerceAtLeast(1f),
                colors,
                stops,
                Shader.TileMode.CLAMP,
            )
            GradientKind.SWEEP -> SweepGradient(
                drawBounds.centerX(),
                drawBounds.centerY(),
                colors,
                stops,
            )
        }
    }

    override fun draw(canvas: Canvas) {
        if (drawBounds.isEmpty) return

        val bgColor = if (pressed) config.highlightColor else config.normalColor
        val bgVisible = ((bgColor ushr 24) and 0xFF) > 0 || fillPaint.shader != null

        val edgeColor = if (pressed) config.highlightLowerEdgeColor else config.lowerEdgeColor
        val drawEdge = edgeColor != null && ((edgeColor ushr 24) and 0xFF) > 0 && config.lowerEdgeHeightPx > 0.25f

        val strokeColor = if (pressed) config.highlightBorderColor else config.borderColor
        val drawStroke = strokeColor != null && ((strokeColor ushr 24) and 0xFF) > 0 && config.borderWidthPx > 0.25f

        if (!bgVisible && !drawEdge && !drawStroke) return

        val save = canvas.save()
        canvas.clipPath(clipPath)

        if (bgVisible) {
            fillPaint.color = scaleAlpha(bgColor, masterAlpha)
            fillPaint.alpha = scaleAlphaByte(bgColor, masterAlpha)
            canvas.drawPath(clipPath, fillPaint)
        }

        if (drawEdge && edgeColor != null) {
            val h = config.lowerEdgeHeightPx.coerceAtMost(drawBounds.height() * 0.35f)
            edgeRect.set(drawBounds.left, drawBounds.bottom - h, drawBounds.right, drawBounds.bottom)
            edgePaint.color = scaleAlpha(edgeColor, masterAlpha)
            canvas.drawRect(edgeRect, edgePaint)
        }

        canvas.restoreToCount(save)

        if (drawStroke && strokeColor != null) {
            borderPaint.strokeWidth = config.borderWidthPx
            borderPaint.color = scaleAlpha(strokeColor, masterAlpha)
            canvas.drawPath(clipPath, borderPaint)
        }
    }

    override fun setAlpha(alpha: Int) {
        masterAlpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        edgePaint.colorFilter = colorFilter
        borderPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        /** Cubic-Bezier continuous rounded rectangle (smoothness factor 0.75r). */
        fun addContinuousRoundRect(path: Path, rect: RectF, radius: Float) {
            val r = radius.coerceIn(0f, min(rect.width(), rect.height()) * 0.5f)
            val k = (r * 1.28f).coerceAtMost(min(rect.width(), rect.height()) * 0.5f)
            val c = r * 0.75f
            val l = rect.left
            val t = rect.top
            val ri = rect.right
            val b = rect.bottom

            path.moveTo(l + k, t)
            path.lineTo(ri - k, t)
            path.cubicTo(ri - c, t, ri, t + c, ri, t + k)
            path.lineTo(ri, b - k)
            path.cubicTo(ri, b - c, ri - c, b, ri - k, b)
            path.lineTo(l + k, b)
            path.cubicTo(l + c, b, l, b - c, l, b - k)
            path.lineTo(l, t + k)
            path.cubicTo(l, t + c, l + c, t, l + k, t)
            path.close()
        }

        private fun scaleAlpha(argb: Int, masterAlpha: Int): Int {
            val a = ((argb ushr 24) and 0xFF)
            val outA = (a * masterAlpha) / 255
            return (outA shl 24) or (argb and 0x00FFFFFF)
        }

        private fun scaleAlphaByte(argb: Int, masterAlpha: Int): Int {
            val a = ((argb ushr 24) and 0xFF)
            return (a * masterAlpha) / 255
        }
    }
}
