package com.jobeen.hime.input.keyboard.key

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import com.jobeen.hime.skin.effects.KeyEffectPrefs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * 键面炫光层：按下时四块方块光 + 光晕，500ms 走完；按住保留
 * 0.4 底色，松手 180ms 淡出。光色跟随主题强调色（±40° 五色相），
 * 强调色近灰时用固定七彩。只在用户开炫光时才挂载（KeyView 懒建），
 * 关时零挂载；动画器池化复用，onDraw 零分配（方块参数定长数组）。
 * 数值照来源仓 C 最新版 KeyGlow。
 */
class KeyGlowView(context: Context) : View(context) {

    var accentColor: Int = 0xFF1E88E5.toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()
    // 四块方块：x/y 比例、边长比例、角度、旋转量。
    private val squares = FloatArray(4 * 5)
    private var glowColor = 0
    private var elapsed = 1f
    private var heldAlpha = 0f
    private var held = false
    private var cachedShader: RadialGradient? = null
    private var cachedShaderKey = 0L

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = KeyEffectPrefs.GLOW_DURATION_MS.toLong()
        interpolator = LinearInterpolator()
        addUpdateListener {
            elapsed = it.animatedFraction
            invalidate()
        }
    }
    private val releaseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = KeyEffectPrefs.GLOW_RELEASE_MS.toLong()
        interpolator = LinearInterpolator()
        addUpdateListener {
            heldAlpha = KeyEffectPrefs.GLOW_HOLD_ALPHA * (1f - it.animatedFraction)
            invalidate()
        }
    }

    fun press() {
        val palette = KeyEffectPrefs.themedGlowPalette(accentColor)
            ?: KeyEffectPrefs.FALLBACK_GLOW_PALETTE
        glowColor = palette[Random.nextInt(palette.size)]
        for (index in 0 until 4) {
            squares[index * 5] = 0.2f + (index % 2) * 0.6f + (Random.nextFloat() - 0.5f) * 0.25f
            squares[index * 5 + 1] = 0.15f + (index / 2) * 0.7f + (Random.nextFloat() - 0.5f) * 0.25f
            squares[index * 5 + 2] = 0.85f + Random.nextFloat() * 0.50f
            squares[index * 5 + 3] = Random.nextFloat() * 60f - 30f
            squares[index * 5 + 4] = Random.nextFloat() * 100f - 50f
        }
        held = true
        heldAlpha = KeyEffectPrefs.GLOW_HOLD_ALPHA
        releaseAnimator.cancel()
        animator.cancel()
        elapsed = 0f
        visibility = VISIBLE
        animator.start()
        invalidate()
    }

    fun release() {
        if (!held) return
        held = false
        releaseAnimator.cancel()
        releaseAnimator.start()
    }

    fun cancelGlow() {
        animator.cancel()
        releaseAnimator.cancel()
        held = false
        heldAlpha = 0f
        elapsed = 1f
        visibility = GONE
    }

    override fun onDetachedFromWindow() {
        cancelGlow()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val t = elapsed
        if (t >= 1f && heldAlpha <= 0f) return
        val fade = KeyEffectPrefs.glowRemaining(t)
        // 底色：动画中取 fade*0.75 与按住保留的较大者。
        val baseAlpha = max(fade * 0.75f, heldAlpha)
        if (baseAlpha > 0f) {
            paint.shader = null
            paint.color = glowColor
            paint.alpha = (255f * baseAlpha).toInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
        if (t >= 1f) return
        // 光晕：只有光晕用渐变，方块保持方块。
        val cx = width * 0.5f
        val cy = height * 0.55f
        val radius = max(width, height) * 0.8f
        val shaderKey = (width.toLong() shl 42) or (height.toLong() shl 21) or
            (glowColor.toLong() and 0x1FFFFF)
        if (cachedShader == null || cachedShaderKey != shaderKey) {
            cachedShaderKey = shaderKey
            cachedShader = RadialGradient(
                cx, cy, radius,
                intArrayOf(withAlpha(glowColor, 0.25f), withAlpha(glowColor, 0f)),
                null, Shader.TileMode.CLAMP,
            )
        }
        paint.shader = cachedShader
        paint.alpha = (255f * fade).toInt().coerceIn(0, 255)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        val travel = KeyEffectPrefs.glowTravel(t)
        val minDim = min(width, height).toFloat()
        for (index in 0 until 4) {
            val side = minDim * squares[index * 5 + 2] * KeyEffectPrefs.glowSquareSize(t)
            val centerX = width * squares[index * 5]
            val centerY = height * (squares[index * 5 + 1] - travel * 0.06f)
            val angle = squares[index * 5 + 3] + squares[index * 5 + 4] * travel
            canvas.save()
            canvas.rotate(angle, centerX, centerY)
            // 窄羽化：三层同心方块保直边四角。
            for (layer in 2 downTo 0) {
                val edge = side * layer * 0.015f
                val extent = side + edge * 2f
                paint.color = glowColor
                paint.alpha = (255f * fade * if (layer == 0) 0.22f else 0.035f)
                    .toInt().coerceIn(0, 255)
                rect.set(
                    centerX - extent / 2f, centerY - extent / 2f,
                    centerX + extent / 2f, centerY + extent / 2f,
                )
                val corner = side * 0.09f + edge
                canvas.drawRoundRect(rect, corner, corner, paint)
            }
            canvas.restore()
        }
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        ((alpha * 255f).toInt().coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)
}
