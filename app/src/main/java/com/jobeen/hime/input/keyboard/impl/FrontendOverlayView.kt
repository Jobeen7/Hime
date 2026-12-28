package com.jobeen.hime.input.keyboard.impl

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.PathParser
import com.jobeen.hime.skin.frontend.AdjustState
import com.jobeen.hime.skin.frontend.BuiltinIcons
import com.jobeen.hime.skin.frontend.CandidateGridModel
import com.jobeen.hime.skin.frontend.IconArtwork
import com.jobeen.hime.skin.frontend.ThemeOverrides
import kotlin.math.abs

/** 内置/自定义图标绘制：pathData 按 viewport 缩放，tint 覆盖黑白填充。 */
object FrontendIconDraw {
    private val cache = mutableMapOf<String, Path?>()

    fun draw(canvas: Canvas, icon: BuiltinIcons.Icon, rect: RectF, tint: Int) {
        val size = minOf(rect.width(), rect.height()) * 0.72f
        val scale = size / icon.viewport
        val dx = rect.centerX() - icon.viewport * scale / 2f
        val dy = rect.centerY() - icon.viewport * scale / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (spec in icon.paths) {
            val path = cache.getOrPut(spec.pathData) {
                runCatching { PathParser.createPathFromPathData(spec.pathData) }.getOrNull()
            } ?: continue
            val p = Path(path)
            val m = Matrix(); m.setScale(scale, scale); m.postTranslate(dx, dy)
            p.transform(m)
            if (spec.fillColor != 0) {
                paint.style = Paint.Style.FILL
                paint.color = if (spec.fillColor == Color.BLACK || spec.fillColor == Color.WHITE)
                    tint else spec.fillColor
                canvas.drawPath(p, paint)
            }
            if (spec.strokeColor != 0) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (spec.strokeWidth * scale).coerceAtLeast(1f)
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                paint.color = if (spec.strokeColor == Color.BLACK || spec.strokeColor == Color.WHITE)
                    tint else spec.strokeColor
                canvas.drawPath(p, paint)
            }
        }
    }

    fun drawArtwork(canvas: Canvas, art: IconArtwork, rect: RectF, tint: Int) =
        draw(canvas, BuiltinIcons.Icon(art.viewport, art.paths), rect, tint)
}

private class OverlayHit(val rect: RectF, val action: () -> Unit)

/**
 * 前端覆盖层：符号/表情/颜文字板、候选展开网格、剪贴板、
 * 菜单、文本编辑、选择器（主题/布局/数据目录/语音引擎）、
 * 键盘/分体调节、AI 布局编辑对话。覆盖键盘区，不进设置页。
 */
class FrontendOverlayView(
    context: Context,
    private val theme: ThemeOverrides,
    private val dark: Boolean,
    private val onClose: () -> Unit,
) : FrameLayout(context) {

    private val board = BoardView()
    private val aiPanel: LinearLayout
    private val aiMessage: TextView
    private val aiInput: EditText
    private var aiSend: ((String, (String) -> Unit) -> Unit)? = null

    init {
        setBackgroundColor(theme.keyboardColor)
        addView(board, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        aiMessage = TextView(context).apply {
            setTextColor(theme.colorsFor("LETTER").textColor); textSize = 14f
            text = "描述要改的布局，AI 返回 operations 后应用到当前布局。"
        }
        aiInput = EditText(context).apply {
            hint = "例如：把空格键加宽"; setTextColor(theme.colorsFor("LETTER").textColor)
            setHintTextColor(theme.colorsFor("LETTER").hint ?: Color.GRAY)
        }
        val send = Button(context).apply {
            text = "发送"
            setOnClickListener {
                val q = aiInput.text.toString().trim()
                if (q.isEmpty()) return@setOnClickListener
                aiMessage.text = "处理中…"
                aiSend?.invoke(q) { reply -> post { aiMessage.text = reply } }
            }
        }
        val close = Button(context).apply { text = "关闭"; setOnClickListener { onClose() } }
        aiPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
            addView(ScrollView(context).apply { addView(aiMessage) },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            addView(aiInput)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END
                addView(close); addView(send)
            })
            visibility = GONE
        }
        addView(aiPanel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun showBoard(title: String, groups: List<Pair<String, List<String>>>,
                  columns: Int, onItem: (String) -> Unit) {
        aiPanel.visibility = GONE; board.visibility = VISIBLE
        board.showBoard(title, groups, columns, onItem)
    }

    fun showPicker(title: String, options: List<String>, selected: String?,
                   onPick: (String) -> Unit) {
        aiPanel.visibility = GONE; board.visibility = VISIBLE
        board.showPicker(title, options, selected, onPick)
    }

    fun showAdjust(heightPercent: Float, splitRatio: Float,
                   onChange: (Float, Float) -> Unit) {
        aiPanel.visibility = GONE; board.visibility = VISIBLE
        board.showAdjust(heightPercent, splitRatio, onChange)
    }

    fun showAiEditor(onSend: (String, (String) -> Unit) -> Unit) {
        aiSend = onSend
        board.visibility = GONE; aiPanel.visibility = VISIBLE
    }

    private inner class BoardView : View(this@FrontendOverlayView.context) {
        private var title = ""
        private var groups: List<Pair<String, List<String>>> = emptyList()
        private var groupIndex = 0
        private var columns = 8
        private var onItem: (String) -> Unit = {}
        private var pickerOptions: List<String>? = null
        private var pickerSelected: String? = null
        private var onPick: (String) -> Unit = {}
        private var adjust: Pair<Float, Float>? = null
        private var onAdjust: (Float, Float) -> Unit = { _, _ -> }
        private var scrollY = 0f
        private var downY = 0f; private var dragged = false

        private var hits: List<OverlayHit> = emptyList()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
        }

        fun showBoard(t: String, g: List<Pair<String, List<String>>>, cols: Int,
                      item: (String) -> Unit) {
            title = t; groups = g; groupIndex = 0; columns = cols; onItem = item
            pickerOptions = null; adjust = null; scrollY = 0f; invalidate()
        }

        fun showPicker(t: String, options: List<String>, selected: String?,
                       pick: (String) -> Unit) {
            title = t; pickerOptions = options; pickerSelected = selected; onPick = pick
            groups = emptyList(); adjust = null; scrollY = 0f; invalidate()
        }

        fun showAdjust(h: Float, s: Float, change: (Float, Float) -> Unit) {
            title = "键盘调节"; adjust = h to s; onAdjust = change
            pickerOptions = null; groups = emptyList(); invalidate()
        }

        private fun density() = resources.displayMetrics.density
        private fun fg() = theme.colorsFor("LETTER").textColor
        private fun chipBg() = theme.colorsFor("LETTER").background
        private fun accent() = theme.accentColor ?: theme.colorsFor("ACTION").background

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(theme.keyboardColor)
            hits = mutableListOf()
            val d = density()
            // 标题栏 + 关闭
            textPaint.textSize = 15f * resources.displayMetrics.scaledDensity
            textPaint.color = fg(); textPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(title, 16f * d, 28f * d, textPaint)
            textPaint.textAlign = Paint.Align.CENTER
            val closeRect = RectF(width - 52f * d, 4f * d, width - 8f * d, 40f * d)
            (hits as MutableList) += OverlayHit(closeRect) { onClose() }
            textPaint.textSize = 18f * resources.displayMetrics.scaledDensity
            canvas.drawText("✕", closeRect.centerX(),
                closeRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
            val top = 44f * d
            when {
                adjust != null -> drawAdjust(canvas, top)
                pickerOptions != null -> drawPicker(canvas, top)
                else -> drawBoard(canvas, top)
            }
        }

        private fun drawBoard(canvas: Canvas, top: Float) {
            val d = density()
            var y = top
            if (groups.size > 1) {
                val tabW = width.toFloat() / groups.size.coerceAtMost(6)
                groups.take(6).forEachIndexed { i, (name, _) ->
                    val rect = RectF(i * tabW, y, (i + 1) * tabW, y + 36f * d)
                    (hits as MutableList) += OverlayHit(rect) { groupIndex = i; scrollY = 0f; invalidate() }
                    if (i == groupIndex) {
                        fill.color = theme.candidateHighlightColor ?: accent()
                        canvas.drawRoundRect(rect, 10f * d, 10f * d, fill)
                    }
                    textPaint.textSize = 13f * resources.displayMetrics.scaledDensity
                    textPaint.color = fg()
                    canvas.drawText(name.take(6), rect.centerX(),
                        rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
                }
                y += 40f * d
            }
            val items = groups.getOrNull(groupIndex)?.second ?: return
            val cols = CandidateGridModel.columnsForWidth(
                width, (width / columns.coerceAtLeast(1)).coerceAtLeast(1))
            val cellW = width.toFloat() / cols
            val cellH = 48f * d
            items.forEachIndexed { i, item ->
                val col = i % cols; val row = i / cols
                val rect = RectF(col * cellW + 3f * d, y + row * cellH - scrollY + 3f * d,
                    (col + 1) * cellW - 3f * d, y + (row + 1) * cellH - scrollY - 3f * d)
                if (rect.bottom < y || rect.top > height) return@forEachIndexed
                (hits as MutableList) += OverlayHit(rect) { onItem(item) }
                fill.color = chipBg()
                canvas.drawRoundRect(rect, 10f * d, 10f * d, fill)
                textPaint.color = fg()
                textPaint.textSize = (if (item.length > 4) 13f else 18f) *
                    resources.displayMetrics.scaledDensity
                val shown = if (item.length > 10) item.take(10) + "…" else item
                canvas.drawText(shown, rect.centerX(),
                    rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
            }
        }

        private fun drawPicker(canvas: Canvas, top: Float) {
            val d = density()
            val options = pickerOptions ?: return
            val rowH = 52f * d
            options.forEachIndexed { i, option ->
                val rect = RectF(12f * d, top + i * rowH - scrollY + 4f * d,
                    width - 12f * d, top + (i + 1) * rowH - scrollY - 4f * d)
                if (rect.bottom < top || rect.top > height) return@forEachIndexed
                (hits as MutableList) += OverlayHit(rect) { onPick(option) }
                fill.color = if (option == pickerSelected)
                    theme.candidateHighlightColor ?: accent() else chipBg()
                canvas.drawRoundRect(rect, 12f * d, 12f * d, fill)
                textPaint.color = if (option == pickerSelected)
                    theme.candidateHighlightTextColor ?: fg() else fg()
                textPaint.textSize = 16f * resources.displayMetrics.scaledDensity
                textPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(option, rect.left + 16f * d,
                    rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
                textPaint.textAlign = Paint.Align.CENTER
            }
        }

        private fun drawAdjust(canvas: Canvas, top: Float) {
            val d = density()
            val (h, s) = adjust ?: return
            fun slider(label: String, value: Float, min: Float, max: Float,
                       y: Float, apply: (Float) -> Unit) {
                textPaint.color = fg(); textPaint.textAlign = Paint.Align.LEFT
                textPaint.textSize = 15f * resources.displayMetrics.scaledDensity
                canvas.drawText("$label ${(value * 100).toInt()}%", 16f * d, y, textPaint)
                textPaint.textAlign = Paint.Align.CENTER
                val track = RectF(16f * d, y + 14f * d, width - 16f * d, y + 34f * d)
                fill.color = chipBg(); canvas.drawRoundRect(track, 10f * d, 10f * d, fill)
                val frac = (value - min) / (max - min)
                fill.color = accent()
                canvas.drawRoundRect(
                    RectF(track.left, track.top, track.left + track.width() * frac,
                        track.bottom), 10f * d, 10f * d, fill)
                (hits as MutableList) += OverlayHit(
                    RectF(track.left, track.top - 10f * d, track.right, track.bottom + 10f * d),
                ) { /* 位置由触摸处理 */ }
                sliderApplies[track] = { x ->
                    val f = ((x - track.left) / track.width()).coerceIn(0f, 1f)
                    apply(min + f * (max - min))
                }
            }
            slider("键盘高度", h, 0.1f, 0.9f, top + 30f * d) { v ->
                val nv = AdjustState.clampHeightPercent(v)
                adjust = nv to (adjust?.second ?: s); onAdjust(nv, adjust!!.second); invalidate()
            }
            slider("分体比例", s, 0.2f, 0.8f, top + 110f * d) { v ->
                val nv = AdjustState.clampSplitRatio(v)
                adjust = (adjust?.first ?: h) to nv; onAdjust(adjust!!.first, nv); invalidate()
            }
        }

        private val sliderApplies = mutableMapOf<RectF, (Float) -> Unit>()

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = event.y; dragged = false; return true }
                MotionEvent.ACTION_MOVE -> {
                    if (adjust != null) {
                        sliderApplies.entries.firstOrNull {
                            event.y in (it.key.top - 12f * density())..(it.key.bottom + 12f * density())
                        }?.value?.invoke(event.x)
                        return true
                    }
                    val dy = downY - event.y
                    if (abs(dy) > 6f * density()) {
                        dragged = true
                        scrollY = (scrollY + dy).coerceAtLeast(0f)
                        downY = event.y; invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (adjust != null) {
                        sliderApplies.entries.firstOrNull {
                            event.y in (it.key.top - 12f * density())..(it.key.bottom + 12f * density())
                        }?.value?.invoke(event.x)
                        return true
                    }
                    if (!dragged) {
                        hits.firstOrNull { it.rect.contains(event.x, event.y) }
                            ?.action?.invoke()
                    }
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
