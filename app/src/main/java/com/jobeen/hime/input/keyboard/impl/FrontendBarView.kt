package com.jobeen.hime.input.keyboard.impl

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.jobeen.hime.skin.frontend.BuiltinIcons
import com.jobeen.hime.skin.frontend.IconArtwork
import com.jobeen.hime.skin.frontend.ThemeOverrides
import com.jobeen.hime.skin.frontend.ToolbarConfig
import kotlin.math.abs

/** 前端候选项（宿主喂入，避免条视图依赖引擎类型）。 */
data class FrontendCandidate(
    val text: String,
    val comment: String = "",
    val label: String = "",
)

/**
 * 前端工具栏/候选栏：按工具栏配置（main/expanded/containers）
 * 与候选样式（CandidateStyle）渲染。空闲显示工具栏，组字
 * 显示候选 chips；展开态显示 expanded 行，容器按钮显示
 * 容器 contents 行。颜色取主题覆盖的候选/工具字段。
 */
class FrontendBarView(
    context: Context,
    private val config: ToolbarConfig,
    private val theme: ThemeOverrides,
    private val dark: Boolean,
    private val onToolbarButton: (String) -> Unit,
    private val onCandidate: (Int) -> Unit,
    private val onExpandCandidates: () -> Unit,
    private val onPageCandidates: (Boolean) -> Unit,
) : View(context) {

    private var candidates: List<FrontendCandidate> = emptyList()
    private var highlighted: Int = 0
    private var hasMore: Boolean = false
    private var preedit: String = ""
    private var expanded: Boolean = false
    private var containerId: String? = null
    private var scrollX: Float = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragged = false

    private data class Hit(val rect: RectF, val action: () -> Unit)
    private var hits: List<Hit> = emptyList()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    fun setCandidates(
        list: List<FrontendCandidate>,
        highlightedIndex: Int,
        more: Boolean,
        preeditText: String,
    ) {
        if (list.isEmpty() && candidates.isNotEmpty()) scrollX = 0f
        candidates = list; highlighted = highlightedIndex
        hasMore = more; preedit = preeditText
        invalidate()
    }

    fun setExpanded(value: Boolean, container: String? = null) {
        expanded = value; containerId = container; invalidate()
    }

    fun isExpanded(): Boolean = expanded || containerId != null

    private fun density(): Float = resources.displayMetrics.density
    private fun sp(v: Float): Float = v * resources.displayMetrics.scaledDensity

    private fun barColor(): Int = theme.candidateBarColor ?: theme.keyboardColor
    private fun toolColor(): Int = theme.toolTextColor
        ?: theme.colorsFor("LETTER").textColor
    private fun candText(): Int = theme.candidateTextColor
        ?: theme.colorsFor("LETTER").textColor
    private fun candComment(): Int = theme.candidateCommentColor
        ?: Color.argb(160, Color.red(candText()), Color.green(candText()), Color.blue(candText()))

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(barColor())
        hits = mutableListOf()
        if (candidates.isNotEmpty()) drawCandidates(canvas) else drawToolbar(canvas)
    }

    private fun drawToolbar(canvas: Canvas) {
        val ids = when {
            containerId != null ->
                config.containers[containerId]?.contents ?: config.expanded
            expanded -> config.expanded
            else -> config.main
        }
        val all = ids + if (expanded || containerId != null) listOf("__collapse") else emptyList()
        if (all.isEmpty()) return
        val cellW = width.toFloat() / all.size
        textPaint.textSize = sp(13f)
        all.forEachIndexed { i, id ->
            val rect = RectF(i * cellW, 0f, (i + 1) * cellW, height.toFloat())
            (hits as MutableList) += Hit(rect) {
                if (id == "__collapse") setExpanded(false) else onToolbarButton(id)
            }
            textPaint.color = toolColor()
            // 工具栏图标：自定义按钮 icon（名/svg:/xml:）优先，其次包内内置图标，最后文字
            val customIcon = config.buttons[id]?.icon?.takeIf { it.isNotEmpty() }
            val artwork = customIcon?.let { IconArtwork.parse(it) }
            val builtin = BuiltinIcons.forId(customIcon ?: id)
                ?: if (id == "one_hand") BuiltinIcons.forId("split_keyboard") else null
            when {
                artwork != null -> FrontendIconDraw.drawArtwork(canvas, artwork, rect, toolColor())
                builtin != null && config.buttons[id]?.label.isNullOrEmpty() ->
                    FrontendIconDraw.draw(canvas, builtin, rect, toolColor())
                else -> {
                    val label = labelFor(id)
                    val ty = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                    canvas.drawText(label, rect.centerX(), ty, textPaint)
                }
            }
        }
    }

    private fun labelFor(id: String): String {
        config.buttons[id]?.let { b ->
            if (b.label.isNotEmpty()) return b.label
            if (b.text.isNotEmpty()) return b.text
        }
        return when (id) {
            "schema" -> "方案"
            "deploy" -> "部署"
            "settings" -> "⚙"
            "clipboard" -> "剪贴板"
            "text_services" -> "文本"
            "keyboard_tools" -> "工具"
            "rime_switches" -> "开关"
            "hide_keyboard" -> "⌄"
            "theme" -> "主题"
            "size" -> "大小"
            "one_hand" -> "单手"
            "split_keyboard" -> "分体"
            "__collapse" -> "⌃"
            else -> id
        }
    }

    private fun drawCandidates(canvas: Canvas) {
        val style = theme.candidateStyle
        val padH = style.horizontalPaddingDp * density()
        val padV = style.verticalPaddingDp * density()
        val gap = style.chipGapDp * density()
        val radius = style.cornerRadiusDp * density()
        val expandW = 36f * density()
        var x = padH - scrollX
        val chipTop = padV
        val chipBottom = height - padV
        if (preedit.isNotEmpty()) {
            textPaint.textSize = sp(style.commentTextSizeSp + 2f)
            textPaint.color = theme.preeditTextColor ?: candComment()
            val w = textPaint.measureText(preedit) + padH
            val ty = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
            textPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(preedit, x, ty, textPaint)
            textPaint.textAlign = Paint.Align.CENTER
            x += w + gap
        }
        candidates.forEachIndexed { index, cand ->
            textPaint.textSize = sp(style.textSizeSp)
            val textW = textPaint.measureText(cand.text)
            val label = cand.label.ifEmpty { (index + 1).toString() }
            textPaint.textSize = sp(style.commentTextSizeSp)
            val commentW = if (cand.comment.isNotEmpty())
                textPaint.measureText(cand.comment) + 4f * density() else 0f
            val labelW = textPaint.measureText(label) + 4f * density()
            val chipW = padH + labelW + textW + commentW + padH / 2f
            val rect = RectF(x, chipTop, x + chipW, chipBottom)
            if (rect.right > 0 && rect.left < width - expandW) {
                (hits as MutableList) += Hit(
                    RectF(rect.left, 0f, rect.right, height.toFloat()),
                ) { onCandidate(index) }
                val isHi = index == highlighted
                val bg = when {
                    isHi -> theme.candidateHighlightColor ?: theme.accentColor
                        ?: theme.colorsFor("ACTION").background
                    else -> theme.candidateBackgroundColor
                }
                if (bg != null) {
                    fill.color = bg
                    canvas.drawRoundRect(rect, radius, radius, fill)
                }
                var cx = rect.left + padH / 2f
                textPaint.textSize = sp(style.commentTextSizeSp)
                textPaint.color = if (isHi) {
                    theme.candidateHighlightLabelColor ?: Color.WHITE
                } else {
                    theme.candidateLabelColor ?: candComment()
                }
                var ty = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText(label, cx + labelW / 2f, ty, textPaint)
                cx += labelW
                textPaint.textSize = sp(style.textSizeSp)
                textPaint.color = if (isHi) {
                    theme.candidateHighlightTextColor ?: Color.WHITE
                } else {
                    candText()
                }
                ty = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText(cand.text, cx + textW / 2f, ty, textPaint)
                cx += textW
                if (cand.comment.isNotEmpty()) {
                    textPaint.textSize = sp(style.commentTextSizeSp)
                    textPaint.color = if (isHi) {
                        theme.candidateHighlightCommentColor ?: Color.WHITE
                    } else {
                        candComment()
                    }
                    ty = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
                    canvas.drawText(cand.comment, cx + commentW / 2f, ty, textPaint)
                }
            }
            x += chipW + gap
        }
        // 展开按钮（候选网格）固定右端
        val er = RectF(width - expandW, 0f, width.toFloat(), height.toFloat())
        fill.color = barColor()
        canvas.drawRect(er, fill)
        (hits as MutableList) += Hit(er) { onExpandCandidates() }
        textPaint.textSize = sp(16f)
        textPaint.color = toolColor()
        val ty = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(if (hasMore) "⌄" else "⌄", er.centerX(), ty, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; dragged = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (candidates.isNotEmpty() && abs(event.x - downX) > 8f * density()) {
                    dragged = true
                    scrollX = (scrollX - (event.x - downX)).coerceAtLeast(0f)
                    downX = event.x
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!dragged) {
                    hits.firstOrNull { it.rect.contains(event.x, event.y) }
                        ?.action?.invoke()
                } else if (candidates.isNotEmpty() && scrollX == 0f &&
                    event.x - downX > 60f * density()
                ) {
                    onPageCandidates(true)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
