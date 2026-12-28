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
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.frontend.AppCommands
import com.jobeen.hime.skin.frontend.BuiltinIcons
import com.jobeen.hime.skin.frontend.IconArtwork
import com.jobeen.hime.skin.frontend.KeyImageSpec
import com.jobeen.hime.skin.frontend.SoundEffectKind
import java.io.File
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
    val schemaId: String = "",
    val returnLabel: String = "换行",
    val options: Map<String, Boolean> = emptyMap(),
    val disabled: Boolean = false,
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
    private val onAppCommand: (String, String) -> Unit = { _, _ -> },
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
    private var popupFocus: Int = -1
    private var popupRects: List<RectF> = emptyList()
    private var holdFired = false
    private var dragAccum = 0f
    private var dragKey: Placed? = null
    private var lastTapKey: Placed? = null
    private var lastTapTime = 0L
    private var pendingReturn: Pair<String, Set<String>>? = null
    private var composingAtSwitch = false
    private val handler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    fun setState(s: FrontendInputState) {
        val wasComposing = state.composing
        state = s
        if (wasComposing && !s.composing) noteCompositionEnd()
        if (s.composing) composingAtSwitch = true
        invalidate()
    }
    fun showLayout(id: String) {
        if (document.layouts.containsKey(id)) { layoutId = id; requestLayout(); invalidate() }
    }

    /** 方案选布局：schema id → schema 名 → default（包内口径）。 */
    fun selectForSchema(schemaId: String?, schemaName: String?) {
        val id = document.selectLayout(schemaId, schemaName)
        if (id != layoutId && document.layouts.containsKey(id)) showLayout(id)
    }

    private fun noteInput() {
        val pending = pendingReturn ?: return
        if ("next_input" in pending.second) {
            pendingReturn = null; showLayout(pending.first)
        }
    }

    private fun noteCompositionEnd() {
        val pending = pendingReturn ?: return
        if ("composition_end" in pending.second && composingAtSwitch) {
            pendingReturn = null; showLayout(pending.first)
        }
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

    /** variants 条件求值（包内口径：末匹配胜，remove 掩码）。 */
    private fun conditionMatches(cond: JSONObject): Boolean {
        cond.optJSONArray("all_of")?.let { a ->
            for (i in 0 until a.length()) {
                val c = a.optJSONObject(i) ?: continue
                if (!conditionMatches(c)) return false
            }
        }
        cond.optJSONArray("any_of")?.let { a ->
            var any = false
            for (i in 0 until a.length()) {
                val c = a.optJSONObject(i) ?: continue
                if (conditionMatches(c)) { any = true; break }
            }
            if (!any) return false
        }
        cond.optJSONArray("none_of")?.let { a ->
            for (i in 0 until a.length()) {
                val c = a.optJSONObject(i) ?: continue
                if (conditionMatches(c)) return false
            }
        }
        val rime = cond.optJSONObject("rime") ?: cond
        if (rime.has("composing") && rime.optBoolean("composing") != state.composing) return false
        if (rime.has("ascii_mode") && rime.optBoolean("ascii_mode") != state.asciiMode) return false
        if (rime.has("disabled") && rime.optBoolean("disabled") != state.disabled) return false
        val optName = rime.optString("option")
        if (optName.isNotEmpty()) {
            val want = if (rime.has("value")) rime.optBoolean("value") else true
            if ((state.options[optName] ?: false) != want) return false
        }
        rime.optJSONObject("options")?.let { o ->
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                if ((state.options[k] ?: false) != o.optBoolean(k)) return false
            }
        }
        return true
    }

    private fun effectiveKey(key: JSONObject): JSONObject {
        val variants = key.optJSONArray("variants") ?: return key
        var out = key
        for (i in 0 until variants.length()) {
            val v = variants.optJSONObject(i) ?: continue
            if (v.optBoolean("remove")) continue
            val whenObj = v.optJSONObject("when") ?: continue
            if (conditionMatches(whenObj)) {
                val merged = JSONObject(out.toString())
                val it = v.keys()
                while (it.hasNext()) { val k = it.next(); if (k != "when") merged.put(k, v.opt(k)) }
                out = merged
            }
        }
        return out
    }

    private fun labelOf(key: JSONObject): String {
        val status = key.optString("statusLabel").ifEmpty {
            key.optJSONObject("statusLabel")?.optString("source") ?: ""
        }
        if (status == "schema_name" && state.schemaName.isNotEmpty()) return state.schemaName
        if (status.startsWith("switch:")) {
            val name = status.removePrefix("switch:")
            return if (state.options[name] == true) name else name
        }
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
            val isModifier = key.optString("modifier") == "SHIFT" ||
                key.optString("ref") == "hime.Shift"
            // 颜色优先级：theme < keyType < key colors <
            // modifierActive < modifierLocked < pressed（包内口径）
            val states = keyColors?.optJSONObject("states")
            fun stateColor(stateName: String, role: String): Int? =
                ThemeOverrides.parseColor(
                    states?.optJSONObject(stateName)?.optString(role),
                )
            var bg = ThemeOverrides.parseColor(keyColors?.optString("background"))
                ?: theme.keyBackgroundColor ?: colors.background
            var fg = ThemeOverrides.parseColor(keyColors?.optString("text"))
                ?: theme.keyTextColor ?: colors.textColor
            if (isModifier && shiftOneshot && !shiftLocked) {
                bg = stateColor("modifierActive", "background") ?: bg
                fg = stateColor("modifierActive", "text") ?: fg
            }
            if (isModifier && shiftLocked) {
                bg = stateColor("modifierLocked", "background") ?: bg
                fg = stateColor("modifierLocked", "text") ?: fg
            }
            if (isPressed) {
                bg = stateColor("pressed", "background")
                    ?: ThemeOverrides.parseColor(keyColors?.optString("pressed"))
                    ?: theme.keyPressedColor ?: colors.pressed
                fg = stateColor("pressed", "text") ?: fg
            }
            val r = RectF(p.rect.left + gap, p.rect.top + gap, p.rect.right - gap, p.rect.bottom - gap)
            val corner = 8f * density()
            val hideShadow = (isPressed || (isModifier && shiftLocked)) &&
                stateColor(if (isPressed) "pressed" else "modifierLocked", "shadow") == null
            if (!hideShadow) {
                fill.color = ThemeOverrides.parseColor(keyColors?.optString("shadow"))
                    ?: colors.shadow ?: theme.keyShadowColor
                    ?: Color.argb(60, 0, 0, 0)
                canvas.drawRoundRect(
                    RectF(r.left, r.top + 1.5f * density(), r.right, r.bottom + 1.5f * density()),
                    corner, corner, fill,
                )
            }
            fill.color = bg
            canvas.drawRoundRect(r, corner, corner, fill)
            // key 图片色：backgroundImage/pressedImage（色/文件/svg-xml 图稿）
            val imageSpec = KeyImageSpec.parse(
                if (isPressed) colors.pressedImage ?: key.optString("pressedImage")
                    .takeIf { it.isNotEmpty() }
                else colors.backgroundImage ?: key.optString("backgroundImage")
                    .takeIf { it.isNotEmpty() },
            )
            if (imageSpec != null) drawKeyImage(canvas, imageSpec, r, corner, fg)
            val border = ThemeOverrides.parseColor(keyColors?.optString("border"))
                ?: colors.border ?: theme.keyBorderColor
            if (border != null && theme.keyBorderEnabled != false) {
                fill.style = Paint.Style.STROKE
                fill.strokeWidth = 1f * density()
                fill.color = border
                canvas.drawRoundRect(r, corner, corner, fill)
                fill.style = Paint.Style.FILL
            }
            var label = labelOf(key)
            var icon = key.optString("icon")
            // modifierStates：off/oneshot/locked 只改图标/标签
            if (isModifier) {
                val msName = when {
                    shiftLocked -> "locked"; shiftOneshot -> "oneshot"; else -> "off"
                }
                key.optJSONObject("modifierStates")?.optJSONObject(msName)?.let { ms ->
                    if (ms.has("icon")) icon = ms.optString("icon")
                    if (ms.has("label")) label = ms.optString("label")
                }
            }
            textPaint.color = fg
            val textSizeSp = key.optDouble("textSize", 20.0).toFloat()
            textPaint.textSize = textSizeSp * resources.displayMetrics.scaledDensity
            // 图标优先于标签：svg:/xml: 图稿、definitions.icons、包内内置图标
            val iconName = if (icon == "shift" && shiftLocked) "shift_lock" else icon
            val artwork = IconArtwork.parse(icon)
                ?: document.definitions.icons[icon]?.let { IconArtwork.parse(it) }
            val builtin = BuiltinIcons.forId(iconName)
            when {
                artwork != null -> FrontendIconDraw.drawArtwork(canvas, artwork, r, fg)
                builtin != null && !(icon in listOf("enter", "return") &&
                    key.optString("ref") == "rime.Return" && state.returnLabel.length > 2) ->
                    FrontendIconDraw.draw(canvas, builtin, r, fg)
                label.isNotEmpty() -> {
                    val ty = r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                    canvas.drawText(label, r.centerX(), ty, textPaint)
                }
            }
            // 四向滑动提示（hint 角色色，hintTextSize 可分向）
            val swipe = key.optJSONObject("swipe")
            if (swipe != null) {
                val hintSizes = key.opt("hintTextSize")
                fun hintSize(dir: String): Float = when (hintSizes) {
                    is JSONObject -> hintSizes.optDouble(dir, 10.0).toFloat()
                    is Number -> hintSizes.toFloat()
                    else -> 10f
                }
                fun hintColor(dir: String): Int {
                    val role = when (dir) {
                        "up" -> "hintTop"; "down" -> "hintBottom"
                        "left" -> "hintLeft"; else -> "hintRight"
                    }
                    val typeHint = when (dir) {
                        "up" -> colors.hintTop; "down" -> colors.hintBottom
                        "left" -> colors.hintLeft; else -> colors.hintRight
                    }
                    return ThemeOverrides.parseColor(keyColors?.optString(role))
                        ?: ThemeOverrides.parseColor(keyColors?.optString("hint"))
                        ?: typeHint ?: colors.hint ?: theme.keyHintTextColor
                        ?: Color.argb(150, Color.red(fg), Color.green(fg), Color.blue(fg))
                }
                for (dir in listOf("up", "down", "left", "right")) {
                    val g = swipe.optJSONObject(dir) ?: continue
                    if (g.has("popup") && !g.optBoolean("popup", true)) continue
                    val hint = g.optString("label").takeIf { it.isNotEmpty() }
                        ?: g.optString("ref").substringAfterLast('.')
                            .takeIf { it.length == 1 }
                        ?: continue
                    hintPaint.color = hintColor(dir)
                    hintPaint.textSize = hintSize(dir) * resources.displayMetrics.scaledDensity
                    val hx = when (dir) {
                        "left" -> r.left + 10f * density()
                        "right" -> r.right - 10f * density()
                        else -> r.centerX()
                    }
                    val hy = when (dir) {
                        "up" -> r.top + 13f * density()
                        "down" -> r.bottom - 4f * density()
                        else -> r.centerY() - (hintPaint.descent() + hintPaint.ascent()) / 2f
                    }
                    canvas.drawText(hint, hx, hy, hintPaint)
                }
            }
        }
        drawPopup(canvas)
    }

    private fun drawPopup(canvas: Canvas) {
        val anchor = popupAnchor ?: return
        if (popupItems.isEmpty()) return
        val style = theme.popupMenuStyle
        val cell = style.minCellSizeDp * density()
        val outer = style.outerPaddingDp * density()
        val padH = style.horizontalPaddingDp * density()
        val padV = style.verticalPaddingDp * density()
        val maxCols = ((width - outer * 2) / cell).toInt().coerceAtLeast(1)
        val cols = minOf(popupItems.size, maxCols)
        val rows = (popupItems.size + cols - 1) / cols
        val w = cols * cell + outer * 2
        val h = rows * cell + outer * 2
        val left = (anchor.centerX() - w / 2f).coerceIn(0f, (width - w).coerceAtLeast(0f))
        val top = (anchor.top - h - 6f * density()).coerceAtLeast(0f)
        fill.color = theme.popupBackgroundColor
            ?: if (dark) Color.rgb(58, 58, 62) else Color.WHITE
        val radius = style.itemCornerRadiusDp * density() / 2f
        canvas.drawRoundRect(RectF(left, top, left + w, top + h), radius, radius, fill)
        popupRects = popupItems.mapIndexed { i, _ ->
            val col = i % cols; val row = i / cols
            RectF(
                left + outer + col * cell + padH,
                top + outer + row * cell + padV,
                left + outer + (col + 1) * cell - padH,
                top + outer + (row + 1) * cell - padV,
            )
        }
        popupItems.forEachIndexed { i, s ->
            val rect = popupRects[i]
            val focused = i == popupFocus
            if (focused) {
                fill.color = theme.candidateHighlightColor ?: theme.accentColor
                    ?: Color.argb(40, 0, 122, 255)
                canvas.drawRoundRect(rect, radius, radius, fill)
            }
            textPaint.color = theme.popupTextColor
                ?: if (dark) Color.WHITE else Color.BLACK
            val base = 18f * resources.displayMetrics.scaledDensity
            textPaint.textSize = if (focused) base * style.focusedTextScale else base
            val ty = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(s, rect.centerX(), ty, textPaint)
        }
    }

    private fun popupIndexAt(x: Float, y: Float): Int =
        popupRects.indexOfFirst { it.contains(x, y) }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; downTime = event.eventTime
                longFired = false; holdFired = false; dragAccum = 0f; dragKey = null
                pressed = placed.firstOrNull { it.rect.contains(event.x, event.y) }
                invalidate()
                pressed?.let { p ->
                    val key = effectiveKey(p.key)
                    val lp = key.optJSONObject("longPress")
                    val hold = key.optJSONObject("hold")
                    if (lp != null || hold != null) {
                        val r = Runnable {
                            longFired = true
                            if (hold != null && lp == null) {
                                holdFired = true
                                hold.optJSONObject("start")?.let { dispatchAction(it) }
                            } else if (lp != null) {
                                onLongPress(p, lp)
                            }
                        }
                        repeatRunnable = r
                        handler.postDelayed(r, 400)
                    }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (popupItems.isNotEmpty()) {
                    val idx = popupIndexAt(event.x, event.y)
                    if (idx != popupFocus) { popupFocus = idx; invalidate() }
                    return true
                }
                val p = pressed
                if (p != null) {
                    val drag = effectiveKey(p.key).optJSONObject("drag")
                    if (drag != null) {
                        val step = drag.optDouble("step", 16.0).toFloat() * density()
                        val dx = event.x - downX
                        if (kotlin.math.abs(dx) >= step) {
                            val dir = if (dx > 0) "right" else "left"
                            drag.optJSONObject(dir)?.let { dispatchGesture(it) }
                            downX = event.x; dragKey = p; longFired = true
                        }
                        return true
                    }
                }
                if (abs(event.x - downX) > 24f * density() || abs(event.y - downY) > 24f * density()) {
                    repeatRunnable?.let { handler.removeCallbacks(it) }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                repeatRunnable?.let { handler.removeCallbacks(it) }
                val p = pressed; pressed = null
                if (popupItems.isNotEmpty()) {
                    val idx = popupIndexAt(event.x, event.y)
                        .takeIf { it >= 0 } ?: popupFocus
                    popupItems.getOrNull(idx)?.let {
                        onAction(KeyboardAction.CommitAction(it)); noteInput()
                    }
                    popupItems = emptyList(); popupAnchor = null
                    popupFocus = -1; popupRects = emptyList(); invalidate()
                    return true
                }
                if (holdFired && p != null) {
                    effectiveKey(p.key).optJSONObject("hold")
                        ?.optJSONObject("end")?.let { dispatchAction(it) }
                    holdFired = false; invalidate(); return true
                }
                if (dragKey != null && p != null) {
                    effectiveKey(p.key).optJSONObject("drag")
                        ?.optJSONObject("end")?.let { dispatchGesture(it) }
                    dragKey = null; invalidate(); return true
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
                    } else {
                        val now = event.eventTime
                        val doubleTap = key.optJSONObject("doubleTap")
                        if (doubleTap != null && lastTapKey === p &&
                            now - lastTapTime < 350
                        ) {
                            lastTapKey = null
                            dispatchGesture(doubleTap)
                        } else {
                            lastTapKey = p; lastTapTime = now
                            dispatchTap(key)
                        }
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                repeatRunnable?.let { handler.removeCallbacks(it) }
                if (holdFired) {
                    pressed?.let { p ->
                        effectiveKey(p.key).optJSONObject("hold")
                            ?.optJSONObject("end")?.let { dispatchAction(it) }
                    }
                    holdFired = false
                }
                pressed = null
                popupItems = emptyList(); popupAnchor = null; popupFocus = -1
                invalidate(); return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun onLongPress(p: Placed, lp: JSONObject) {
        val popupKey = lp.optString("popupKey")
        if (popupKey.isNotEmpty() && popup != null) {
            val items = popup.popupFor(popupKey, shiftOneshot || shiftLocked, state.schemaId)
            if (items.isNotEmpty()) {
                popupItems = items; popupAnchor = p.rect
                popupFocus = items.indexOfFirst {
                    it.equals(popupKey, ignoreCase = true)
                }.coerceAtLeast(0)
                invalidate(); return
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

    private fun drawKeyImage(canvas: Canvas, spec: KeyImageSpec, r: RectF,
                             corner: Float, fg: Int) {
        when (spec.kind) {
            KeyImageSpec.Kind.COLOR -> {
                fill.color = spec.color
                canvas.drawRoundRect(r, corner, corner, fill)
            }
            KeyImageSpec.Kind.ARTWORK -> spec.artwork?.let {
                FrontendIconDraw.drawArtwork(canvas, it, r, fg)
            }
            KeyImageSpec.Kind.FILE -> {
                val file = File(File(context.filesDir, "frontend"), spec.file)
                val bmp = bitmapCache.getOrPut(spec.file) {
                    if (file.isFile) runCatching {
                        BitmapFactory.decodeFile(file.absolutePath)
                    }.getOrNull() else null
                }
                if (bmp != null) {
                    canvas.save()
                    val clip = android.graphics.Path().apply {
                        addRoundRect(r, corner, corner, android.graphics.Path.Direction.CW)
                    }
                    canvas.clipPath(clip)
                    canvas.drawBitmap(bmp, null, r, fill)
                    canvas.restore()
                }
            }
        }
    }

    private val bitmapCache = mutableMapOf<String, android.graphics.Bitmap?>()
    private var soundPool: android.media.SoundPool? = null
    private val soundIds = mutableMapOf<Int, Int>()

    /** 按键反馈：soundEffect 音效 + 振动（开关读 KeyboardManager.Keyboard.Feedback）。 */
    fun playFeedback(key: JSONObject) {
        if (KeyboardManager.Keyboard.Feedback.getSoundEnabled(context)) {
            // 包内四档按键音 ogg（raw/keypress_*）经 SoundPool 播放
            val resId = when (SoundEffectKind.forKey(key)) {
                SoundEffectKind.SPACEBAR -> com.jobeen.hime.R.raw.keypress_spacebar
                SoundEffectKind.DELETE -> com.jobeen.hime.R.raw.keypress_delete
                SoundEffectKind.RETURN -> com.jobeen.hime.R.raw.keypress_return
                SoundEffectKind.STANDARD -> com.jobeen.hime.R.raw.keypress_standard
            }
            runCatching {
                val pool = soundPool ?: android.media.SoundPool.Builder()
                    .setMaxStreams(4).build().also { soundPool = it }
                val id = soundIds.getOrPut(resId) { pool.load(context, resId, 1) }
                pool.play(id, 1f, 1f, 1, 0, 1f)
            }
        }
        if (KeyboardManager.Keyboard.Feedback.getVibrationEnabled(context)) {
            runCatching {
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createOneShot(10,
                        VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION") vibrator?.vibrate(10)
                }
            }
        }
    }

    private fun dispatchGesture(g: JSONObject) {
        g.optJSONObject("popup")?.let { pop ->
            val popupKey = pop.optString("popupKey")
            if (popupKey.isNotEmpty() && popup != null) {
                val items = popup.popupFor(popupKey, shiftOneshot || shiftLocked, state.schemaId)
                if (items.isNotEmpty()) {
                    popupItems = items
                    popupAnchor = pressed?.rect
                    popupFocus = 0; invalidate(); return
                }
            }
        }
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
        playFeedback(key)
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
            is String -> {
                val def = document.definitions.actions[tap]
                if (def != null) dispatchAction(def)
                else document.keys[tap]?.let { dispatchTap(document.resolveKey(it)) }
            }
            else -> if (ref.isNotEmpty()) dispatchRef(ref)
        }
        noteInput()
        if (shiftOneshot && !shiftLocked) { shiftOneshot = false; invalidate() }
    }

    private fun dispatchRef(ref: String) {
        when {
            ref.startsWith("rime.") -> dispatchRimeKey(ref.removePrefix("rime."))
            ref == "hime.LayoutNumpad" -> showLayout("numpad")
            ref == "hime.LayoutDefault" -> showLayout("default")
            ref.startsWith("hime.") -> document.builtinKey(ref)?.let { dispatchTap(it) }
            else -> document.keys[ref]?.let { dispatchTap(document.resolveKey(it)) }
        }
    }

    private fun dispatchRimeKey(name: String) {
        val shifted = shiftOneshot || shiftLocked
        when (name) {
            "BackSpace" -> onAction(KeyboardAction.BackspaceAction)
            "Return", "KP_Enter" -> onAction(KeyboardAction.ReturnAction())
            "space", "KP_Space" -> onAction(KeyboardAction.SpaceAction)
            "Left", "KP_Left" -> onAction(KeyboardAction.CursorMoveAction(-1))
            "Right", "KP_Right" -> onAction(KeyboardAction.CursorMoveAction(1))
            "Delete", "KP_Delete" -> onAction(KeyboardAction.DeleteForwardAction)
            "Tab", "KP_Tab" -> onAction(
                KeyboardAction.AppKeyEventAction(android.view.KeyEvent.KEYCODE_TAB),
            )
            "Escape" -> onAction(
                KeyboardAction.AppKeyEventAction(android.view.KeyEvent.KEYCODE_ESCAPE),
            )
            "Home", "KP_Home" -> onAction(
                KeyboardAction.AppKeyEventAction(android.view.KeyEvent.KEYCODE_MOVE_HOME),
            )
            "End", "KP_End" -> onAction(
                KeyboardAction.AppKeyEventAction(android.view.KeyEvent.KEYCODE_MOVE_END),
            )
            "Page_Up", "Prior", "KP_Page_Up", "KP_Prior" -> onAction(
                KeyboardAction.PageCandidatesAction(backward = true),
            )
            "Page_Down", "Next", "KP_Page_Down", "KP_Next" -> onAction(
                KeyboardAction.PageCandidatesAction(backward = false),
            )
            "Up", "KP_Up" -> onAction(
                KeyboardAction.AppKeyEventAction(android.view.KeyEvent.KEYCODE_DPAD_UP),
            )
            "Down", "KP_Down" -> onAction(
                KeyboardAction.AppKeyEventAction(android.view.KeyEvent.KEYCODE_DPAD_DOWN),
            )
            else -> {
                val text = when {
                    name.startsWith("KP_") -> when (name) {
                        "KP_Add" -> "+"; "KP_Subtract" -> "-"; "KP_Multiply" -> "*"
                        "KP_Divide" -> "/"; "KP_Equal" -> "="; "KP_Decimal" -> "."
                        "KP_Separator" -> ","
                        else -> name.removePrefix("KP_")
                    }
                    name.length == 1 && shifted && name[0].isLetter() -> name.uppercase()
                    else -> RIME_PUNCT[name] ?: name
                }
                onAction(KeyboardAction.KeySequenceAction(text))
            }
        }
    }

    private fun dispatchAction(a: JSONObject) {
        val ref = a.optString("ref")
        if (ref.isNotEmpty()) { dispatchRef(ref); return }
        a.optString("macro").takeIf { it.isNotEmpty() }?.let { name ->
            document.definitions.macros[name]?.let { steps ->
                for (i in 0 until steps.length()) {
                    when (val step = steps.opt(i)) {
                        is JSONObject -> dispatchAction(step)
                        is String -> document.definitions.actions[step]
                            ?.let { dispatchAction(it) }
                    }
                }
            }
            return
        }
        when (a.optString("type")) {
            "key" -> {
                val meta = a.optJSONArray("meta")
                val metas = buildSet {
                    if (meta != null) for (i in 0 until meta.length()) {
                        add(meta.optString(i).uppercase())
                    }
                }
                val keyName = a.optString("key")
                when {
                    metas.isNotEmpty() -> {
                        val code = keyCodeFor(keyName)
                        if (code != null) {
                            onAction(
                                KeyboardAction.AppKeyEventAction(
                                    code,
                                    ctrl = "CTRL" in metas,
                                    shift = "SHIFT" in metas,
                                    alt = "ALT" in metas,
                                    meta = "META" in metas,
                                ),
                            )
                        }
                    }
                    else -> when (keyName.uppercase()) {
                        "BACKSPACE" -> onAction(KeyboardAction.BackspaceAction)
                        "RETURN", "ENTER" -> onAction(KeyboardAction.ReturnAction())
                        "SPACE" -> onAction(KeyboardAction.SpaceAction)
                        "TAB" -> onAction(
                            KeyboardAction.AppKeyEventAction(
                                android.view.KeyEvent.KEYCODE_TAB,
                            ),
                        )
                        "ESCAPE", "ESC" -> onAction(
                            KeyboardAction.AppKeyEventAction(
                                android.view.KeyEvent.KEYCODE_ESCAPE,
                            ),
                        )
                        "DELETE", "DEL" -> onAction(KeyboardAction.DeleteForwardAction)
                        "LEFT" -> onAction(KeyboardAction.CursorMoveAction(-1))
                        "RIGHT" -> onAction(KeyboardAction.CursorMoveAction(1))
                        else -> onAction(KeyboardAction.KeySequenceAction(keyName))
                    }
                }
            }
            "text" -> onAction(KeyboardAction.CommitAction(a.optString("text")))
            "switch_layout", "switch_layout_once" -> {
                val target = a.optString("layout")
                val once = a.optString("type") == "switch_layout_once"
                val returnWhen = buildSet {
                    a.optJSONArray("returnWhen")?.let { arr ->
                        for (i in 0 until arr.length()) add(arr.optString(i))
                    }
                    if (once) add("next_input")
                }.filter { it == "next_input" || it == "composition_end" }.toSet()
                if (document.layouts.containsKey(target)) {
                    if (returnWhen.isNotEmpty()) {
                        pendingReturn = layoutId to returnWhen
                        composingAtSwitch = state.composing
                    } else {
                        pendingReturn = null
                    }
                    showLayout(target)
                } else {
                    onSwitchType(target)
                }
            }
            "modifier" -> {
                if (a.optString("modifier") == "SHIFT") {
                    when (a.optString("state").uppercase()) {
                        "LOCKED" -> { shiftLocked = true; shiftOneshot = false }
                        "OFF" -> { shiftLocked = false; shiftOneshot = false }
                        else -> shiftOneshot = true
                    }
                    onAction(KeyboardAction.CapsAction); invalidate()
                }
            }
            "app" -> dispatchApp(a.optString("command"), a.optString("argument"))
            else -> {
                // 动作名引用（definitions.actions）
                val name = a.optString("action")
                if (name.isNotEmpty()) {
                    document.definitions.actions[name]?.let { dispatchAction(it) }
                }
            }
        }
    }

    private fun keyCodeFor(name: String): Int? = when (name.uppercase()) {
        "BACKSPACE" -> android.view.KeyEvent.KEYCODE_DEL
        "RETURN", "ENTER" -> android.view.KeyEvent.KEYCODE_ENTER
        "SPACE" -> android.view.KeyEvent.KEYCODE_SPACE
        "TAB" -> android.view.KeyEvent.KEYCODE_TAB
        "ESCAPE", "ESC" -> android.view.KeyEvent.KEYCODE_ESCAPE
        "DELETE", "DEL" -> android.view.KeyEvent.KEYCODE_FORWARD_DEL
        "LEFT" -> android.view.KeyEvent.KEYCODE_DPAD_LEFT
        "RIGHT" -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
        "UP" -> android.view.KeyEvent.KEYCODE_DPAD_UP
        "DOWN" -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
        "HOME" -> android.view.KeyEvent.KEYCODE_MOVE_HOME
        "END" -> android.view.KeyEvent.KEYCODE_MOVE_END
        else -> if (name.length == 1 && name[0].isLetter()) {
            android.view.KeyEvent.KEYCODE_A + (name.uppercase()[0] - 'A')
        } else if (name.length == 1 && name[0].isDigit()) {
            android.view.KeyEvent.KEYCODE_0 + (name[0] - '0')
        } else {
            null
        }
    }

    private fun dispatchApp(command: String, argument: String) {
        val canonical = AppCommands.resolve(command)?.name ?: command
        when (canonical) {
            "copy" -> onAction(KeyboardAction.ClipboardAction(KeyboardAction.ClipboardAction.Kind.COPY))
            "paste" -> onAction(KeyboardAction.ClipboardAction(KeyboardAction.ClipboardAction.Kind.PASTE))
            "cut" -> onAction(KeyboardAction.ClipboardAction(KeyboardAction.ClipboardAction.Kind.CUT))
            "undo" -> onAction(KeyboardAction.HostUndoAction)
            "redo" -> onAction(KeyboardAction.HostRedoAction)
            "select_all" -> onAction(KeyboardAction.SelectAllAction)
            "settings" -> onAction(KeyboardAction.SettingsAction)
            "voice_start", "voice" -> onAction(KeyboardAction.VoiceInputAction())
            "voice_stop" -> onAction(KeyboardAction.StopVoiceInputAction)
            "delete_selection" -> onAction(KeyboardAction.DeleteTextAction)
            "hide_keyboard" -> onAction(KeyboardAction.HideKeyboardAction)
            "ime_picker" -> onAction(KeyboardAction.OpenSystemImePickerAction)
            "candidate_previous" -> onAction(KeyboardAction.PageCandidatesAction(true))
            "candidate_next" -> onAction(KeyboardAction.PageCandidatesAction(false))
            "deploy" -> onAction(KeyboardAction.RimeDeployAction)
            "sync" -> onAction(KeyboardAction.RimeSyncAction)
            "floating_keyboard" -> onAction(KeyboardAction.ToggleFloatingAction)
            "split_keyboard" -> onAction(KeyboardAction.ToggleSplitAction)
            "clipboard" -> onAction(KeyboardAction.ShowPasteboardAction)
            "commit_text" -> onAction(KeyboardAction.CommitAction(argument))
            "select_schema" -> if (argument.isNotEmpty()) {
                onAction(KeyboardAction.SelectSchema(argument))
            }
            "toggle_switch" -> if (argument.isNotEmpty()) {
                onAction(KeyboardAction.ToggleRimeOptionAction(argument))
            }
            "symbols" -> onSwitchType("symbols")
            "emoji" -> onSwitchType("emoji")
            "kaomoji" -> onSwitchType("kaomoji")
            "numpad" -> if (document.layouts.containsKey("numpad")) {
                showLayout("numpad")
            } else {
                onSwitchType("numpad")
            }
            "text_editor" -> onSwitchType("text_editor")
            else -> onAppCommand(canonical, argument)
        }
    }

    companion object {
        private val RIME_PUNCT = mapOf(
            "comma" to ",", "period" to ".", "semicolon" to ";", "colon" to ":",
            "minus" to "-", "equal" to "=", "grave" to "`", "quoteleft" to "`",
            "slash" to "/", "apostrophe" to "'", "quoteright" to "'",
            "backslash" to "\\", "bracketleft" to "[", "bracketright" to "]",
            "exclam" to "!", "at" to "@", "numbersign" to "#", "dollar" to "$",
            "percent" to "%", "asciicircum" to "^", "ampersand" to "&",
            "asterisk" to "*", "parenleft" to "(", "parenright" to ")",
            "quotedbl" to "\"", "underscore" to "_", "plus" to "+",
            "less" to "<", "greater" to ">", "braceleft" to "{", "braceright" to "}",
            "bar" to "|", "asciitilde" to "~", "question" to "?", "Question" to "?",
            "ApostropheShift" to "\"",
        )
    }
}
