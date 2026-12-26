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
import com.jobeen.hime.skin.compat.ExternalSkinPackConverter
import com.jobeen.hime.skin.icon.MaterialSymbols
import com.jobeen.hime.skin.model.DynamicTextSource
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.skin.runtime.CskinStateEvaluator
import com.jobeen.hime.skin.runtime.KeyActionMapping
import kotlin.math.abs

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
        // 顶层方向自适应：HStack 列表按行纵向排布；VStack 列表按列横向排布（如 NumericPortrait 5 列）。
        val topVertical = !(nodes.isNotEmpty() && nodes.all { it is CskinLayoutNode.VStack })
        layoutStack(nodes, document, CskinRect(0f, 0f, width, height), vertical = topVertical, out)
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
                    // 包内深链（皮肤/按键/微调/传输/反馈页）在 Hime
                    // 无同名页，映射到 Hime 设置页，不删格不空白。
                    listOf(
                        "keyboardSkins", "finder", "/wifi", "/feedback",
                    ).any { value.contains(it) } ->
                        CskinKeyAction.Command("settings")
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

/** CSKIN 视觉纯函数：垫灰、高对比、图标字形（单测不依赖 Android）。 */
object CskinVisuals {
    const val MATERIAL_FONT: String = "material-symbols"
    const val LIGHT_PAD: Int = 0xFFD1D4D9.toInt()
    const val DARK_PAD: Int = 0xFF1C1C1E.toInt()

    /** 极低透明底（alpha<=0x0F，如 #ffffff03）垫标准灰；其余原样。 */
    fun padColor(argb: Int, dark: Boolean): Int =
        if ((argb ushr 24) <= 0x0F) {
            if (dark) DARK_PAD else LIGHT_PAD
        } else {
            argb
        }

    fun isLowAlpha(argb: Int?): Boolean = argb != null && (argb ushr 24) <= 0x0F

    private fun luminance(argb: Int): Double {
        fun channel(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel((argb shr 16) and 0xFF) +
            0.7152 * channel((argb shr 8) and 0xFF) +
            0.0722 * channel(argb and 0xFF)
    }

    /** 前景与底对比不足 3:1 时翻黑/白（浅底深色、深底浅色）。 */
    fun ensureContrast(foreground: Int, background: Int): Int {
        val fg = luminance(foreground)
        val bg = luminance(background)
        val ratio = (maxOf(fg, bg) + 0.05) / (minOf(fg, bg) + 0.05)
        if (ratio >= 3.0) return foreground
        return if (bg > 0.35) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }

    /**
     * 工具栏 7 图标矢量形状（对照原版：六边形/# /椭圆滑块/终端/
     * 空心心/剪贴板放大镜/收起箭头）；子集字体无此形状，渲染层
     * 按 kind 自绘矢量，不拿近似字形冒充。非此 7 类返回 null。
     */
    fun toolbarIconKind(style: CskinStyleDef): String? =
        when (style.androidSystemImage ?: style.iosSystemImage) {
            "hexagon", "hexagon.righthalf.filled" -> "hexagon"
            "numbers", "number" -> "hash"
            "toggle_on", "switch.2" -> "toggle"
            "terminal" -> "terminal"
            "favorite", "heart" -> "heart"
            "content_paste_search", "clipboard" -> "clipboardSearch"
            "keyboard_arrow_down", "chevron.down" -> "chevronDown"
            else -> null
        }

    /** systemImage 名 → Material 字形；未映射返回 null（禁英文叠画）。 */
    fun glyphFor(style: CskinStyleDef): String? {
        val raw = style.androidSystemImage ?: style.iosSystemImage ?: return null
        val mapped = ExternalSkinPackConverter.mapSystemImage(raw) ?: return null
        return MaterialSymbols.glyphFor(mapped)
    }

    /** 半透明色叠在垫灰上的合成色（对比判定用）。 */
    fun compositeOverPad(argb: Int, dark: Boolean): Int {
        val alpha = (argb ushr 24) and 0xFF
        if (alpha >= 0xF0) return argb
        val pad = if (dark) DARK_PAD else LIGHT_PAD
        fun mix(shift: Int): Int {
            val fg = (argb shr shift) and 0xFF
            val bg = (pad shr shift) and 0xFF
            return (fg * alpha + bg * (255 - alpha)) / 255
        }
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }
}

/**
 * 单元格图层组装（纯函数）：背景几何（圆角/insets/立体底边/垫灰）
 * + 前景（图标字形/文字/中英错落/上划提示），未知图标不产生
 * 英文内部名图层；$rimeSchemaName 替换方案显示名。
 */
object CskinCellLayers {

    fun layersFor(
        button: CskinButtonDef,
        document: CskinLayoutDocument,
        state: CskinInputState,
        schemeName: String,
        dark: Boolean,
    ): List<CskinSkinLayer> {
        val effective = CskinStateEvaluator.effectiveOverride(button, state)
        val out = ArrayList<CskinSkinLayer>()
        val bgStyle = effective.backgroundStyle?.let { document.styles[it] }
        val bgColor = bgStyle?.normalColor?.let {
            CskinVisuals.compositeOverPad(CskinVisuals.padColor(it, dark), dark)
        } ?: if (dark) CskinVisuals.DARK_PAD else CskinVisuals.LIGHT_PAD
        bgStyle?.let { out += backgroundLayer(it, dark) }
        val fgNames = effective.foregroundStyles.orEmpty()
        for (name in fgNames) {
            val style = document.styles[name] ?: continue
            out += foregroundLayers(style, schemeName, dark, bgColor, state.returnKeyLabel)
        }
        // 上划提示居中靠上（声明 center，如 y=0.23），不压主字符。
        button.swipeUpForegroundStyle
            ?.takeIf { it !in fgNames }
            ?.let { document.styles[it] }
            ?.let { out += foregroundLayers(it, schemeName, dark, bgColor, state.returnKeyLabel) }
        if (button.name.contains("gotoPrimary") &&
            out.none { it.phase == "foreground" && !it.text.isNullOrEmpty() }
        ) {
            out += CskinSkinLayer(
                type = "text", phase = "foreground", text = "返回",
                normalColor = formatSkinHexColor(0xFFFFFFFF.toInt()),
                fontSize = 14.0, biasX = 0.5, biasY = 0.5,
            )
        }
        if ((button.name.contains("enter", ignoreCase = true) ||
                button.name.contains("return", ignoreCase = true)) &&
            out.none { it.phase == "foreground" && !it.text.isNullOrEmpty() }
        ) {
            val label = state.returnKeyLabel.takeIf { it.isNotBlank() } ?: "换行"
            out += CskinSkinLayer(
                type = "text", phase = "foreground", text = label,
                normalColor = formatSkinHexColor(0xFFFFFFFF.toInt()),
                fontSize = 16.0, biasX = 0.5, biasY = 0.5,
            )
        }
        return out
    }

    private fun backgroundLayer(style: CskinStyleDef, dark: Boolean): CskinSkinLayer {
        val insets = style.insets
        val noInsets = insets.top == 0f && insets.bottom == 0f &&
            insets.left == 0f && insets.right == 0f
        return CskinSkinLayer(
            type = "geometry", phase = "background",
            normalColor = style.normalColor
                ?.let { CskinVisuals.padColor(it, dark) }
                ?.let(::formatSkinHexColor),
            highlightColor = style.highlightColor
                ?.let { CskinVisuals.padColor(it, dark) }
                ?.let(::formatSkinHexColor),
            // 严格保留皮肤声明的圆角值（空山素影为 8.5）。
            cornerRadius = if (style.cornerRadius > 0f) {
                style.cornerRadius.toDouble()
            } else {
                8.5
            },
            shadowColor = "#2E000000",
            shadowRadius = 2.0,
            shadowOffsetY = 1.0,
            borderWidth = style.borderSize.toDouble(),
            borderColor = style.borderColor?.let(::formatSkinHexColor),
            lowerEdgeColor = style.normalLowerEdgeColor?.let(::formatSkinHexColor)
                ?: style.normalColor?.let { shade(it) }?.let(::formatSkinHexColor),
            highlightLowerEdgeColor = style.highlightLowerEdgeColor
                ?.let(::formatSkinHexColor),
            insetLeft = if (noInsets) 3.0 else insets.left.toDouble(),
            insetRight = if (noInsets) 3.0 else insets.right.toDouble(),
            insetTop = if (noInsets) 5.0 else insets.top.toDouble(),
            insetBottom = if (noInsets) 5.0 else insets.bottom.toDouble(),
            biasX = style.centerX.toDouble(), biasY = style.centerY.toDouble(),
        )
    }

    private fun shade(argb: Int): Int {
        fun dim(shift: Int): Int = (((argb shr shift) and 0xFF) * 0.72f).toInt()
        return ((argb ushr 24) shl 24) or (dim(16) shl 16) or
            (dim(8) shl 8) or dim(0)
    }

    private fun foregroundLayers(
        style: CskinStyleDef,
        schemeName: String,
        dark: Boolean,
        bgColor: Int,
        returnKeyLabel: String = "换行",
    ): List<CskinSkinLayer> {
        val rawColor = style.normalColor ?: if (dark) {
            0xFFFFFFFF.toInt()
        } else {
            0xFF000000.toInt()
        }
        val color = formatSkinHexColor(
            CskinVisuals.ensureContrast(
                CskinVisuals.compositeOverPad(rawColor, dark), bgColor,
            ),
        )
        fun textLayer(
            text: String,
            biasX: Double,
            biasY: Double,
            fontSize: Double,
            fontFamily: String? = null,
        ) = CskinSkinLayer(
            type = "text", phase = "foreground", text = text,
            normalColor = color,
            highlightColor = style.highlightColor?.let {
                formatSkinHexColor(
                    CskinVisuals.ensureContrast(
                        CskinVisuals.compositeOverPad(it, dark), bgColor,
                    ),
                )
            },
            fontSize = fontSize, fontFamily = fontFamily,
            biasX = biasX, biasY = biasY,
        )
        return when (style.type) {
            CskinStyleType.SYSTEM_IMAGE -> {
                val glyph = CskinVisuals.glyphFor(style) ?: return emptyList()
                listOf(
                    textLayer(
                        glyph, style.centerX.toDouble(), style.centerY.toDouble(),
                        style.fontSize.toDouble(), CskinVisuals.MATERIAL_FONT,
                    ),
                )
            }
            CskinStyleType.ASSET_IMAGE -> {
                val asset = style.assetImageName.orEmpty()
                when {
                    asset.contains("chinese", ignoreCase = true) -> listOf(
                        textLayer("En", 0.32, 0.34, 11.0),
                        textLayer("中", 0.64, 0.66, 16.0),
                    )
                    asset.contains("english", ignoreCase = true) -> listOf(
                        textLayer("中", 0.32, 0.34, 11.0),
                        textLayer("En", 0.64, 0.66, 15.0),
                    )
                    else -> emptyList()
                }
            }
            CskinStyleType.TEXT -> {
                val raw = style.text ?: return emptyList()
                val label = returnKeyLabel.takeIf { it.isNotBlank() } ?: "换行"
                val resolved = KeyActionMapping.resolveForegroundLiveText(
                    raw,
                    mapOf(
                        DynamicTextSource.SCHEME_NAME.jsonName to schemeName,
                        DynamicTextSource.RETURN_KEY_TYPE.jsonName to label,
                    ),
                ).ifEmpty {
                    if (raw.contains("\$returnKeyType")) label else ""
                }
                if (resolved.isEmpty()) {
                    emptyList()
                } else {
                    // 按皮肤声明字号与中心点原样渲染（主字母 fontSize=21.5, center=(0.5, 0.55)）。
                    listOf(
                        textLayer(
                            resolved, style.centerX.toDouble(),
                            style.centerY.toDouble(),
                            style.fontSize.toDouble(),
                        ),
                    )
                }
            }
            CskinStyleType.GEOMETRY -> listOf(backgroundLayer(style, dark).copy(
                phase = "foreground",
            ))
            CskinStyleType.FILE_IMAGE -> emptyList()
        }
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
    private var dark: Boolean = false,
    private var schemeName: String = "",
    /** 悬浮面板内容：高度恒取宿主精确高（2 行完整可见），不取文档
     * keyboardHeight（面板页无此字段，默认 216 会裁第 2 行）。 */
    private val fillHeight: Boolean = false,
) : ViewGroup(context) {

    private var state: CskinInputState = CskinInputState()
    private var placements: List<CskinCellPlacement> = emptyList()
    private val cellViews = LinkedHashMap<String, CskinLayersView>()
    private var pressedName: String? = null
    private var downX = 0f
    private var downY = 0f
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

    /** 深浅/方案名变化刷新（空格方案名、垫灰与对比随之更新）。 */
    fun updateAppearance(newDark: Boolean, newSchemeName: String) {
        if (dark == newDark && schemeName == newSchemeName) return
        dark = newDark
        schemeName = newSchemeName
        rebuildCells()
    }

    private fun rebuildCells() {
        // 键盘底极低透明时垫标准灰（浅 #D1D4D9 / 深 #1C1C1E）。
        val kbBg = document.styles["keyboardBackgroundStyle"]?.normalColor
        if (kbBg != null) {
            setBackgroundColor(CskinVisuals.padColor(kbBg, dark))
        }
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
            ).apply { returnKeyLabel = state.returnKeyLabel }
            cellViews[name] = view
            addView(view)
        }
    }

    /** 有效覆盖图层（纯组装见 [CskinCellLayers]）。 */
    private fun layersFor(button: CskinButtonDef): List<CskinSkinLayer> =
        CskinCellLayers.layersFor(button, document, state, schemeName, dark)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = if (fillHeight &&
            MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
        ) {
            MeasureSpec.getSize(heightMeasureSpec)
        } else {
            (document.keyboardHeight * density).toInt()
                .takeIf { it > 0 } ?: MeasureSpec.getSize(heightMeasureSpec)
        }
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
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    downX = x
                    downY = y
                }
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
                        val dy = y - downY
                        val effective =
                            CskinStateEvaluator.effectiveOverride(button, state)
                        val swipe = when {
                            dy < -SWIPE_THRESHOLD_DP -> effective.swipeUpAction
                            dy > SWIPE_THRESHOLD_DP -> effective.swipeDownAction
                            else -> null
                        }
                        if (swipe != null && abs(dy) > abs(x - downX)) {
                            onAction(hit, CskinActionResolver.resolveRaw(swipe))
                        } else {
                            onAction(hit, CskinActionResolver.resolve(button, state))
                        }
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

    private companion object {
        const val SWIPE_THRESHOLD_DP = 24f
    }
}
