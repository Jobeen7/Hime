package com.jobeen.hime.input.keyboard.key

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import androidx.annotation.ColorInt
import com.jobeen.hime.skin.model.KeyGradient
import com.jobeen.hime.skin.model.KeyGradientType
import kotlin.math.max
import kotlin.math.min

fun radiusDrawable(
    r: Float,
    @ColorInt color: Int = Color.WHITE,
): Drawable = GradientDrawable().apply {
    setColor(color)
    cornerRadius = r
}

fun insetRadiusDrawable(
    hInset: Int,
    vInset: Int,
    r: Float = 0f,
    @ColorInt color: Int = Color.WHITE,
): Drawable = InsetDrawable(
    radiusDrawable(r, color),
    hInset, vInset, hInset, vInset,
)

fun flatKeyBackgroundDrawable(
    @ColorInt bkgColor: Int,
    @ColorInt strokeColor: Int,
    radius: Float,
    strokeWidth: Int,
    hMargin: Int,
    vMargin: Int,
): Drawable = LayerDrawable(
    arrayOf(
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(bkgColor)
            setStroke(strokeWidth, strokeColor)
        },
    ),
).apply {
    setLayerInset(0, hMargin, vMargin, hMargin, vMargin)
}

fun borderedKeyBackgroundDrawable(
    @ColorInt bkgColor: Int,
    @ColorInt strokeColor: Int,
    radius: Float,
    strokeWidth: Int,
    hMargin: Int,
    vMargin: Int,
): Drawable = borderedKeyBackgroundDrawable(
    bkgColor, strokeColor, radius, strokeWidth, hMargin, vMargin, hMargin, vMargin,
)

/** L4 四边版：左／上／右／下内缩可各不相同；对称值与两值版逐像素一致。 */
fun borderedKeyBackgroundDrawable(
    @ColorInt bkgColor: Int,
    @ColorInt strokeColor: Int,
    radius: Float,
    strokeWidth: Int,
    hMarginLeft: Int,
    vMarginTop: Int,
    hMarginRight: Int,
    vMarginBottom: Int,
): Drawable = LayerDrawable(
    arrayOf(
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(bkgColor)
            setStroke(strokeWidth, strokeColor)
        },
    ),
).apply {
    setLayerInset(0, hMarginLeft, vMarginTop, hMarginRight, vMarginBottom)
}

/**
 * 拟态双阴影键面（2026-10-29 item-1）：左上亮影／右下暗影／主形
 * 三层。两影层为半透明圆角矩形相对主形反向偏移 [offsetPx]；
 * 柔和来自半透明色＋小偏移，不做逐像素模糊（每键仅多两个
 * GradientDrawable，零位图分配、零热路径成本；偏移超键间距
 * 时内缩钳制为 0，影层贴边、绝不崩）。
 */
fun dualShadowKeyBackgroundDrawable(
    @ColorInt bkgColor: Int,
    @ColorInt strokeColor: Int,
    radius: Float,
    strokeWidth: Int,
    hMargin: Int,
    vMargin: Int,
    @ColorInt lightColor: Int,
    @ColorInt darkColor: Int,
    offsetPx: Int,
): Drawable = dualShadowKeyBackgroundDrawable(
    bkgColor, strokeColor, radius, strokeWidth,
    hMargin, vMargin, hMargin, vMargin,
    lightColor, darkColor, offsetPx,
)

/** L4 四边版：影层按四边内缩各自偏移；对称值与两值版逐像素一致。 */
fun dualShadowKeyBackgroundDrawable(
    @ColorInt bkgColor: Int,
    @ColorInt strokeColor: Int,
    radius: Float,
    strokeWidth: Int,
    hMarginLeft: Int,
    vMarginTop: Int,
    hMarginRight: Int,
    vMarginBottom: Int,
    @ColorInt lightColor: Int,
    @ColorInt darkColor: Int,
    offsetPx: Int,
): Drawable {
    val o = offsetPx.coerceAtLeast(0)
    val main = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(bkgColor)
        setStroke(strokeWidth, strokeColor)
    }
    val light = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(lightColor)
    }
    val dark = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(darkColor)
    }
    return LayerDrawable(arrayOf(light, dark, main)).apply {
        // 左上亮：左/上内缩减小、右/下内缩增大 → 整体向左上偏移。
        setLayerInset(
            0,
            (hMarginLeft - o).coerceAtLeast(0), (vMarginTop - o).coerceAtLeast(0),
            hMarginRight + o, vMarginBottom + o,
        )
        // 右下暗：反向偏移。
        setLayerInset(
            1,
            hMarginLeft + o, vMarginTop + o,
            (hMarginRight - o).coerceAtLeast(0), (vMarginBottom - o).coerceAtLeast(0),
        )
        setLayerInset(2, hMarginLeft, vMarginTop, hMarginRight, vMarginBottom)
    }
}

/**
 * 样式键面（审计 A 项）：单支 Drawable 画完填充（纯色或渐变）、
 * 描边、模糊阴影与下边缘条。只在键带样式几何面时使用；无几何
 * 面的键一律走既有 GradientDrawable 路径，行为逐字节不变。
 *
 * - 渐变：线性取起止点（缺省上→下）、径向取中心半长边、锥形
 *   取中心扫掠；位置数组缺省均匀分布（解析期已保证等长）。
 * - 阴影：BlurMaskFilter 模糊形状先画（偏移后、填充之下），
 *   须配合视图软件层（KeyView 在有阴影时设置）；无阴影时
 *   不画此层、不碰图层类型。
 * - 下边缘：裁剪到键形内再画底部窄条，圆角处不溢出。
 * - 内阴影（WO38）：填充与下边缘之上、描边之下，沿键形内侧一圈
 *   模糊描边（见 KeyEffectPainter）；无内阴影时不画此层。
 * - 连续圆角：三次贝塞尔近似（控制距 0.75r，比圆弧更贴角、
 *   过渡更平滑）；圆弧仍走系统 addRoundRect。
 * - 透明度：setAlpha 作用于填充/描边/阴影/下边缘全部画笔，
 *   按压淡入淡出沿用既有 LayerDrawable alpha 机制。
 */
class StyledKeyDrawable(
    @ColorInt private val solidColor: Int,
    private val gradient: KeyGradient?,
    private val cornerRadiusPx: Float,
    private val strokeWidthPx: Int = 0,
    @ColorInt private val strokeColor: Int = Color.TRANSPARENT,
    private val continuous: Boolean = false,
    /** 已乘不透明度的阴影色（见 KeyShadowLayer.effectiveColor）；null = 无阴影。 */
    @ColorInt private val shadowColor: Int? = null,
    private val shadowRadiusPx: Float = 0f,
    private val shadowDxPx: Float = 0f,
    private val shadowDyPx: Float = 0f,
    @ColorInt private val lowerEdgeColor: Int? = null,
    private val lowerEdgeHeightPx: Int = 0,
    /**
     * WO38 内阴影（已乘不透明度的阴影色，见 KeyShadowLayer.effectiveColor）；
     * null = 无内阴影。常态／按压各一支由调用方按态取 layer 传入。
     */
    @ColorInt private val innerShadowColor: Int? = null,
    private val innerShadowRadiusPx: Float = 0f,
    private val innerShadowDxPx: Float = 0f,
    private val innerShadowDyPx: Float = 0f,
) : Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val lowerEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val innerShadowPaint: Paint? = if (innerShadowColor != null) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            KeyEffectPainter.configureInnerShadowPaint(this, innerShadowColor, innerShadowRadiusPx)
        }
    } else {
        null
    }
    private var drawableAlpha = 255
    private var fillShader: Shader? = null

    init {
        strokePaint.strokeWidth = strokeWidthPx.toFloat()
        strokePaint.color = strokeColor
        lowerEdgePaint.color = lowerEdgeColor ?: Color.TRANSPARENT
        if (shadowColor != null && shadowRadiusPx > 0f) {
            shadowPaint.maskFilter = BlurMaskFilter(shadowRadiusPx, BlurMaskFilter.Blur.NORMAL)
        }
        shadowPaint.color = shadowColor ?: Color.TRANSPARENT
        applyAlpha()
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        super.onBoundsChange(bounds)
        fillShader = gradient?.let { shaderFor(it, RectF(bounds)) }
    }

    override fun draw(canvas: Canvas) {
        val rect = RectF(bounds)
        if (rect.isEmpty) return
        val radius = min(cornerRadiusPx, min(rect.width(), rect.height()) / 2f)
            .coerceAtLeast(0f)
        val path = cornerPath(rect, radius, continuous)
        // m2：半径为 0 时阴影画笔无模糊滤镜（init 只在 radius > 0 时设
        // BlurMaskFilter），原条件只看 shadowColor != null，会把偏移后
        // 的实色轮廓当阴影画出——须同时要求半径 > 0。
        if (shadowColor != null && shadowRadiusPx > 0f) {
            canvas.save()
            canvas.translate(shadowDxPx, shadowDyPx)
            canvas.drawPath(path, shadowPaint)
            canvas.restore()
        }
        fillPaint.shader = fillShader
        if (gradient == null) {
            fillPaint.color = solidColor
            // Paint.setColor 会整体替换颜色（含 alpha）：setAlpha 只是
            // setColor 的 helper（只改颜色的 alpha 位），draw 里每帧重设
            // 颜色会把 setAlpha(0) 顶回 255——按压层在常态下仍以不透明
            // 填充盖住常态面（像素比对整面 15552 处差即此漏）。重设颜色
            // 后须把 drawable 透明度再补一次；其余画笔的颜色只在 init
            // 设一次，不受此影响。
            fillPaint.alpha = drawableAlpha
        }
        canvas.drawPath(path, fillPaint)
        if (lowerEdgeColor != null && lowerEdgeHeightPx > 0) {
            canvas.save()
            canvas.clipPath(path)
            canvas.drawRect(
                rect.left, rect.bottom - lowerEdgeHeightPx,
                rect.right, rect.bottom, lowerEdgePaint,
            )
            canvas.restore()
        }
        innerShadowPaint?.let {
            KeyEffectPainter.drawInnerShadow(
                canvas, path, it, innerShadowDxPx, innerShadowDyPx,
            )
        }
        if (strokeWidthPx > 0 && strokeColor != Color.TRANSPARENT) {
            val half = strokeWidthPx / 2f
            val inset = RectF(
                rect.left + half, rect.top + half,
                rect.right - half, rect.bottom - half,
            )
            if (!inset.isEmpty) {
                val strokeRadius = (radius - half).coerceAtLeast(0f)
                canvas.drawPath(cornerPath(inset, strokeRadius, continuous), strokePaint)
            }
        }
    }

    private fun shaderFor(gradient: KeyGradient, rect: RectF): Shader {
        // m3：颜色与停靠点先过 gradientStops 归一化（长度不等／停靠点
        // 越界／非递增时丢弃停靠点走均匀分布；少于 2 色时补齐），
        // 否则 LinearGradient/RadialGradient/SweepGradient 在长度
        // 不等时抛 IllegalArgumentException。
        val (colors, positions) = gradientStops(gradient.colors, gradient.locations)
        return when (gradient.type) {
            KeyGradientType.LINEAR -> {
                val start = gradient.startPoint
                val end = gradient.endPoint
                LinearGradient(
                    rect.left + (start?.x ?: 0.5f) * rect.width(),
                    rect.top + (start?.y ?: 0f) * rect.height(),
                    rect.left + (end?.x ?: 0.5f) * rect.width(),
                    rect.top + (end?.y ?: 1f) * rect.height(),
                    colors, positions, Shader.TileMode.CLAMP,
                )
            }
            KeyGradientType.RADIAL -> RadialGradient(
                rect.centerX(), rect.centerY(),
                max(rect.width(), rect.height()) / 2f,
                colors, positions, Shader.TileMode.CLAMP,
            )
            KeyGradientType.CONIC -> SweepGradient(
                rect.centerX(), rect.centerY(), colors, positions,
            )
        }
    }

    private fun applyAlpha() {
        fillPaint.alpha = drawableAlpha
        strokePaint.alpha = drawableAlpha
        shadowPaint.alpha = drawableAlpha
        lowerEdgePaint.alpha = drawableAlpha
        innerShadowPaint?.alpha = drawableAlpha
    }

    override fun setAlpha(alpha: Int) {
        drawableAlpha = alpha.coerceIn(0, 255)
        applyAlpha()
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        strokePaint.colorFilter = colorFilter
        lowerEdgePaint.colorFilter = colorFilter
        // m1：与 setAlpha/applyAlpha 覆盖的五支画笔对齐——阴影与内阴影
        // 也须跟随滤镜，否则灰度/去色滤镜下阴影仍以原色出现。
        shadowPaint.colorFilter = colorFilter
        innerShadowPaint?.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        /**
         * m3：渐变停靠点归一化（纯函数，JVM 可单测）。
         * - 空颜色表 → 双透明色均匀渐变（不崩）；
         * - 单色 → 复制为双色；
         * - 停靠点与颜色不等长、越界 [0,1] 或非严格递增 → 丢弃停靠点，
         *   返回 null（调用方走均匀分布）。
         */
        internal fun gradientStops(
            colors: List<Int>,
            locations: List<Float>?,
        ): Pair<IntArray, FloatArray?> {
            val safeColors = when {
                colors.isEmpty() -> intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT)
                colors.size == 1 -> intArrayOf(colors[0], colors[0])
                else -> colors.toIntArray()
            }
            val safePositions = locations?.toFloatArray()?.takeIf { positions ->
                positions.size == safeColors.size &&
                    positions.all { it in 0f..1f } &&
                    positions.asList().zipWithNext().all { (a, b) -> a < b }
            }
            return safeColors to safePositions
        }

        /**
         * 圆角路径：连续曲线用三次贝塞尔（控制距 0.75r），
         * 圆弧用系统圆角矩形。
         */
        fun cornerPath(rect: RectF, radius: Float, continuous: Boolean): Path {
            val path = Path()
            if (radius <= 0f) {
                path.addRect(rect, Path.Direction.CW)
                return path
            }
            if (!continuous) {
                path.addRoundRect(rect, radius, radius, Path.Direction.CW)
                return path
            }
            val r = radius
            val k = r * 0.75f
            path.moveTo(rect.left + r, rect.top)
            path.lineTo(rect.right - r, rect.top)
            path.cubicTo(
                rect.right - r + k, rect.top,
                rect.right, rect.top + r - k,
                rect.right, rect.top + r,
            )
            path.lineTo(rect.right, rect.bottom - r)
            path.cubicTo(
                rect.right, rect.bottom - r + k,
                rect.right - r + k, rect.bottom,
                rect.right - r, rect.bottom,
            )
            path.lineTo(rect.left + r, rect.bottom)
            path.cubicTo(
                rect.left + r - k, rect.bottom,
                rect.left, rect.bottom - r + k,
                rect.left, rect.bottom - r,
            )
            path.lineTo(rect.left, rect.top + r)
            path.cubicTo(
                rect.left, rect.top + r - k,
                rect.left + r - k, rect.top,
                rect.left + r, rect.top,
            )
            path.close()
            return path
        }
    }
}
