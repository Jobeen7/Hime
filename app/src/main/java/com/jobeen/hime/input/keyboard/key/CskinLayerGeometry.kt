// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import com.jobeen.hime.skin.model.CskinSkinLayer
import com.jobeen.hime.skin.model.SpriteFrame
import com.jobeen.hime.skin.model.SpriteRect
import com.jobeen.hime.skin.model.SpriteInsets
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/** Small pure geometry surface shared by the renderer and host regressions. */
internal data class CskinLayerBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

internal fun cskinLayerBounds(layer: CskinSkinLayer, width: Float, height: Float, density: Float): CskinLayerBounds {
    fun safe(value: Double, fallback: Double = 0.0): Float =
        value.takeIf { it.isFinite() }?.coerceIn(-4096.0, 4096.0)?.toFloat() ?: fallback.toFloat()
    val d = density.takeIf { it.isFinite() && it > 0f } ?: 1f
    val left = safe(layer.insetLeft) * d
    val top = safe(layer.insetTop) * d
    val availableWidth = (width - left - safe(layer.insetRight) * d).coerceAtLeast(0f)
    val availableHeight = (height - top - safe(layer.insetBottom) * d).coerceAtLeast(0f)
    val w = layer.width?.takeIf { it.isFinite() && it > 0.0 }?.let { min(it.toFloat() * d, availableWidth) }
        ?: availableWidth
    val h = layer.height?.takeIf { it.isFinite() && it > 0.0 }?.let { min(it.toFloat() * d, availableHeight) }
        ?: availableHeight
    val x = left + (availableWidth - w) * safe(layer.biasX, .5).coerceIn(0f, 1f) + safe(layer.offsetX) * d
    val y = top + (availableHeight - h) * safe(layer.biasY, .5).coerceIn(0f, 1f) + safe(layer.offsetY) * d
    return CskinLayerBounds(x, y, x + w, y + h)
}

internal fun cskinLayerColor(raw: String?): Int? {
    val body = raw?.takeIf { it.startsWith('#') }?.substring(1) ?: return null
    if (body.length != 6 && body.length != 8) return null
    if (body.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
    return body.toLongOrNull(16)?.let { if (body.length == 6) (it or 0xff000000L).toInt() else it.toInt() }
}

internal fun cskinLayerColors(layer: CskinSkinLayer, pressed: Boolean): Pair<Int?, Int?> =
    (cskinLayerColor(if (pressed) layer.highlightColor ?: layer.normalColor else layer.normalColor)) to
        (cskinLayerColor(if (pressed) layer.highlightBorderColor ?: layer.borderColor else layer.borderColor))

/** Pressed solid fills replace the normal gradient instead of being covered by it. */
internal fun cskinLayerGradientColors(layer: CskinSkinLayer, pressed: Boolean): List<Int> =
    when {
        pressed && layer.highlightGradientColors.isNotEmpty() -> layer.highlightGradientColors
        pressed && layer.highlightColor != null -> emptyList()
        else -> layer.gradientColors
    }.mapNotNull(::cskinLayerColor)

internal fun orderedCskinLayers(source: List<CskinSkinLayer>, pressed: Boolean): List<CskinSkinLayer> =
    source.take(32).withIndex().sortedWith(
        compareBy<IndexedValue<CskinSkinLayer>> {
            when (it.value.phase) { "background" -> 0; "overlay" -> 2; else -> 1 }
        }.thenBy {
            (if (pressed) it.value.pressedZ ?: it.value.z else it.value.z).takeIf(Double::isFinite) ?: 0.0
        }.thenBy { it.index },
    ).map { it.value }

internal fun scaleCskinSpriteFrame(frame: SpriteFrame, scaleX: Double, scaleY: Double): SpriteFrame {
    if (!scaleX.isFinite() || !scaleY.isFinite() || scaleX <= 0 || scaleY <= 0) return frame
    val left = floor(frame.rect.x * scaleX).toInt()
    val top = floor(frame.rect.y * scaleY).toInt()
    val right = ceil((frame.rect.x.toLong() + frame.rect.width) * scaleX).toInt()
    val bottom = ceil((frame.rect.y.toLong() + frame.rect.height) * scaleY).toInt()
    return SpriteFrame(
        SpriteRect(left, top, (right - left).coerceAtLeast(1), (bottom - top).coerceAtLeast(1)),
        SpriteInsets(
            left = (frame.insets.left * scaleX).toInt(), right = (frame.insets.right * scaleX).toInt(),
            top = (frame.insets.top * scaleY).toInt(), bottom = (frame.insets.bottom * scaleY).toInt(),
        ),
    )
}
