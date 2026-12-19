package com.jobeen.hime.input.keyboard.key

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import com.jobeen.hime.skin.effects.KeyEffectPrefs
import com.jobeen.hime.skin.effects.KeyGapEvent
import com.jobeen.hime.skin.effects.KeyGapLightConfig
import com.jobeen.hime.skin.effects.KeyGapLightStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 键缝动效光层：画在键帽下面一层，只从键缝里露出来，颜色取主题强调色。
 *
 * 性能红线：
 * - 总开关关时根本不挂载（BaseKeyboard 只在 enabled 时建本视图）；
 * - 只在有动效在走时向 Choreographer 要帧，走完即停；不可见/脱窗立即停帧清场；
 * - 同时在走的脉冲/色带各最多 8 个（定长数组，打得再快不积压）；
 * - onDraw 热路径零分配：Paint/Path/数组全部预分配复用。
 *
 * 样式与触发数值照来源仓 C 最新版：线路/方框/菱形三样式，速度/距离/
 * 线宽/亮度/拖尾/层数细调，打字/删除/上屏/切换/长按进度/空格移光标/
 * 语音音量七种触发分项开关（见 KeyEffectPrefs 常量）。
 */
class KeyGapLightView(context: Context) : View(context) {

    var config: KeyGapLightConfig = KeyGapLightConfig()
    var accentColor: Int = 0xFF1E88E5.toInt()

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()

    // 键格矩形（左上右下 × N），由 BaseKeyboard 在布局后供给；只读不改。
    private var keyRects = FloatArray(0)
    private var keyCount = 0
    private var unitPx = 0f

    fun setKeyRects(rects: FloatArray, count: Int) {
        keyRects = rects
        keyCount = count
        var sum = 0f
        var n = 0
        for (i in 0 until count) {
            val w = rects[i * 4 + 2] - rects[i * 4]
            if (w > 0f) { sum += w; n++ }
        }
        unitPx = if (n > 0) sum / n else 0f
    }

    // 脉冲（打字往外/删除往里）：定长环，满了顶掉最旧的。
    private val pulseStart = LongArray(KeyEffectPrefs.GAP_MAX_PULSES)
    private val pulseRect = FloatArray(KeyEffectPrefs.GAP_MAX_PULSES * 4)
    private val pulsePull = BooleanArray(KeyEffectPrefs.GAP_MAX_PULSES)
    private var pulseHead = 0
    private var pulseCount = 0

    // 色带（上屏升起/回车扫/切换扩散）：type 0=wave 1=rise 2=sweep。
    private val bandStart = LongArray(KeyEffectPrefs.GAP_MAX_PULSES)
    private val bandType = IntArray(KeyEffectPrefs.GAP_MAX_PULSES)
    private val bandRect = FloatArray(KeyEffectPrefs.GAP_MAX_PULSES * 4)
    private val bandDelay = LongArray(KeyEffectPrefs.GAP_MAX_PULSES)
    private var bandHead = 0
    private var bandCount = 0

    // 长按进度：键矩形 + 起点 + 走满时长。
    private val holdStart = LongArray(KeyEffectPrefs.GAP_MAX_PULSES)
    private val holdDuration = LongArray(KeyEffectPrefs.GAP_MAX_PULSES)
    private val holdRect = FloatArray(KeyEffectPrefs.GAP_MAX_PULSES * 4)
    private var holdCount = 0

    // 空格移光标：轨道色块 + 刻度。
    private var beadOn = false
    private var beadX = 0f
    private var beadY = 0f
    private var beadEndAt = -1L
    private val tickStart = LongArray(KeyEffectPrefs.GAP_MAX_PULSES * 2)
    private val tickX = FloatArray(KeyEffectPrefs.GAP_MAX_PULSES * 2)
    private var tickHead = 0
    private var tickCount = 0

    // 语音音量：量化级数环（最下面最新），80ms 滑动。
    private val voiceLevels = IntArray(KeyEffectPrefs.GAP_VOICE_MAX_ROWS)
    private val voiceFrom = FloatArray(KeyEffectPrefs.GAP_VOICE_MAX_ROWS)
    private var voiceGlideStart = -1L
    private var voiceActive = false

    private var framePosted = false
    private val frameCallback = Choreographer.FrameCallback {
        framePosted = false
        if (!isShown || !isAttachedToWindow) return@FrameCallback
        invalidate()
        if (hasActive()) postFrame()
    }

    private fun postFrame() {
        if (framePosted) return
        framePosted = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stopFrames() {
        if (framePosted) {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
            framePosted = false
        }
    }

    private fun scaledMs(ms: Float): Long =
        (ms / config.speed).toLong().coerceAtLeast(1L)

    private fun hasActive(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (pulseCount > 0 || bandCount > 0 || holdCount > 0) return true
        if (beadOn || beadEndAt >= 0L) return true
        if (tickCount > 0) return true
        if (voiceActive && voiceGlideStart >= 0L &&
            now - voiceGlideStart < KeyEffectPrefs.GAP_VOICE_GLIDE_MS
        ) return true
        return false
    }

    /** 打字（往外走）/删除（往里收）脉冲。[rect] 为键格在本层坐标的左上右下。 */
    fun press(event: KeyGapEvent, left: Float, top: Float, right: Float, bottom: Float) {
        if (!config.eventEnabled(event)) return
        val i = pulseHead
        pulseHead = (pulseHead + 1) % KeyEffectPrefs.GAP_MAX_PULSES
        if (pulseCount < KeyEffectPrefs.GAP_MAX_PULSES) pulseCount++
        pulseStart[i] = SystemClock.uptimeMillis()
        pulseRect[i * 4] = left; pulseRect[i * 4 + 1] = top
        pulseRect[i * 4 + 2] = right; pulseRect[i * 4 + 3] = bottom
        pulsePull[i] = event == KeyGapEvent.DELETE
        invalidate()
        postFrame()
    }

    /** 上屏升起（空格）/整排扫（回车）/切换扩散。 */
    fun band(event: KeyGapEvent, type: Int, left: Float, top: Float, right: Float, bottom: Float) {
        if (!config.eventEnabled(event)) return
        val i = bandHead
        bandHead = (bandHead + 1) % KeyEffectPrefs.GAP_MAX_PULSES
        if (bandCount < KeyEffectPrefs.GAP_MAX_PULSES) bandCount++
        bandStart[i] = SystemClock.uptimeMillis()
        bandType[i] = type
        bandRect[i * 4] = left; bandRect[i * 4 + 1] = top
        bandRect[i * 4 + 2] = right; bandRect[i * 4 + 3] = bottom
        bandDelay[i] = when (type) {
            BAND_RISE -> scaledMs(90f)
            BAND_SWEEP -> scaledMs(130f)
            else -> 0L
        }
        invalidate()
        postFrame()
    }

    fun holdStart(left: Float, top: Float, right: Float, bottom: Float, durationMs: Long) {
        if (!config.eventEnabled(KeyGapEvent.HOLD) || durationMs <= 0L) return
        if (holdCount >= KeyEffectPrefs.GAP_MAX_PULSES) return
        val i = holdCount++
        holdStart[i] = SystemClock.uptimeMillis()
        holdDuration[i] = durationMs
        holdRect[i * 4] = left; holdRect[i * 4 + 1] = top
        holdRect[i * 4 + 2] = right; holdRect[i * 4 + 3] = bottom
        invalidate()
        postFrame()
    }

    fun holdEnd() {
        if (holdCount == 0) return
        holdCount = 0
        invalidate()
    }

    /** 空格移光标：[x] 手指在本层坐标的横坐标，[railY] 空格上沿键缝中线。 */
    fun bead(x: Float, railY: Float, entered: Boolean) {
        if (!config.eventEnabled(KeyGapEvent.SPACE)) return
        beadOn = true
        beadEndAt = -1L
        beadX = x
        beadY = railY
        if (entered) {
            // 进入时从手指处扩开一次（切换扩散同速）。
            band(KeyGapEvent.SPACE, BAND_WAVE, x, railY, x, railY)
        }
        invalidate()
    }

    fun beadTick() {
        if (!config.eventEnabled(KeyGapEvent.SPACE) || !beadOn) return
        val i = tickHead
        tickHead = (tickHead + 1) % tickStart.size
        if (tickCount < tickStart.size) tickCount++
        tickStart[i] = SystemClock.uptimeMillis()
        tickX[i] = beadX
        invalidate()
        postFrame()
    }

    fun beadEnd() {
        if (!beadOn) return
        beadOn = false
        beadEndAt = SystemClock.uptimeMillis()
        invalidate()
        postFrame()
    }

    /** 语音音量（0～1）：量化级数变了才动，没声音时不出帧。 */
    fun voice(level: Float) {
        if (!config.eventEnabled(KeyGapEvent.VOICE)) return
        val quantized = KeyEffectPrefs.voiceLevel(level)
        if (quantized == voiceLevels[0] && voiceActive) return
        val progress = voiceProgress()
        for (row in voiceLevels.indices) {
            voiceFrom[row] = voiceFrom[row] + (voiceLevels[row] - voiceFrom[row]) * progress
        }
        for (row in voiceLevels.lastIndex downTo 1) {
            voiceLevels[row] = voiceLevels[row - 1]
            voiceFrom[row] = voiceFrom[row - 1]
        }
        voiceLevels[0] = quantized
        voiceActive = quantized > 0 || voiceLevels.any { it > 0 }
        voiceGlideStart = SystemClock.uptimeMillis()
        invalidate()
        postFrame()
    }

    private fun voiceProgress(): Float {
        if (voiceGlideStart < 0L) return 1f
        val elapsed = SystemClock.uptimeMillis() - voiceGlideStart
        return (elapsed.toFloat() / KeyEffectPrefs.GAP_VOICE_GLIDE_MS).coerceIn(0f, 1f)
    }

    fun clearAll() {
        pulseCount = 0; bandCount = 0; holdCount = 0; tickCount = 0
        beadOn = false; beadEndAt = -1L; voiceActive = false
        voiceLevels.fill(0); voiceFrom.fill(0f)
        stopFrames()
        invalidate()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) clearAll()
    }

    override fun onDetachedFromWindow() {
        clearAll()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!config.enabled || width <= 0 || height <= 0) return
        val now = SystemClock.uptimeMillis()
        drawPulses(canvas, now)
        drawBands(canvas, now)
        drawHolds(canvas, now)
        drawBead(canvas, now)
        drawVoice(canvas)
    }

    private fun alphaFor(fraction: Float): Int =
        (255f * config.brightness * fraction.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)

    private fun lineWidthPx(): Float {
        // 线宽不会超过键缝宽度：键缝约取键格与键帽差的估计上限 8dp。
        return min(config.widthDp, 8f) * density
    }

    private fun drawPulses(canvas: Canvas, now: Long) {
        if (pulseCount == 0) return
        val duration = KeyEffectPrefs.gapPulseDurationMs(config.speed)
        val reachPx = config.reach * max(unitPx, 1f)
        paint.color = accentColor
        paint.strokeWidth = lineWidthPx()
        var alive = 0
        for (slot in 0 until KeyEffectPrefs.GAP_MAX_PULSES) {
            if (slot >= pulseCount && pulseCount < KeyEffectPrefs.GAP_MAX_PULSES) break
            val elapsed = now - pulseStart[slot]
            if (elapsed < 0L || elapsed >= duration) continue
            alive++
            var progress = elapsed.toFloat() / duration
            if (pulsePull[slot]) progress = 1f - progress
            val left = pulseRect[slot * 4]; val top = pulseRect[slot * 4 + 1]
            val right = pulseRect[slot * 4 + 2]; val bottom = pulseRect[slot * 4 + 3]
            for (layer in 0 until config.layers) {
                val layerProgress = (progress - layer * 0.18f).coerceIn(0f, 1f)
                if (layerProgress <= 0f) continue
                val fade = (1f - layerProgress) * (1f - layer * 0.25f)
                when (config.style) {
                    KeyGapLightStyle.TRACE -> drawTrace(
                        canvas, left, top, right, bottom, reachPx * layerProgress, fade,
                    )
                    KeyGapLightStyle.FRAME -> drawFrame(
                        canvas, left, top, right, bottom, reachPx * layerProgress, fade, diamond = false,
                    )
                    KeyGapLightStyle.DIAMOND -> drawFrame(
                        canvas, left, top, right, bottom, reachPx * layerProgress, fade, diamond = true,
                    )
                }
            }
        }
        if (alive == 0) pulseCount = 0
    }

    /** 线路：沿键缝横竖线往四面走，拖尾分 5 级变淡。 */
    private fun drawTrace(
        canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float,
        reach: Float, fade: Float,
    ) {
        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        val tailLength = reach * (0.25f + config.tail * 0.75f)
        for (step in 0 until KeyEffectPrefs.GAP_TAIL_STEPS) {
            val from = reach - tailLength * step / KeyEffectPrefs.GAP_TAIL_STEPS
            val to = reach - tailLength * (step + 1) / KeyEffectPrefs.GAP_TAIL_STEPS
            if (from <= 0f) break
            val segFrom = max(to, 0f)
            paint.alpha = alphaFor(fade * (1f - step.toFloat() / KeyEffectPrefs.GAP_TAIL_STEPS))
            // 四个方向沿键缝中线（键格四边）走。
            canvas.drawLine(cx + segFrom, top, cx + from, top, paint)
            canvas.drawLine(cx - from, top, cx - segFrom, top, paint)
            canvas.drawLine(cx + segFrom, bottom, cx + from, bottom, paint)
            canvas.drawLine(cx - from, bottom, cx - segFrom, bottom, paint)
            canvas.drawLine(left, cy + segFrom, left, cy + from, paint)
            canvas.drawLine(left, cy - from, left, cy - segFrom, paint)
            canvas.drawLine(right, cy + segFrom, right, cy + from, paint)
            canvas.drawLine(right, cy - from, right, cy - segFrom, paint)
        }
    }

    /** 方框/菱形：从按下的键往外扩。 */
    private fun drawFrame(
        canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float,
        expand: Float, fade: Float, diamond: Boolean,
    ) {
        val tailLength = expand * (0.25f + config.tail * 0.75f)
        for (step in 0 until KeyEffectPrefs.GAP_TAIL_STEPS) {
            val e = expand - tailLength * step / KeyEffectPrefs.GAP_TAIL_STEPS
            if (e < 0f) break
            paint.alpha = alphaFor(fade * (1f - step.toFloat() / KeyEffectPrefs.GAP_TAIL_STEPS))
            if (diamond) {
                val cx = (left + right) / 2f
                val cy = (top + bottom) / 2f
                val rx = (right - left) / 2f + e
                val ry = (bottom - top) / 2f + e
                path.rewind()
                path.moveTo(cx, cy - ry)
                path.lineTo(cx + rx, cy)
                path.lineTo(cx, cy + ry)
                path.lineTo(cx - rx, cy)
                path.close()
                canvas.drawPath(path, paint)
            } else {
                canvas.drawRect(left - e, top - e, right + e, bottom + e, paint)
            }
        }
    }

    private fun drawBands(canvas: Canvas, now: Long) {
        if (bandCount == 0) return
        fillPaint.color = accentColor
        var alive = 0
        for (slot in 0 until KeyEffectPrefs.GAP_MAX_PULSES) {
            if (slot >= bandCount && bandCount < KeyEffectPrefs.GAP_MAX_PULSES) break
            val left = bandRect[slot * 4]; val top = bandRect[slot * 4 + 1]
            val right = bandRect[slot * 4 + 2]; val bottom = bandRect[slot * 4 + 3]
            val duration = when (bandType[slot]) {
                BAND_RISE -> scaledMs(KeyEffectPrefs.GAP_RISE_MS.toFloat())
                BAND_SWEEP -> scaledMs(KeyEffectPrefs.GAP_SWEEP_MS.toFloat())
                else -> {
                    val far = max(
                        max(abs(left), abs(width - left)),
                        max(abs(top), abs(height - top)),
                    )
                    scaledMs(far / density / KeyEffectPrefs.GAP_WAVE_DP_PER_MS)
                }
            }
            val elapsed = now - bandStart[slot] - bandDelay[slot]
            if (elapsed < 0L) { alive++; continue }
            if (elapsed >= duration) continue
            alive++
            val progress = elapsed.toFloat() / duration
            val fade = 1f - progress
            when (bandType[slot]) {
                BAND_RISE -> {
                    // 一块和键一样宽的色带往上走到按键区顶边。
                    val bandH = (bottom - top).coerceAtLeast(1f)
                    val y = bottom - progress * (bottom + bandH)
                    for (step in 0 until KeyEffectPrefs.GAP_TAIL_STEPS) {
                        fillPaint.alpha = alphaFor(
                            fade * (1f - step.toFloat() / KeyEffectPrefs.GAP_TAIL_STEPS),
                        )
                        val segH = bandH / KeyEffectPrefs.GAP_TAIL_STEPS
                        canvas.drawRect(left, y + step * segH, right, y + (step + 1) * segH, fillPaint)
                    }
                }
                BAND_SWEEP -> {
                    // 整排色带从下往上扫。
                    val y = height - progress * height
                    val bandH = max(unitPx, 1f)
                    for (step in 0 until KeyEffectPrefs.GAP_TAIL_STEPS) {
                        fillPaint.alpha = alphaFor(
                            fade * (1f - step.toFloat() / KeyEffectPrefs.GAP_TAIL_STEPS),
                        )
                        val segH = bandH / KeyEffectPrefs.GAP_TAIL_STEPS
                        canvas.drawRect(0f, y + step * segH, width.toFloat(), y + (step + 1) * segH, fillPaint)
                    }
                }
                else -> {
                    // 切换扩散：从点的那个键扩开（方框前沿 + 拖尾）。
                    paint.color = accentColor
                    paint.strokeWidth = lineWidthPx()
                    val expand = progress * max(width, height).toFloat()
                    drawFrame(canvas, left, top, right, bottom, expand, fade, diamond = false)
                }
            }
        }
        if (alive == 0) bandCount = 0
    }

    private fun drawHolds(canvas: Canvas, now: Long) {
        if (holdCount == 0) return
        paint.color = accentColor
        paint.strokeWidth = lineWidthPx()
        var alive = 0
        for (i in 0 until holdCount) {
            val elapsed = now - holdStart[i]
            if (elapsed < 0L || elapsed >= holdDuration[i]) continue
            alive++
            val progress = elapsed.toFloat() / holdDuration[i]
            val left = holdRect[i * 4]; val top = holdRect[i * 4 + 1]
            val right = holdRect[i * 4 + 2]; val bottom = holdRect[i * 4 + 3]
            val perimeter = 2f * ((right - left) + (bottom - top))
            var remaining = perimeter * progress
            paint.alpha = alphaFor(1f)
            // 沿键边走一圈：上→右→下→左。
            val topLen = min(remaining, right - left)
            canvas.drawLine(left, top, left + topLen, top, paint)
            remaining -= topLen
            if (remaining <= 0f) continue
            val rightLen = min(remaining, bottom - top)
            canvas.drawLine(right, top, right, top + rightLen, paint)
            remaining -= rightLen
            if (remaining <= 0f) continue
            val bottomLen = min(remaining, right - left)
            canvas.drawLine(right, bottom, right - bottomLen, bottom, paint)
            remaining -= bottomLen
            if (remaining <= 0f) continue
            val leftLen = min(remaining, bottom - top)
            canvas.drawLine(left, bottom, left, bottom - leftLen, paint)
        }
        if (alive == 0) holdCount = 0
    }

    private fun drawBead(canvas: Canvas, now: Long) {
        val fading = beadEndAt >= 0L
        if (!beadOn && !fading && tickCount == 0) return
        val fade = if (fading) {
            val elapsed = now - beadEndAt
            if (elapsed >= KeyEffectPrefs.GAP_BEAD_FADE_MS) {
                beadEndAt = -1L
                0f
            } else {
                1f - elapsed.toFloat() / KeyEffectPrefs.GAP_BEAD_FADE_MS
            }
        } else 1f
        if (fade > 0f) {
            val strong = min(1f, config.brightness * KeyEffectPrefs.GAP_CURSOR_BOOST)
            val gapHalf = lineWidthPx()
            fillPaint.color = accentColor
            // 轨道：空格上面键缝横贯整块键盘。
            fillPaint.alpha = (255f * strong * KeyEffectPrefs.GAP_RAIL_SHADE * fade).toInt()
            canvas.drawRect(0f, beadY - gapHalf, width.toFloat(), beadY + gapHalf, fillPaint)
            // 光柱：色块往上到按键区顶边。
            val beam = KeyEffectPrefs.GAP_BEAM_HALF_DP * density
            fillPaint.alpha = (255f * strong * KeyEffectPrefs.GAP_BEAM_SHADE * fade).toInt()
            canvas.drawRect(beadX - beam, 0f, beadX + beam, beadY - gapHalf, fillPaint)
            // 色块。
            val beadHalf = KeyEffectPrefs.GAP_BEAD_HALF_DP * density
            fillPaint.alpha = (255f * strong * fade).toInt()
            canvas.drawRect(beadX - beadHalf, beadY - gapHalf, beadX + beadHalf, beadY + gapHalf, fillPaint)
        }
        // 每走一格留下的刻度。
        if (tickCount > 0) {
            val duration = scaledMs(KeyEffectPrefs.GAP_TICK_MS.toFloat())
            fillPaint.color = accentColor
            var alive = 0
            for (slot in tickStart.indices) {
                if (slot >= tickCount && tickCount < tickStart.size) break
                val elapsed = now - tickStart[slot]
                if (elapsed < 0L || elapsed >= duration) continue
                alive++
                val half = max(lineWidthPx(), KeyEffectPrefs.GAP_TICK_MIN_DP * density) / 2f
                fillPaint.alpha = alphaFor(1f - elapsed.toFloat() / duration)
                canvas.drawRect(tickX[slot] - half, beadY - half, tickX[slot] + half, beadY + half, fillPaint)
            }
            if (alive == 0) tickCount = 0
        }
    }

    private fun drawVoice(canvas: Canvas) {
        if (!voiceActive || keyCount == 0) return
        // 两排键之间的键缝中线：取各键行底边去重后从下往上。
        val progress = voiceProgress()
        fillPaint.color = accentColor
        val center = width / 2f
        val gapHalf = lineWidthPx()
        var rowIndex = 0
        var lastBottom = Float.NaN
        // 从下往上扫键格，底边变化即一行键缝（最多 8 排）。
        for (i in keyCount - 1 downTo 0) {
            if (rowIndex >= KeyEffectPrefs.GAP_VOICE_MAX_ROWS) break
            val bottom = keyRects[i * 4 + 3]
            if (!lastBottom.isNaN() && abs(bottom - lastBottom) < 1f) continue
            lastBottom = bottom
            val level = voiceFrom[rowIndex] +
                (voiceLevels[rowIndex] - voiceFrom[rowIndex]) * progress
            if (level > 0f) {
                val half = center * level / KeyEffectPrefs.GAP_VOICE_LEVELS
                fillPaint.alpha = alphaFor(1f)
                canvas.drawRect(center - half, bottom - gapHalf, center + half, bottom + gapHalf, fillPaint)
            }
            rowIndex++
        }
    }

    companion object {
        const val BAND_WAVE = 0
        const val BAND_RISE = 1
        const val BAND_SWEEP = 2
    }
}
