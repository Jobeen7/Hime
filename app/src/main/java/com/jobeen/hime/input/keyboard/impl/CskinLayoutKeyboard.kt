// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.impl

import android.content.Context
import android.view.MotionEvent
import android.view.ViewGroup
import com.jobeen.hime.input.keyboard.key.CskinLayersView
import com.jobeen.hime.skin.compat.cskin.CskinAlignment
import com.jobeen.hime.skin.compat.cskin.CskinButtonDef
import com.jobeen.hime.skin.compat.cskin.CskinDimension
import com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument
import com.jobeen.hime.skin.compat.cskin.CskinLayoutNode
import com.jobeen.hime.skin.compat.cskin.CskinStyleDef
import com.jobeen.hime.skin.compat.cskin.CskinStyleType
import com.jobeen.hime.skin.model.CskinSkinLayer
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.formatSkinHexColor
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.skin.runtime.CskinStateEvaluator

/** 纯几何矩形（dp/pt 坐标系），单测不依赖 Android 图形类。 */
data class CskinRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom
}

/**
 * 单元格落位：[hitRect] 是点击热区（布局分配的整格），
 * [visualRect] 是 bounds+alignment 解耦后的可视区——视觉可窄于
 * 热区（如 shiftButton 左对齐、视觉宽 < 热区宽），触摸只认热区。
 */
data class CskinCellPlacement(
    val buttonName: String,
    val hitRect: CskinRect,
    val visualRect: CskinRect,
)

/** 按键动作归一结果；openURL 只放行 https，其余 scheme 一律拦截。 */
sealed interface CskinKeyAction {
    data class Text(val text: String) : CskinKeyAction
    data class Command(val name: String, val value: String? = null) : CskinKeyAction
    data class OpenUrl(val url: String) : CskinKeyAction
    data class Blocked(val reason: String) : CskinKeyAction
    data object None : CskinKeyAction
}

/** openURL 白名单：仅 https 且 host 非空；http 与其它 scheme 拦截。 */
fun isAllowedCskinOpenUrl(url: String): Boolean {
    if (url.length > 2048) return false
    if (!url.startsWith("https://", ignoreCase = true)) return false
    val rest = url.substringAfter("://", "")
    return rest.isNotEmpty() && !rest.startsWith("/") && !rest.startsWith("?")
}

object CskinLayoutGeometry {

    /**
     * 递归 HStack/VStack/Cell 落位。栈内子项尺寸：按键 size 的
     * Fraction 按父长占比、Fixed 按 pt、Auto 平分剩余；栈自身
     * 尺寸取 stackSizes[styleName]（声明时按同一口径占父长）。
     */
    fun layout(
        nodes: List<CskinLayoutNode>,
        document: CskinLayoutDocument,
        width: Float,
        height: Float,
    ): List<CskinCellPlacement> {
        val out = ArrayList<CskinCellPlacement>()
        // 顶层节点纵向排布（keyboardLayout 即行栈列表）。
        layoutStack(nodes, document, CskinRect(0f, 0f, width, height), vertical = true, out)
        return out
    }

    private fun layoutStack(
        nodes: List<CskinLayoutNode>,
        document: CskinLayoutDocument,
        rect: CskinRect,
        vertical: Boolean,
        out: MutableList<CskinCellPlacement>,
    ) {
        if (nodes.isEmpty() || rect.width <= 0f || rect.height <= 0f) return
        val total = if (vertical) rect.height else rect.width
        val declared = nodes.map { node -> declaredLength(node, document, total, vertical) }
        val fixedSum = declared.filterNotNull().sum()
        val autoCount = declared.count { it == null }
        val autoEach = if (autoCount > 0) {
            ((total - fixedSum).coerceAtLeast(0f)) / autoCount
        } else {
            0f
        }
        var cursor = if (vertical) rect.top else rect.left
        nodes.forEachIndexed { index, node ->
            val length = declared[index] ?: autoEach
            val child = if (vertical) {
                CskinRect(rect.left, cursor, rect.right, cursor + length)
            } else {
                CskinRect(cursor, rect.top, cursor + length, rect.bottom)
            }
            cursor += length
            when (node) {
                is CskinLayoutNode.Cell -> out += placement(node.buttonName, document, child)
                is CskinLayoutNode.HStack ->
                    layoutStack(node.subviews, document, child, vertical = false, out)
                is CskinLayoutNode.VStack ->
                    layoutStack(node.subviews, document, child, vertical = true, out)
            }
        }
    }

    private fun declaredLength(
        node: CskinLayoutNode,
        document: CskinLayoutDocument,
        total: Float,
        vertical: Boolean,
    ): Float? {
        val size = when (node) {
            is CskinLayoutNode.Cell -> document.buttons[node.buttonName]?.size
            is CskinLayoutNode.HStack -> node.styleName?.let { document.stackSizes[it] }
            is CskinLayoutNode.VStack -> node.styleName?.let { document.stackSizes[it] }
        } ?: return null
        val dim = if (vertical) size.height else size.width
        return when (dim) {
            is CskinDimension.Fixed -> dim.pt.coerceAtLeast(0f)
            is CskinDimension.Fraction -> (total * dim.ratio).coerceAtLeast(0f)
            CskinDimension.Auto -> null
        }
    }

    /** bounds 解耦：可视区按 bounds 尺寸与 alignment 落在热区内。 */
    fun placement(
        buttonName: String,
        document: CskinLayoutDocument,
        hitRect: CskinRect,
    ): CskinCellPlacement {
        val bounds = document.buttons[buttonName]?.bounds
            ?: return CskinCellPlacement(buttonName, hitRect, hitRect)
        val visualW = (bounds.width.resolve(hitRect.width) ?: hitRect.width)
            .coerceIn(0f, hitRect.width)
        val visualH = (bounds.height.resolve(hitRect.height) ?: hitRect.height)
            .coerceIn(0f, hitRect.height)
        val dx = when (bounds.alignment) {
            CskinAlignment.LEFT_TOP, CskinAlignment.LEFT, CskinAlignment.LEFT_BOTTOM -> 0f
            CskinAlignment.RIGHT_TOP, CskinAlignment.RIGHT, CskinAlignment.RIGHT_BOTTOM ->
                hitRect.width - visualW
            else -> (hitRect.width - visualW) / 2f
        }
        val dy = when (bounds.alignment) {
            CskinAlignment.LEFT_TOP, CskinAlignment.CENTER_TOP, CskinAlignment.RIGHT_TOP -> 0f
            CskinAlignment.LEFT_BOTTOM, CskinAlignment.CENTER_BOTTOM,
            CskinAlignment.RIGHT_BOTTOM -> hitRect.height - visualH
            else -> (hitRect.height - visualH) / 2f
        }
        val visual = CskinRect(
            hitRect.left + dx, hitRect.top + dy,
            hitRect.left + dx + visualW, hitRect.top + dy + visualH,
        )
        return CskinCellPlacement(buttonName, hitRect, visual)
    }

    fun hitTest(placements: List<CskinCellPlacement>, x: Float, y: Float): CskinCellPlacement? =
        placements.lastOrNull { it.hitRect.contains(x, y) }
}

object CskinActionResolver {

    /** 状态求值后归一动作；禁用键返回 None，openURL 非 https 拦截。 */
    fun resolve(button: CskinButtonDef, state: CskinInputState): CskinKeyAction {
        val effective = CskinStateEvaluator.effectiveOverride(button, state)
        if (effective.disabled == true) return CskinKeyAction.None
        return resolveRaw(effective.action)
    }

    fun resolveRaw(action: Any?): CskinKeyAction = when (action) {
        null -> CskinKeyAction.None
        is String -> when (action) {
            "none", "" -> CskinKeyAction.None
            else -> CskinKeyAction.Command(action)
        }
        is Map<*, *> -> {
            val (kind, value) = action.entries.firstOrNull()
                ?.let { it.key.toString() to it.value?.toString() }
                ?: return CskinKeyAction.None
            when (kind) {
                "character", "symbol" ->
                    value?.let { CskinKeyAction.Text(it) } ?: CskinKeyAction.None
                "openURL" -> when {
                    value == null -> CskinKeyAction.None
                    isAllowedCskinOpenUrl(value) -> CskinKeyAction.OpenUrl(value)
                    else -> CskinKeyAction.Blocked("openURL scheme not allowed")
                }
                "floatKeyboardType" ->
                    CskinKeyAction.Command("floatKeyboardType", value)
                else -> CskinKeyAction.Command(kind, value)
            }
        }
        else -> CskinKeyAction.None
    }
}

/**
 * CSKIN 布局键盘宿主：递归栈落位（[CskinLayoutGeometry]）+
 * 每格 [CskinLayersView] 按有效覆盖的背景/前景样式绘制，
 * 触摸按 hitRect 命中（与 visualRect 解耦），抬起派发归一动作。
 * 状态变化调 [updateState] 重求值（states/大写/预编辑叠片）。
 */
class CskinLayoutKeyboard(
    context: Context,
    private var document: CskinLayoutDocument,
    private val snapshot: SkinSnapshot? = null,
    private val onAction: (String, CskinKeyAction) -> Unit = { _, _ -> },
) : ViewGroup(context) {

    private var state: CskinInputState = CskinInputState()
    private var placements: List<CskinCellPlacement> = emptyList()
    private val cellViews = LinkedHashMap<String, CskinLayersView>()
    private var pressedName: String? = null
    private val density: Float =
        resources.displayMetrics.density.takeIf { it > 0f } ?: 1f

    init {
        isClickable = true
    }

    fun name(): String = "cskinLayout"

    fun updateDocument(newDocument: CskinLayoutDocument) {
        document = newDocument
        rebuildCells()
        requestLayout()
    }

    fun updateState(newState: CskinInputState) {
        state = newState
        rebuildCells()
    }

    private fun rebuildCells() {
        removeAllViews()
        cellViews.clear()
        val names = LinkedHashSet<String>()
        fun walk(nodes: List<CskinLayoutNode>) {
            for (node in nodes) when (node) {
                is CskinLayoutNode.Cell -> names += node.buttonName
                is CskinLayoutNode.HStack -> walk(node.subviews)
                is CskinLayoutNode.VStack -> walk(node.subviews)
            }
        }
        walk(document.keyboardLayout)
        for (name in names) {
            val button = document.buttons[name] ?: continue
            val layers = layersFor(button)
            val view = CskinLayersView(
                context, layers, { _, _, callback -> callback(null) }, snapshot,
            )
            cellViews[name] = view
            addView(view)
        }
    }

    /** 有效覆盖的背景几何层 + 前景文本/几何层（复用 LayersView 绘制）。 */
    private fun layersFor(button: CskinButtonDef): List<CskinSkinLayer> {
        val effective = CskinStateEvaluator.effectiveOverride(button, state)
        val out = ArrayList<CskinSkinLayer>()
        effective.backgroundStyle?.let { document.styles[it] }
            ?.let { out += styleLayer(it, phase = "background") }
        effective.foregroundStyles.orEmpty()
            .mapNotNull { document.styles[it] }
            .forEach { out += styleLayer(it, phase = "foreground") }
        return out
    }

    private fun styleLayer(style: CskinStyleDef, phase: String): CskinSkinLayer =
        CskinSkinLayer(
            type = if (style.type == CskinStyleType.TEXT) "text" else "geometry",
            phase = phase,
            normalColor = style.normalColor?.let(::formatSkinHexColor),
            highlightColor = style.highlightColor?.let(::formatSkinHexColor),
            text = style.text,
            fontSize = style.fontSize.toDouble(),
            cornerRadius = style.cornerRadius.toDouble(),
            borderWidth = style.borderSize.toDouble(),
            borderColor = style.borderColor?.let(::formatSkinHexColor),
            lowerEdgeColor = style.normalLowerEdgeColor?.let(::formatSkinHexColor),
            highlightLowerEdgeColor = style.highlightLowerEdgeColor?.let(::formatSkinHexColor),
            insetLeft = style.insets.left.toDouble(),
            insetRight = style.insets.right.toDouble(),
            insetTop = style.insets.top.toDouble(),
            insetBottom = style.insets.bottom.toDouble(),
            biasX = style.centerX.toDouble(),
            biasY = style.centerY.toDouble(),
        )

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = (document.keyboardHeight * density).toInt()
            .takeIf { it > 0 } ?: MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (cellViews.isEmpty()) rebuildCells()
        placements = CskinLayoutGeometry.layout(
            document.keyboardLayout, document,
            (r - l) / density, (b - t) / density,
        )
        for (placement in placements) {
            val view = cellViews[placement.buttonName] ?: continue
            // 子视图落在 visualRect；热区由宿主 onTouchEvent 按 hitRect 判定。
            view.layout(
                (placement.visualRect.left * density).toInt(),
                (placement.visualRect.top * density).toInt(),
                (placement.visualRect.right * density).toInt(),
                (placement.visualRect.bottom * density).toInt(),
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x / density
        val y = event.y / density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val hit = CskinLayoutGeometry.hitTest(placements, x, y)?.buttonName
                if (hit != pressedName) {
                    pressedName?.let { cellViews[it]?.highlight(false) }
                    pressedName = hit
                    hit?.let { cellViews[it]?.highlight(true) }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val hit = CskinLayoutGeometry.hitTest(placements, x, y)?.buttonName
                pressedName?.let { cellViews[it]?.highlight(false) }
                pressedName = null
                if (hit != null && hit == placements.lastOrNull {
                        it.hitRect.contains(x, y)
                    }?.buttonName
                ) {
                    document.buttons[hit]?.let { button ->
                        onAction(hit, CskinActionResolver.resolve(button, state))
                    }
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedName?.let { cellViews[it]?.highlight(false) }
                pressedName = null
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
