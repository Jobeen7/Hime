package com.jobeen.hime.input.keyboard.impl

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.frontend.LayoutDocument
import com.jobeen.hime.skin.frontend.PopupProfile
import com.jobeen.hime.skin.frontend.ThemeOverrides
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** 前端布局键盘状态（宿主喂入）。 */
data class FrontendInputState(
    val composing: Boolean = false,
    val asciiMode: Boolean = false,
    val schemaName: String = "",
    val returnLabel: String = "换行",
)

/**
 * JSON 布局文档渲染键盘：sections(rows/grid) 递归测量绘制，
 * 键字段口径（ref/override/weight/keyType/colors/variants/
 * swipe/longPress/statusLabel）以包内默认布局与编辑说明为准。
 * 动作经回调交宿主同一 KeyboardAction 派发口。
 */
class FrontendLayoutKeyboard(
    context: Context,
    private val document: LayoutDocument,
    private val popup: PopupProfile?,
    private val dark: Boolean,
    private val onAction: (KeyboardAction) -> Unit,
    private val onSwitchType: (String) -> Unit,
) : View(context) {

    private val theme = ThemeOverrides.fromDocument(document, dark)
    private var layoutId: String = document.selectLayout(null, null)
    private var state = FrontendInputState()
    private var shiftOneshot = false
    private var shiftLocked = false

    private data class Placed(val key: JSONObject, val rect: RectF)
    private var placed: List<Placed> = emptyList()
    private var pressed: Placed? = null
    private var downX = 0f; private var downY = 0f; private var downTime = 0L
    private var longFired = false
    private var popupItems: List<String> = emptyList()
    private var popupAnchor: RectF? = null
    private val handler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    fun setState(s: FrontendInputState) { state = s; invalidate() }
    fun showLayout(id: String) {
        if (document.layouts.containsKey(id)) { layoutId = id; requestLayout(); invalidate() }
    }
    fun currentLayoutId(): String = layoutId

    private fun layoutObj(): JSONObject? = document.layouts[layoutId]

    /** 行高单位总数：rows 每行 height（缺省 1），grid 为 rows 数。 */
    private fun measurePlaced(w: Int, h: Int): List<Placed> {
        val lay = layoutObj() ?: return emptyList()
        val sections = lay.optJSONArray("sections") ?: return emptyList()
        val sidePad = lay.optDouble("sidePaddingDp", 3.0).toFloat() * density()
        val bottomPad = lay.optDouble("bottomPaddingDp", 4.0).toFloat() * density()
        val availW = w - sidePad * 2
        val availH = h - bottomPad
        // 先算总高单位
        var totalUnits = 0f
        for (si in 0 until sections.length()) {
            val sec = sections.optJSONObject(si) ?: continue
            totalUnits += when (sec.optString("type")) {
                "grid" -> sec.optInt("rows", 4).toFloat()
                else -> {
                    val rows = sec.optJSONArray("rows") ?: JSONArray()
                    var u = 0f
                    for (ri in 0 until rows.length()) u += rowHeight(rows.opt(ri))
                    u
                }
            }
        }
        if (totalUnits <= 0f) return emptyList()
        val unitH = availH / totalUnits
        val out = mutableListOf<Placed>()
        var y = 0f
        for (si in 0 until sections.length()) {
            val sec = sections.optJSONObject(si) ?: continue
            if (sec.optString("type") == "grid") {
                val cols = sec.optInt("columns", 5).coerceAtLeast(1)
                val rowsN = sec.optInt("rows", 4).coerceAtLeast(1)
                val cellW = availW / cols
                val keys = sec.optJSONArray("keys") ?: JSONArray()
                for (ki in 0 until keys.length()) {
                    val p = keys.optJSONObject(ki) ?: continue
                    val col = p.optInt("column", p.optInt("col", 0))
                    val row = p.optInt("row", 0)
                    val cs = p.optInt("columnSpan", p.optInt("colSpan", 1)).coerceAtLeast(1)
                    val rs = p.optInt("rowSpan", 1).coerceAtLeast(1)
                    if (col !in 0 until cols || row !in 0 until rowsN) continue
                    out += Placed(
                        document.resolveKey(p),
                        RectF(sidePad + col * cellW, y + row * unitH,
                            sidePad + (col + cs) * cellW, y + (row + rs) * unitH),
                    )
                }
                y += rowsN * unitH
            } else {
                val rows = sec.optJSONArray("rows") ?: JSONArray()
                for (ri in 0 until rows.length()) {
                    val rowObj = rows.opt(ri)
                    val keysArr: JSONArray
                    var widthFrac = 1f; var totalWeight: Float? = null
                    when (rowObj) {
                        is JSONArray -> keysArr = rowObj
                        is JSONObject -> {
                            keysArr = rowObj.optJSONArray("keys") ?: JSONArray()
                            widthFrac = rowObj.optDouble("width", 1.0).toFloat()
                            if (rowObj.has("totalWeight")) totalWeight = rowObj.optDouble("totalWeight").toFloat()
                        }
                        else -> continue
                    }
                    val rowW = availW * widthFrac
                    val rowX = sidePad + (availW - rowW) / 2f
                    val resolved = (0 until keysArr.length()).mapNotNull {
                        keysArr.optJSONObject(it)?.let { p -> document.resolveKey(p) }
                    }
                    val weights = resolved.map { weightOf(it) }
                    val fixed = weights.filterNotNull().sum()
                    val autoCount = weights.count { it == null }
                    val total = totalWeight ?: (fixed + autoCount)
                    val autoW = if (autoCount > 0) ((total - fixed) / autoCount).coerceAtLeast(0.1f) else 0f
                    var x = rowX
                    resolved.forEachIndexed { i, key ->
                        val kw = rowW * ((weights[i] ?: autoW) / total)
                        out += Placed(key, RectF(x, y, x + kw, y + rowHeight(rowObj) * unitH))
                        x += kw
                    }
                    y += rowHeight(rowObj) * unitH
                }
            }
        }
        return out
    }

    private fun rowHeight(rowObj: Any?): Float =
        (rowObj as? JSONObject)?.optDouble("height", 1.0)?.toFloat() ?: 1f

    private fun weightOf(key: JSONObject): Float? {
        val w = key.opt("weight") ?: return 1f
        if (w is String) return if (w == "auto") null else w.toFloatOrNull() ?: 1f
        return (w as? Number)?.toFloat() ?: 1f
    }

    private fun density(): Float = resources.displayMetrics.density

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val h = if (hMode == MeasureSpec.UNSPECIFIED) (240 * density()).toInt()
            else MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        placed = measurePlaced(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        placed = measurePlaced(w, h)
    }

    /** variants 条件求值：composing/ascii_mode（包内口径，末匹配胜）。 */
    private fun effectiveKey(key: JSONObject): JSONObject {
        val variants = key.optJSONArray("variants") ?: return key
        var out = key
        for (i in 0 until variants.length()) {
            val v = variants.optJSONObject(i) ?: continue
            val whenObj = v.optJSONObject("when") ?: continue
            val rime = whenObj.optJSONObject("rime") ?: whenObj
            var match = true
            if (rime.has("composing")) match = match && rime.optBoolean("composing") == state.composing
            if (rime.has("ascii_mode")) match = match && rime.optBoolean("ascii_mode") == state.asciiMode
            if (match) {
                val merged = JSONObject(out.toString())
                val it = v.keys()
                while (it.hasNext()) { val k = it.next(); if (k != "when") merged.put(k, v.opt(k)) }
                out = merged
            }
        }
        return out
    }

    private fun labelOf(key: JSONObject): String {
        val status = key.optString("statusLabel")
        if (status == "schema_name" && state.schemaName.isNotEmpty()) return state.schemaName
        val shifted = shiftOneshot || shiftLocked
        if (shifted) key.optString("shiftedLabel").takeIf { it.isNotEmpty() }?.let { return it }
        val label = key.optString("label")
        if (label.isNotEmpty()) {
            return if (shifted && label.length == 1 && label[0].isLetter()) label.uppercase() else label
        }
        val ref = key.optString("ref")
        if (ref == "rime.Return") return state.returnLabel
        if (ref == "rime.space") return state.schemaName.ifEmpty { "空格" }
        return ref.substringAfterLast('.')
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(theme.keyboardColor)
        if (placed.isEmpty() && width > 0) placed = measurePlaced(width, height)
        val gap = 3f * density()
        for (p in placed) {
            val key = effectiveKey(p.key)
            if (key.optString("ref") == "hime.Spacer") continue
            val keyType = key.optString("keyType", "LETTER")
            val colors = theme.colorsFor(keyType)
            val keyColors = key.optJSONObject("colors")
            val isPressed = pressed === p
            var bg = ThemeOverrides.parseColor(keyColors?.optString("background")) ?: colors.background
            if (isPressed) bg = ThemeOverrides.parseColor(keyColors?.optString("pressed")) ?: colors.pressed
            val fg = ThemeOverrides.parseColor(keyColors?.optString("text")) ?: colors.textColor
            val r = RectF(p.rect.left + gap, p.rect.top + gap, p.rect.right - gap, p.rect.bottom - gap)
            // 立体底边
            fill.color = ThemeOverrides.parseColor(keyColors?.optString("shadow"))
                ?: Color.argb(60, 0, 0, 0)
            canvas.drawRoundRect(RectF(r.left, r.top + 1.5f * density(), r.right, r.bottom + 1.5f * density()),
                8f * density(), 8f * density(), fill)
            fill.color = bg
            canvas.drawRoundRect(r, 8f * density(), 8f * density(), fill)
            val label = labelOf(key)
            val icon = key.optString("icon")
            textPaint.color = fg
            val textSizeSp = key.optDouble("textSize", 20.0).toFloat()
            textPaint.textSize = textSizeSp * resources.displayMetrics.scaledDensity
            val shown = when (icon) {
                "shift" -> if (shiftLocked) "⇪" else "⇧"
                "backspace" -> "⌫"
                "enter", "return" -> if (key.optString("ref") == "rime.Return") state.returnLabel else "↵"
                else -> label
            }
            if (shown.isNotEmpty()) {
                val ty = r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText(shown, r.centerX(), ty, textPaint)
            }
            // 上划提示
            val swipeUp = key.optJSONObject("swipe")?.optJSONObject("up")
            val hint = swipeUp?.optString("label")?.takeIf { it.isNotEmpty() }
                ?: swipeUp?.optString("ref")?.substringAfterLast('.')?.takeIf { it.length == 1 }
            if (hint != null && key.optString("keyType") == "LETTER") {
                hintPaint.color = ThemeOverrides.parseColor(keyColors?.optString("hint"))
                    ?: Color.argb(150, Color.red(fg), Color.green(fg), Color.blue(fg))
                hintPaint.textSize = 10f * resources.displayMetrics.scaledDensity
                canvas.drawText(hint, r.centerX(), r.top + 13f * density(), hintPaint)
            }
        }
        drawPopup(canvas)
    }

    private fun drawPopup(canvas: Canvas) {
        val anchor = popupAnchor ?: return
        if (popupItems.isEmpty()) return
        val cell = 44f * density()
        val w = cell * popupItems.size
        val left = (anchor.centerX() - w / 2f).coerceIn(0f, (width - w).coerceAtLeast(0f))
        val top = (anchor.top - cell - 6f * density()).coerceAtLeast(0f)
        fill.color = if (dark) Color.rgb(58, 58, 62) else Color.WHITE
        canvas.drawRoundRect(RectF(left, top, left + w, top + cell), 8f * density(), 8f * density(), fill)
        textPaint.color = if (dark) Color.WHITE else Color.BLACK
        textPaint.textSize = 18f * resources.displayMetrics.scaledDensity
        popupItems.forEachIndexed { i, s ->
            val cx = left + cell * i + cell / 2f
            val ty = top + cell / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(s, cx, ty, textPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; downTime = event.eventTime; longFired = false
                pressed = placed.firstOrNull { it.rect.contains(event.x, event.y) }
                invalidate()
                pressed?.let { p ->
                    val lp = effectiveKey(p.key).optJSONObject("longPress")
                    if (lp != null) {
                        val r = Runnable {
                            longFired = true
                            onLongPress(p, lp)
                        }
                        repeatRunnable = r
                        handler.postDelayed(r, 400)
                    }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > 24f * density() || abs(event.y - downY) > 24f * density()) {
                    repeatRunnable?.let { handler.removeCallbacks(it) }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                repeatRunnable?.let { handler.removeCallbacks(it) }
                val p = pressed; pressed = null
                if (popupItems.isNotEmpty()) {
                    // 弹窗选择：按 x 落点取项上屏
                    val cell = 44f * density()
                    val anchor = popupAnchor
                    if (anchor != null) {
                        val w = cell * popupItems.size
                        val left = (anchor.centerX() - w / 2f).coerceIn(0f, (width - w).coerceAtLeast(0f))
                        val idx = ((event.x - left) / cell).toInt()
                        popupItems.getOrNull(idx)?.let { onAction(KeyboardAction.CommitAction(it)) }
                    }
                    popupItems = emptyList(); popupAnchor = null; invalidate()
                    return true
                }
                if (p != null && !longFired) {
                    val dx = event.x - downX; val dy = event.y - downY
                    val thresh = 24f * density()
                    val dir = when {
                        abs(dx) < thresh && abs(dy) < thresh -> null
                        abs(dx) > abs(dy) -> if (dx > 0) "right" else "left"
                        else -> if (dy > 0) "down" else "up"
                    }
                    val key = effectiveKey(p.key)
                    if (dir != null) {
                        val swipe = key.optJSONObject("swipe")?.optJSONObject(dir)
                        if (swipe != null) dispatchGesture(swipe) else dispatchTap(key)
                    } else dispatchTap(key)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                repeatRunnable?.let { handler.removeCallbacks(it) }
                pressed = null; invalidate(); return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun onLongPress(p: Placed, lp: JSONObject) {
        val popupKey = lp.optString("popupKey")
        if (popupKey.isNotEmpty() && popup != null) {
            val items = popup.popupFor(popupKey, shiftOneshot || shiftLocked)
            if (items.isNotEmpty()) {
                popupItems = items; popupAnchor = p.rect; invalidate(); return
            }
        }
        if (lp.optBoolean("repeat")) {
            val action = lp.optJSONObject("action")
            val r = object : Runnable {
                override fun run() {
                    if (action != null) dispatchAction(action)
                    handler.postDelayed(this, 60)
                }
            }
            repeatRunnable = r; handler.post(r); return
        }
        lp.optJSONObject("action")?.let { dispatchAction(it) }
        lp.optJSONArray("actions")?.let { dispatchActions(it) }
    }

    private fun dispatchGesture(g: JSONObject) {
        g.optJSONObject("action")?.let { dispatchAction(it); return }
        g.optJSONArray("actions")?.let { dispatchActions(it); return }
        val ref = g.optString("ref")
        if (ref.isNotEmpty()) {
            val def = document.resolveKey(JSONObject().put("ref", ref))
            dispatchTap(def)
        }
    }

    private fun dispatchActions(arr: JSONArray) {
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { dispatchAction(it) }
    }

    private fun dispatchTap(key: JSONObject) {
        val ref = key.optString("ref")
        if (ref == "hime.Spacer") return
        if (key.optString("modifier") == "SHIFT" || ref == "hime.Shift") {
            when {
                shiftLocked -> { shiftLocked = false; shiftOneshot = false }
                shiftOneshot -> { shiftLocked = true; shiftOneshot = false }
                else -> shiftOneshot = true
            }
            onAction(KeyboardAction.CapsAction)
            invalidate(); return
        }
        val tap = key.opt("tap")
        when (tap) {
            is JSONObject -> dispatchAction(tap)
            is String -> document.keys[tap]?.let { dispatchTap(document.resolveKey(it)) }
            else -> if (ref.isNotEmpty()) dispatchRef(ref)
        }
        if (shiftOneshot && !shiftLocked) { shiftOneshot = false; invalidate() }
    }

    private fun dispatchRef(ref: String) {
        when {
            ref.startsWith("rime.") -> dispatchRimeKey(ref.removePrefix("rime."))
            ref == "hime.LayoutNumpad" -> showLayout("numpad")
            ref == "hime.LayoutDefault" -> showLayout("default")
            else -> document.keys[ref]?.let { dispatchTap(document.resolveKey(it)) }
        }
    }

    private fun dispatchRimeKey(name: String) {
        val shifted = shiftOneshot || shiftLocked
        when (name) {
            "BackSpace" -> onAction(KeyboardAction.BackspaceAction)
            "Return", "KP_Enter" -> onAction(KeyboardAction.ReturnAction())
            "space" -> onAction(KeyboardAction.SpaceAction)
            "comma" -> onAction(KeyboardAction.KeySequenceAction(","))
            "period" -> onAction(KeyboardAction.KeySequenceAction("."))
            "Left" -> onAction(KeyboardAction.CursorMoveAction(-1))
            "Right" -> onAction(KeyboardAction.CursorMoveAction(1))
            "Up", "Down" -> onAction(KeyboardAction.KeySequenceAction(name))
            else -> {
                val text = when {
                    name.startsWith("KP_") -> when (name) {
                        "KP_Add" -> "+"; "KP_Subtract" -> "-"; "KP_Multiply" -> "*"
                        "KP_Divide" -> "/"; "KP_Equal" -> "="; "KP_Decimal" -> "."
                        else -> name.removePrefix("KP_")
                    }
                    name.length == 1 && shifted && name[0].isLetter() -> name.uppercase()
                    else -> name
                }
                onAction(KeyboardAction.KeySequenceAction(text))
            }
        }
    }

    private fun dispatchAction(a: JSONObject) {
        val ref = a.optString("ref")
        if (ref.isNotEmpty()) { dispatchRef(ref); return }
        when (a.optString("type")) {
            "key" -> when (a.optString("key").uppercase()) {
                "BACKSPACE" -> onAction(KeyboardAction.BackspaceAction)
                "RETURN", "ENTER" -> onAction(KeyboardAction.ReturnAction())
                "SPACE" -> onAction(KeyboardAction.SpaceAction)
                else -> onAction(KeyboardAction.KeySequenceAction(a.optString("key")))
            }
            "text" -> onAction(KeyboardAction.CommitAction(a.optString("text")))
            "switch_layout", "switch_layout_once" -> {
                val target = a.optString("layout")
                if (document.layouts.containsKey(target)) showLayout(target)
                else onSwitchType(target)
            }
            "modifier" -> if (a.optString("modifier") == "SHIFT") {
                shiftOneshot = true; onAction(KeyboardAction.CapsAction); invalidate()
            }
            "app" -> dispatchApp(a.optString("command"), a.optString("argument"))
            else -> a.optString("macro").takeIf { it.isNotEmpty() }?.let { name ->
                document.raw.optJSONObject("definitions")?.optJSONObject("macros")
                    ?.optJSONArray(name)?.let { dispatchActions(it) }
            }
        }
    }

    private fun dispatchApp(command: String, argument: String) {
        when (command) {
            "copy" -> onAction(KeyboardAction.ClipboardAction(KeyboardAction.ClipboardAction.Kind.COPY))
            "paste" -> onAction(KeyboardAction.ClipboardAction(KeyboardAction.ClipboardAction.Kind.PASTE))
            "cut" -> onAction(KeyboardAction.ClipboardAction(KeyboardAction.ClipboardAction.Kind.CUT))
            "undo" -> onAction(KeyboardAction.UndoAction)
            "redo" -> onAction(KeyboardAction.RedoAction)
            "settings" -> onAction(KeyboardAction.SettingsAction)
            "voice_start" -> onAction(KeyboardAction.VoiceInputAction())
            "voice_stop" -> onAction(KeyboardAction.StopVoiceInputAction)
            "text_editor" -> onSwitchType("text_editor")
            "delete_selection" -> onAction(KeyboardAction.DeleteTextAction)
            else -> Unit // 未映射 app 命令静默忽略（偏差清单列明）
        }
    }
}
