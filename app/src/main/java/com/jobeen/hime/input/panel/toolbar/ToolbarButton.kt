package com.jobeen.hime.input.panel.toolbar

import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.core.graphics.withRotation
import com.jobeen.hime.input.panel.Paints
import androidx.core.graphics.withScale
import com.jobeen.hime.input.panel.PanelAction

/**
 * 工具栏图标绘制尺寸钳制（纯函数）：宽超槽宽时等比缩小到槽宽，
 * 中间图标不再与邻钮重叠；槽宽未知（<=0）原样。
 */
internal fun clampedToolbarIconSize(
    widthPx: Float,
    heightPx: Float,
    maxWidthPx: Float,
): Pair<Float, Float> {
    if (maxWidthPx <= 0f || widthPx <= maxWidthPx || widthPx <= 0f) {
        return widthPx to heightPx
    }
    val scale = maxWidthPx / widthPx
    return maxWidthPx to heightPx * scale
}

sealed class ToolbarButton {
    abstract val action: PanelAction
    abstract fun draw(canvas: Canvas, cx: Float, cy: Float, paints: Paints, density: Float, maxWidthPx: Float = 0f)

    /**
     * 工具栏按钮底（2026-10-29 外观轮全局样式）：全局值未设时
     * 不画（现行透明行为）；设了则在内容外扩 7dp 处画圆角底＋边框。
     */
    protected fun drawButtonBackground(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        halfW: Float,
        halfH: Float,
        paints: Paints,
        density: Float,
        /** P4：锁定通知背景样式覆盖（null = 全局钮底，旧口径）。 */
        bgOverride: Int? = null,
    ) {
        val bg = bgOverride ?: paints.toolbarButtonBg ?: return
        val pad = 7f * density
        val left = cx - halfW - pad
        val top = cy - halfH - pad
        val right = cx + halfW + pad
        val bottom = cy + halfH + pad
        val radius = paints.toolbarButtonRadiusDp * density
        paints.toolbarButtonBgPaint.color = bg
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paints.toolbarButtonBgPaint)
        if (paints.toolbarButtonBorderPaint.strokeWidth > 0f) {
            canvas.drawRoundRect(
                left, top, right, bottom, radius, radius, paints.toolbarButtonBorderPaint,
            )
        }
    }
}

class TextButton(
    val label: String,
    override val action: PanelAction,
) : ToolbarButton() {
    override fun draw(canvas: Canvas, cx: Float, cy: Float, paints: Paints, density: Float, maxWidthPx: Float) {
        val textY = cy - (paints.toolbarTextPaint.descent() + paints.toolbarTextPaint.ascent()) / 2f
        val halfW = paints.toolbarTextPaint.measureText(label) / 2f
        val halfH = (paints.toolbarTextPaint.descent() - paints.toolbarTextPaint.ascent()) / 2f
        drawButtonBackground(canvas, cx, cy, halfW, halfH, paints, density)
        canvas.drawText(label, cx, textY, paints.toolbarTextPaint)
    }
}

class ImageButton(
    private val drawable: Drawable?,
    override val action: PanelAction,
    private val rotation: Float = 0f,
    private val mirrorX: Boolean = false,
    private val iconScale: Float = 1f,
    /** P4：锁定通知样式覆盖（null = 全局钮底／图标色，旧口径）。 */
    private val bgColor: Int? = null,
    private val iconTint: Int? = null,
    /**
     * 是否给图标染色：内置默认图标染工具栏图标色；图标主题图标
     * 自带颜色（全彩 PNG/SVG 显式 fill），染色会压成单色剪影，
     * 与键面 applyThemeIcon 清 tint 同口径，传 false。
     */
    private val applyTint: Boolean = true,
) : ToolbarButton() {
    override fun draw(canvas: Canvas, cx: Float, cy: Float, paints: Paints, density: Float, maxWidthPx: Float) {
        val d = drawable ?: return
        // 固有尺寸缺失（<=0）的图按默认图标边长 24dp 画：否则 bounds
        // 反转，图标偏移／不可见。正常图标固有尺寸即 24dp 量级，不受影响。
        // 主题缩放后的大图钳到槽宽（留 4dp 间隙），防中间图标重叠。
        val (iw, ih) = clampedToolbarIconSize(
            (d.intrinsicWidth.takeIf { it > 0 }?.toFloat() ?: 24f * density) * iconScale,
            (d.intrinsicHeight.takeIf { it > 0 }?.toFloat() ?: 24f * density) * iconScale,
            if (maxWidthPx > 0f) (maxWidthPx - 4f * density).coerceAtLeast(0f) else 0f,
        )
        drawButtonBackground(canvas, cx, cy, iw / 2f, ih / 2f, paints, density, bgColor)
        if (applyTint) {
            d.setTint(iconTint ?: paints.toolbarIconColor)
        } else {
            d.setTintList(null)
        }
        d.setBounds(
            (cx - iw / 2f).toInt(), (cy - ih / 2f).toInt(),
            (cx + iw / 2f).toInt(), (cy + ih / 2f).toInt(),
        )
        if (mirrorX) {
            canvas.withScale(-1f, 1f, cx, cy) {
                d.draw(this)
            }
        } else if (rotation != 0f) {
            canvas.withRotation(rotation, cx, cy) { d.draw(this) }
        } else {
            d.draw(canvas)
        }
    }
}
