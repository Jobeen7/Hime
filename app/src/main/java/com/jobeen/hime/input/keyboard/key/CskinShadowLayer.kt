// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * Dedicated unclipped bottom shadow layer placed behind all key views (index 0).
 *
 * Drawing outer shadows in a single shared layer avoids clipping shadows at
 * individual key bounds and avoids switching dozens of key views into software
 * layers separately.
 */
class CskinShadowLayer(context: Context) : View(context) {

    data class ShadowSpec(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val cornerRadiusPx: Float,
        val continuousCorners: Boolean,
        val color: Int,
        val blurRadiusPx: Float,
        val offsetXPx: Float,
        val offsetYPx: Float,
        val spreadPx: Float = 0f,
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()
    private val path = Path()
    private val specs = ArrayList<ShadowSpec>()
    private var cachedBlurRadius = -1f
    private var cachedFilter: BlurMaskFilter? = null

    init {
        setWillNotDraw(false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isFocusable = false
    }

    fun updateShadows(items: List<ShadowSpec>) {
        specs.clear()
        specs.addAll(items)
        val needsBlur = specs.any { it.blurRadiusPx > 0.5f }
        // Software layer is enabled ONLY on this single shadow view, never per key.
        val desiredType = if (needsBlur) LAYER_TYPE_SOFTWARE else LAYER_TYPE_NONE
        if (layerType != desiredType) {
            setLayerType(desiredType, null)
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (specs.isEmpty()) return
        for (item in specs) {
            if (((item.color ushr 24) and 0xFF) == 0) continue
            rect.set(
                item.left - item.spreadPx + item.offsetXPx,
                item.top - item.spreadPx + item.offsetYPx,
                item.right + item.spreadPx + item.offsetXPx,
                item.bottom + item.spreadPx + item.offsetYPx,
            )
            if (rect.width() <= 0f || rect.height() <= 0f) continue

            paint.color = item.color
            if (item.blurRadiusPx > 0.5f) {
                if (cachedBlurRadius != item.blurRadiusPx) {
                    cachedBlurRadius = item.blurRadiusPx
                    cachedFilter = BlurMaskFilter(item.blurRadiusPx, BlurMaskFilter.Blur.NORMAL)
                }
                paint.maskFilter = cachedFilter
            } else {
                paint.maskFilter = null
            }

            path.reset()
            if (item.continuousCorners && item.cornerRadiusPx > 0.5f) {
                CskinKeyDrawable.addContinuousRoundRect(path, rect, item.cornerRadiusPx)
            } else {
                path.addRoundRect(rect, item.cornerRadiusPx, item.cornerRadiusPx, Path.Direction.CW)
            }
            canvas.drawPath(path, paint)
        }
    }
}
