package com.jobeen.hime.input.pinner

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import com.jobeen.hime.data.keyboard.theme.FontRole
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.merge.SyllableStrip
import com.jobeen.hime.engine.data.EngineMessage
import com.jobeen.hime.skin.model.PreeditStyleSpec
import kotlin.math.abs
import kotlin.math.roundToInt

@SuppressLint("ViewConstructor")
class PreeditPinnerView(context: Context) : View(context) {

    var preeditItems: List<EngineMessage.DynamicPreedit.DynamicPreeditItem> = emptyList()
        set(value) {
            field = value
            scrollX = 0f
            scroller.forceFinished(true)
            pendingScrollToEnd = value.isNotEmpty()
            // 内容变更必须强制重排：仅空时 requestLayout 会让非空更新不置
            // 强制标记，PreeditPinner 手动 measure 时规格未变即被 View 跳过
            // onMeasure、沿用上一批内容的宽度（气泡截断的入口缺口）
            requestLayout()
            invalidate()
        }

    /** 外部皮肤「键盘设置 · 预编辑字符」百分比倍率（0% 默认 = 1.0）。 */
    var fontScale: Float = 1f

    /** 外部皮肤「键盘设置 · 脱字符（‸）」：开启时在组字串末尾缀一个 ‸ 标记。 */
    var showCaret: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (preeditItems.isNotEmpty()) requestLayout()
            invalidate()
        }

    var maxWidth: Int = Int.MAX_VALUE
        set(value) {
            if (field != value) {
                field = value
                scrollX = 0f
                scroller.forceFinished(true)
                pendingScrollToEnd = true
                if (preeditItems.isNotEmpty()) requestLayout()
            }
        }

    /**
     * F02 音节条：当前组字串切出的音节段（见 SyllableStrip），
     * 非空时在药丸上方单行显示（只显示、不可点选）；空 = 不显示。
     * 由窗口层 updateDynamicPreedit 随组字串一起写入，与 preeditItems
     * 同批变化，测宽缓存的失效口径与 preeditItems 一致。
     */
    var syllables: List<String> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
            invalidate()
        }

    /** 行内联想（2026-10-29 批量第 5 项）：首选候选的淡色预览，缀在组字内容后；
     *  仅显示、不参与输入；组字为空时 onMeasure/onDraw 本就直接返回，天然不显示 */
    var inlineSuggestion: String? = null
        set(value) {
            if (field != value) {
                field = value
                pendingScrollToEnd = value != null
                requestLayout()
                invalidate()
            }
        }

    /**
     * 药丸高度（审计 B 项）：皮肤 preeditHeight 优先，缺失为旧 30dp。
     * 宿主（PreeditPinner）在主题刷新时写入；onMeasure 直接取用，
     * 宿主手动 measure 前已 forceLayout，无须此处 requestLayout。
     */
    var pillHeightDp: Float = 30f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
    }
    private val secondaryTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
    }
    /**
     * 药丸水平内边距（审计 B 项）：皮肤 preeditStyle.paddingDp
     * 优先（缺失时取 preeditStyle.insets.left），缺省旧 10dp。
     * density 在构造后才赋值，pad 以 getter 惰性求值。
     */
    var pillPadDp: Float = 10f

    /** 药丸圆角（审计 B 项）：皮肤 preeditStyle.cornerRadiusDp，缺省旧 8dp。 */
    var pillCornerRadiusDp: Float = 8f

    private val pad get() = pillPadDp * density
    private val density = context.resources.displayMetrics.density

    private var pendingScrollToEnd = false
    private var contentWidth = 0f
    // onMeasure 真正执行的次数：View.measure 在规格未变且无强制重排标记时
    // 会跳过 onMeasure，此时 measuredWidth 仍是上一批内容的值；
    // PreeditPinner 凭此计数校验手动测宽是否真量过当前内容，未执行时
    // 不得把宽度写进测宽缓存
    var measureCount = 0
        private set
    // onMeasure 算好的逐项绘制宽度，供 onDraw 复用
    private var itemWidths: FloatArray? = null
    private var scrollX = 0f
    private var textScale = 1f
    private val scrolledTextPaint = Paint()
    private val scrolledSecondaryTextPaint = Paint()
    private val ghostPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrolledGhostPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    /** F02 音节条画笔：副色、小一号；随主题副色同步（见 syncDerivedPaints）。 */
    private val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    /** 音节条行高（px）：字高 + 上下各 3dp；无音节时为 0。 */
    private val stripHeightPx: Float get() =
        if (syllables.isEmpty()) 0f else stripPaint.textSize + 6f * density
    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private var lastTouchX = 0f
    private var isDragging = false

    // 缩小适配的最小缩放（最小字号 10dp ÷ 当前主题字号）：必须在
    // applyTheme 写入主题字号后按现字号重算——旧实现在构造期用
    // Paint 默认字号算死，高密度机上结果恒 >1、下限被上限钳成 1，
    // 缩小适配从不生效（L2）。主题未应用前取 1（不限制）
    private var minScale = 1f


    fun applyTheme(bgColor: Int, textColor: Int, secondaryTextColor: Int, textSize: Float) {
        bgPaint.color = bgColor
        textPaint.color = textColor
        textPaint.textSize = textSize * fontScale
        secondaryTextPaint.color = secondaryTextColor
        secondaryTextPaint.textSize = textSize * fontScale - 2
        // 预编辑字族（2026-10-29 外观轮）：皮肤字族＞全局预编辑
        // 选择＞系统默认；无选择时保持原有粗体默认。
        textPaint.typeface =
            GlobalFonts.typefaceFor(context, FontRole.PREEDIT, Typeface.BOLD)
                ?: Typeface.DEFAULT_BOLD
        secondaryTextPaint.typeface =
            GlobalFonts.typefaceFor(context, FontRole.PREEDIT, Typeface.BOLD)
                ?: Typeface.DEFAULT_BOLD
        syncDerivedPaints()
    }

    /** 派生画笔同步（applyTheme 与 applySkinStyle 共用）：滚动态画笔、幽灵画笔与最小缩放一律跟随主画笔现值。 */
    private fun syncDerivedPaints() {
        scrolledTextPaint.set(textPaint)
        scrolledSecondaryTextPaint.set(secondaryTextPaint)
        ghostPaint.set(secondaryTextPaint)
        ghostPaint.alpha = 0x66
        scrolledGhostPaint.set(ghostPaint)
        stripPaint.set(secondaryTextPaint)
        stripPaint.textSize = secondaryTextPaint.textSize * 0.85f
        minScale = if (textPaint.textSize > 0f) (10f * density) / textPaint.textSize else 1f
        invalidate()
    }

    /**
     * 皮肤预编辑样式（审计 B 项）：在 applyTheme 之后调用，
     * 逐项覆盖令牌值（缺失项不动令牌值）；字号变化后派生画笔
     * 与最小缩放一并重算。高度不在此（宿主按 preeditHeight >
     * preeditStyle.heightDp > 30dp 的优先级写 pillHeightDp）。
     */
    fun applySkinStyle(style: PreeditStyleSpec?) {
        // A refresh first restores theme paints; reset geometry too so switching
        // to a skin without preedit overrides cannot retain the previous pill.
        pillPadDp = 10f
        pillCornerRadiusDp = 8f
        if (style == null) return
        // 近透明色（alpha<0x10）是「未指定」残值：覆盖药丸底会
        // 画成黑块（真机 dt15），逐项忽略、保留令牌配色。
        style.background?.takeIf { ((it ushr 24) and 0xFF) >= 0x10 }
            ?.let { bgPaint.color = it }
        style.textColor?.takeIf { ((it ushr 24) and 0xFF) >= 0x10 }
            ?.let { textPaint.color = it }
        style.secondaryTextColor?.takeIf { ((it ushr 24) and 0xFF) >= 0x10 }
            ?.let { secondaryTextPaint.color = it }
        style.fontSizeDp?.let {
            textPaint.textSize = it * density * fontScale
            // 副字号未单独指定时跟随主字号 -2dp（与 applyTheme 同口径）。
            if (style.secondaryFontSizeDp == null) {
                secondaryTextPaint.textSize = it * density * fontScale - 2f * density
            }
        }
        style.secondaryFontSizeDp?.let { secondaryTextPaint.textSize = it * density * fontScale }
        style.cornerRadiusDp?.let { pillCornerRadiusDp = it }
        pillPadDp = style.paddingDp ?: if (style.insets.left > 0f) style.insets.left else pillPadDp
        syncDerivedPaints()
    }

    private fun paintFor(item: EngineMessage.DynamicPreedit.DynamicPreeditItem): Paint =
        if (item.type == EngineMessage.DynamicPreedit.DynamicPreeditType.Normal) textPaint
        else secondaryTextPaint

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        measureCount++
        val items = preeditItems
        if (items.isEmpty()) {
            setMeasuredDimension(0, 0)
            return
        }
        val pillH = pillHeightDp * density

        var totalW = 0f
        for (item in items) {
            totalW += paintFor(item).measureText(item.text)
        }
        val ghost = inlineSuggestion
        val ghostW = if (ghost != null) ghostPaint.measureText(ghost) else 0f
        totalW += ghostW
        if (showCaret) totalW += textPaint.measureText(CARET_MARK)
        contentWidth = totalW + pad * 2

        // F02 音节条：宽度与组字内容取大者（条比组字宽时药丸随条加宽，
        // 上限仍是 maxWidth，超宽随内容同滚）；高度另加一行。
        if (syllables.isNotEmpty()) {
            val stripW = stripPaint.measureText(SyllableStrip.displayText(syllables)) + pad * 2
            if (stripW > contentWidth) contentWidth = stripW
        }

        if (contentWidth > maxWidth) {
            val fitScale = (maxWidth - pad * 2f) / totalW
            textScale = fitScale.coerceAtLeast(minScale).coerceAtMost(1f)
            scrolledTextPaint.textSize = textPaint.textSize * textScale
            scrolledSecondaryTextPaint.textSize = secondaryTextPaint.textSize * textScale
            scrolledGhostPaint.textSize = ghostPaint.textSize * textScale
            var scaledW = 0f
            for (item in items) {
                scaledW += scrolledPaintFor(item).measureText(item.text)
            }
            if (ghost != null) scaledW += scrolledGhostPaint.measureText(ghost)
            if (showCaret) scaledW += scrolledTextPaint.measureText(CARET_MARK)
            contentWidth = scaledW + pad * 2
        } else {
            textScale = 1f
            scrolledTextPaint.textSize = textPaint.textSize
            scrolledSecondaryTextPaint.textSize = secondaryTextPaint.textSize
            scrolledGhostPaint.textSize = ghostPaint.textSize
        }

        // 最终绘制宽度逐项算好存下：onDraw 此前对同一批 item 再逐个
        // measureText 一遍（onMeasure 已测过两遍），纯重复
        itemWidths = FloatArray(items.size) { i ->
            scrolledPaintFor(items[i]).measureText(items[i].text)
        }

        val displayW = (contentWidth.roundToInt()).coerceAtMost(maxWidth)
        setMeasuredDimension(displayW, (pillH + stripHeightPx).roundToInt())

        if (pendingScrollToEnd) {
            pendingScrollToEnd = false
            scrollX = (contentWidth - displayW).coerceAtLeast(0f)
        }
    }

    private fun scrolledPaintFor(item: EngineMessage.DynamicPreedit.DynamicPreeditItem): Paint =
        if (item.type == EngineMessage.DynamicPreedit.DynamicPreeditType.Normal) scrolledTextPaint
        else scrolledSecondaryTextPaint

    override fun onDraw(canvas: Canvas) {
        val items = preeditItems
        if (items.isEmpty()) return
        val r = pillCornerRadiusDp * density

        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, bgPaint)

        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        canvas.translate(-scrollX, 0f)

        // F02 音节条：顶行，副色小字，段间以单个空格分隔；随内容同滚。
        val stripH = stripHeightPx
        if (syllables.isNotEmpty()) {
            val stripText = SyllableStrip.displayText(syllables)
            val stripY = stripH / 2f - (stripPaint.descent() + stripPaint.ascent()) / 2f
            canvas.drawText(stripText, pad, stripY, stripPaint)
        }
        val pillH = height - stripH
        val textY = stripH + pillH / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        val widths = itemWidths
        var x = pad
        for ((i, item) in items.withIndex()) {
            val paint = scrolledPaintFor(item)
            canvas.drawText(item.text, x, textY, paint)
            // 宽度优先用 onMeasure 的缓存；尺寸对不上（数据刚变更）时回退实测
            x += if (widths != null && widths.size == items.size) widths[i]
            else paint.measureText(item.text)
        }
        // 脱字符（‸）：组字串末尾的插入位置标记
        if (showCaret) {
            canvas.drawText(CARET_MARK, x, textY, scrolledTextPaint)
            x += scrolledTextPaint.measureText(CARET_MARK)
        }
        // 行内联想：首选候选淡色缀后，仅预览
        val ghost = inlineSuggestion
        if (ghost != null) {
            canvas.drawText(ghost, x, textY, scrolledGhostPaint)
        }

        canvas.restore()
    }

    companion object {
        /** 外部皮肤脱字符（U+2038）。 */
        const val CARET_MARK = "\u2038"
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val maxScroll = (contentWidth - width).coerceAtLeast(0f)
        if (maxScroll <= 0f) {
            // 内容在手势中途缩短到不可滚动时提前返回：已 obtain 的 tracker
            // 必须先回收，此前直接 return 会让 obtain/recycle 不配对
            velocityTracker?.recycle()
            velocityTracker = null
            isDragging = false
            return false
        }

        velocityTracker?.addMovement(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                lastTouchX = event.x
                isDragging = false
                velocityTracker = VelocityTracker.obtain()
                velocityTracker?.addMovement(event)
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = lastTouchX - event.x
                if (!isDragging && abs(dx) > touchSlop) {
                    isDragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (isDragging) {
                    scrollX = (scrollX + dx).coerceIn(0f, maxScroll)
                    lastTouchX = event.x
                    invalidate()
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.let { tracker ->
                    tracker.computeCurrentVelocity(1000)
                    val vx = tracker.xVelocity
                    if (isDragging && abs(vx) > minFlingVelocity) {
                        scroller.fling(
                            scrollX.roundToInt(), 0,
                            (-vx).toInt(), 0,
                            0, maxScroll.roundToInt(),
                            0, 0
                        )
                        postInvalidateOnAnimation()
                    }
                }
                velocityTracker?.recycle()
                velocityTracker = null
                isDragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return isDragging || maxScroll > 0f
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollX = scroller.currX.toFloat().coerceIn(0f, (contentWidth - width).coerceAtLeast(0f))
            postInvalidateOnAnimation()
        }
    }
}
