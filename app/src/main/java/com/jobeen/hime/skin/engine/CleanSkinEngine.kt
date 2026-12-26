// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.engine

import com.jobeen.hime.skin.compat.cskin.CskinAlignment
import com.jobeen.hime.skin.compat.cskin.CskinButtonDef
import com.jobeen.hime.skin.compat.cskin.CskinDimension
import com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument
import com.jobeen.hime.skin.compat.cskin.CskinLayoutNode
import com.jobeen.hime.skin.compat.cskin.parseCskinColor
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.skin.runtime.CskinStateEvaluator
import kotlin.math.max

/**
 * 唯一原生直读皮肤引擎（feat/clean-skin-engine）。
 *
 * 输入是 SnakeYAML 原始树解析出的 [CskinLayoutDocument]（锚点/合并键由
 * SnakeYAML 展开，8 位 #RRGGBBAA 由 [parseCskinColor] 处理）。本引擎不做
 * 任何格式转换：递归求解 HStack/VStack/Cell 几何，状态求值复用
 * [CskinStateEvaluator]，动作只分类不执行（执行归宿主）。旧转换层
 * （ExternalSkinPackConverter 等）已断开键盘皮肤路径，失败即报错，
 * 绝不静默回落。
 */
object CleanSkinEngine {

    /** 设计基准宽（pt）：pt→dp 按 widthDp/BASE_WIDTH_PT 缩放。 */
    const val BASE_WIDTH_PT = 390f

    data class Rect(val x: Float, val y: Float, val width: Float, val height: Float) {
        val right: Float get() = x + width
        val bottom: Float get() = y + height
        fun inset(top: Float, left: Float, bottom: Float, right: Float) = Rect(
            x + left, y + top,
            max(0f, width - left - right), max(0f, height - top - bottom),
        )
    }

    /** 已放置单元格：[visual] 画键帽，[hit] 收触摸，两者分离。 */
    data class PlacedCell(
        val name: String,
        val visual: Rect,
        val hit: Rect,
        val button: CskinButtonDef?,
    )

    fun ptToDp(pt: Float, widthDp: Float): Float = pt * widthDp / BASE_WIDTH_PT

    /**
     * 递归几何求解（不拍平）：HStack 横分、VStack 纵分，Cell 尺寸取
     * button.size（fraction 占父 / fixed pt / auto 均分剩余）。
     * 视觉矩形再扣背景样式 insets；bounds 声明热区（可大于/小于视觉）。
     */
    fun solve(
        nodes: List<CskinLayoutNode>,
        document: CskinLayoutDocument,
        widthDp: Float,
        heightDp: Float,
    ): List<PlacedCell> {
        val out = ArrayList<PlacedCell>()
        // 顶层全 VStack（如数字页列式布局）横向排布，否则纵向逐行。
        val topVertical = !(nodes.isNotEmpty() && nodes.all { it is CskinLayoutNode.VStack })
        solveInto(nodes, document, Rect(0f, 0f, widthDp, heightDp), vertical = topVertical, out)
        return out
    }

    private fun solveInto(
        nodes: List<CskinLayoutNode>,
        document: CskinLayoutDocument,
        rect: Rect,
        vertical: Boolean,
        out: MutableList<PlacedCell>,
    ) {
        if (nodes.isEmpty() || rect.width <= 0f || rect.height <= 0f) return
        val total = if (vertical) rect.height else rect.width
        val sizes = FloatArray(nodes.size) { -1f }
        var fixedSum = 0f
        var autoCount = 0
        nodes.forEachIndexed { i, node ->
            val dim = dimensionOf(node, document, vertical)
            val resolved = when (dim) {
                is CskinDimension.Fixed -> ptToDp(dim.pt, rect.width.coerceAtLeast(1f))
                    .coerceAtMost(total)
                is CskinDimension.Fraction -> (total * dim.ratio).coerceIn(0f, total)
                CskinDimension.Auto, null -> null
            }
            if (resolved == null) autoCount++ else {
                sizes[i] = resolved; fixedSum += resolved
            }
        }
        val autoSize = if (autoCount > 0) max(0f, total - fixedSum) / autoCount else 0f
        var cursor = if (vertical) rect.y else rect.x
        nodes.forEachIndexed { i, node ->
            val span = if (sizes[i] >= 0f) sizes[i] else autoSize
            val child = if (vertical) {
                Rect(rect.x, cursor, rect.width, span)
            } else {
                Rect(cursor, rect.y, span, rect.height)
            }
            cursor += span
            when (node) {
                is CskinLayoutNode.HStack ->
                    solveInto(node.subviews, document, child, vertical = false, out)
                is CskinLayoutNode.VStack ->
                    solveInto(node.subviews, document, child, vertical = true, out)
                is CskinLayoutNode.Cell -> out += placeCell(node.buttonName, document, child)
            }
        }
    }

    private fun dimensionOf(
        node: CskinLayoutNode,
        document: CskinLayoutDocument,
        vertical: Boolean,
    ): CskinDimension? = when (node) {
        is CskinLayoutNode.Cell -> document.buttons[node.buttonName]?.size
            ?.let { if (vertical) it.height else it.width }
        is CskinLayoutNode.HStack -> node.styleName?.let { document.stackSizes[it] }
            ?.let { if (vertical) it.height else it.width }
        is CskinLayoutNode.VStack -> node.styleName?.let { document.stackSizes[it] }
            ?.let { if (vertical) it.height else it.width }
    }

    private fun placeCell(name: String, document: CskinLayoutDocument, rect: Rect): PlacedCell {
        val button = document.buttons[name]
        val bgStyle = button?.let {
            CskinStateEvaluator.effectiveOverride(it, CskinInputState()).backgroundStyle
        }?.let { document.styles[it] }
        val scale = rect.width / BASE_WIDTH_PT
        val ins = bgStyle?.insets
        val visual = if (ins == null) rect else rect.inset(
            ins.top * scale, ins.left * scale, ins.bottom * scale, ins.right * scale,
        )
        val bounds = button?.bounds
        val hit = if (bounds == null) rect else {
            val w = bounds.width.resolve(rect.width) ?: rect.width
            val h = bounds.height.resolve(rect.height) ?: rect.height
            val dx = when (bounds.alignment) {
                CskinAlignment.LEFT_TOP, CskinAlignment.LEFT, CskinAlignment.LEFT_BOTTOM -> 0f
                CskinAlignment.RIGHT_TOP, CskinAlignment.RIGHT, CskinAlignment.RIGHT_BOTTOM ->
                    rect.width - w
                else -> (rect.width - w) / 2f
            }
            val dy = when (bounds.alignment) {
                CskinAlignment.LEFT_TOP, CskinAlignment.CENTER_TOP, CskinAlignment.RIGHT_TOP -> 0f
                CskinAlignment.LEFT_BOTTOM, CskinAlignment.CENTER_BOTTOM,
                CskinAlignment.RIGHT_BOTTOM -> rect.height - h
                else -> (rect.height - h) / 2f
            }
            Rect(rect.x + dx, rect.y + dy, w, h)
        }
        return PlacedCell(name, visual, hit, button)
    }

    // ---- 工具栏 / 候选 / 面板 ---------------------------------------

    /** 工具栏单行图标数上限；缺失图标只留空位，禁止叠英文标签冒充。 */
    const val TOOLBAR_ICON_LIMIT = 7

    fun toolbarIconSlots(availableIcons: List<String?>): List<String?> =
        availableIcons.take(TOOLBAR_ICON_LIMIT)

    /** 有候选时隐藏工具栏，候选栏与工具栏等高（不跳高）。 */
    /** 工具栏/候选条固定高（pt）：与宿主面板条 45dp 一致，不跳高。 */
    const val TOOLBAR_HEIGHT_PT = 45f

    fun candidateBarHeightDp(document: CskinLayoutDocument, widthDp: Float): Float =
        ptToDp(TOOLBAR_HEIGHT_PT, widthDp)

    fun showToolbar(hasCandidates: Boolean): Boolean = !hasCandidates

    /**
     * PanelPortrait：居中暗化遮罩 + 2×4 八格，格子不透不裁：
     * 面板宽取 min(92% 宽, 360dp)，高按格宽 1:0.82 两行。
     */
    fun panelGrid(widthDp: Float, heightDp: Float): Pair<Rect, List<Rect>> {
        val panelW = minOf(widthDp * 0.92f, 360f)
        val cellW = panelW / 4f
        val cellH = cellW * 0.82f
        val panelH = cellH * 2f
        val panel = Rect((widthDp - panelW) / 2f, (heightDp - panelH) / 2f, panelW, panelH)
        val cells = (0 until 8).map { i ->
            Rect(panel.x + (i % 4) * cellW, panel.y + (i / 4) * cellH, cellW, cellH)
        }
        return panel to cells
    }

    // ---- 动作分类 -----------------------------------------------------

    sealed interface SkinCommand {
        data object RimeSwitcher : SkinCommand
        data object DismissKeyboard : SkinCommand
        data object FloatKeyboard : SkinCommand
        data class OpenUrl(val url: String) : SkinCommand
        data class Character(val text: String) : SkinCommand
        data class Named(val name: String) : SkinCommand
        data object Rejected : SkinCommand
    }

    /** 动作分类：openURL 只放行 https，其余协议一律拒绝。 */
    fun classifyAction(action: Any?): SkinCommand = when (action) {
        null -> SkinCommand.Rejected
        is String -> classifyName(action)
        is Map<*, *> -> {
            val character = action["character"]?.toString()
            val url = (action["openURL"] ?: action["url"])?.toString()
            when {
                character != null -> SkinCommand.Character(character)
                url != null -> if (url.startsWith("https://")) {
                    SkinCommand.OpenUrl(url)
                } else {
                    SkinCommand.Rejected
                }
                else -> action.keys.firstOrNull()?.toString()
                    ?.let(::classifyName) ?: SkinCommand.Rejected
            }
        }
        else -> classifyName(action.toString())
    }

    private fun classifyName(name: String): SkinCommand = when (name.trim()) {
        "#RimeSwitcher", "rimeSwitcher" -> SkinCommand.RimeSwitcher
        "dismissKeyboard" -> SkinCommand.DismissKeyboard
        "floatKeyboardType", "floatKeyboard" -> SkinCommand.FloatKeyboard
        else -> if (name.startsWith("https://")) {
            SkinCommand.OpenUrl(name)
        } else if (name.contains("://")) {
            SkinCommand.Rejected
        } else {
            SkinCommand.Named(name)
        }
    }

    /** 动态文案：$rimeSchemaName / $returnKeyType 全路径替换。 */
    fun resolveDynamicText(text: String, state: CskinInputState): String = text
        .replace("\$rimeSchemaName", state.rimeSchema ?: "")
        .replace("\$returnKeyType", state.returnKeyLabel)

    // ---- 快照布局（直读派生，不经转换器） ------------------------------

    /**
     * 由直读文档派生快照用行列布局：只取 keyboardLayout 顶层行
     * （HStack 行 / 单 Cell 行），键面文案取前景样式 text（动态记号
     * 保留原文由渲染层解析），动作取 character / 命名动作。
     * 渲染真相仍是文档本身，本派生只供目录/披露/回退打字。
     */
    fun layoutModel(document: CskinLayoutDocument, skinId: String, name: String): LayoutModel {
        val rows = document.keyboardLayout.mapNotNull { node ->
            val cells = when (node) {
                is CskinLayoutNode.HStack -> collectCells(node.subviews)
                is CskinLayoutNode.VStack -> collectCells(node.subviews)
                is CskinLayoutNode.Cell -> listOf(node.buttonName)
            }
            cells.takeIf { it.isNotEmpty() }?.map { cellName ->
                keyModel(document, cellName)
            }
        }.filter { it.isNotEmpty() }
        return LayoutModel(
            layoutId = skinId,
            name = name,
            rows = rows.ifEmpty { minimalDefaultLayout(skinId).rows },
        )
    }

    private fun collectCells(nodes: List<CskinLayoutNode>): List<String> =
        nodes.flatMap { node ->
            when (node) {
                is CskinLayoutNode.Cell -> listOf(node.buttonName)
                is CskinLayoutNode.HStack -> collectCells(node.subviews)
                is CskinLayoutNode.VStack -> collectCells(node.subviews)
            }
        }

    private fun keyModel(document: CskinLayoutDocument, cellName: String): LayoutKeyModel {
        val button = document.buttons[cellName]
        val effective = button?.let {
            CskinStateEvaluator.effectiveOverride(it, CskinInputState())
        }
        val label = effective?.foregroundStyles
            ?.firstNotNullOfOrNull { document.styles[it]?.text }
            .orEmpty()
        val width = when (val w = button?.size?.width) {
            is CskinDimension.Fraction -> w.ratio.toDouble()
            is CskinDimension.Fixed -> (w.pt / BASE_WIDTH_PT).toDouble()
            else -> 0.1
        }.coerceIn(0.01, 1.0)
        val tap = when (val cmd = classifyAction(effective?.action)) {
            is SkinCommand.Character -> SkinAction.Text(cmd.text)
            is SkinCommand.Named -> SkinAction.KeyboardType(cmd.name)
            else -> if (label.isNotEmpty() && !label.startsWith("$")) {
                SkinAction.Text(label)
            } else {
                null
            }
        }
        return LayoutKeyModel(
            stableId = cellName,
            label = label,
            widthWeight = width,
            rowSpan = 1,
            alignSpanEnd = false,
            tap = tap,
            swipeUp = null,
            swipeDown = null,
            longPress = null,
        )
    }

    /** 内置极简默认主题布局：无皮肤/皮肤失效时保首次打字（26 键）。 */
    fun minimalDefaultLayout(skinId: String = "minimal-default"): LayoutModel {
        fun row(letters: String): List<LayoutKeyModel> = letters.map { ch ->
            LayoutKeyModel(
                stableId = "k$ch", label = ch.toString(), widthWeight = 1.0 / letters.length,
                rowSpan = 1, alignSpanEnd = false, tap = SkinAction.Text(ch.toString()),
                swipeUp = null, swipeDown = null, longPress = null,
            )
        }
        fun bottomKey(id: String, label: String, w: Double, tap: SkinAction) = LayoutKeyModel(
            stableId = id, label = label, widthWeight = w, rowSpan = 1,
            alignSpanEnd = false, tap = tap, swipeUp = null, swipeDown = null, longPress = null,
        )
        val bottom = listOf(
            bottomKey("k123", "123", 0.14, SkinAction.KeyboardType("numeric")),
            bottomKey("kspace", "空格", 0.56, SkinAction.Text(" ")),
            bottomKey("kdel", "⌫", 0.14, SkinAction.KeyboardType("delete")),
            bottomKey("kenter", "换行", 0.16, SkinAction.Text("\n")),
        )
        return LayoutModel(
            layoutId = skinId, name = "极简默认",
            rows = listOf(row("qwertyuiop"), row("asdfghjkl"), row("zxcvbnm"), bottom),
        )
    }

    /** 系统图标名 → 内置图标槽位（原转换器映射表迁入引擎，单一来源）。 */
    fun mapSystemImage(name: String): String? {
        SYSTEM_IMAGE_MAP[name]?.let { return it }
        val base = name.substringAfter(':', name)
        return SYSTEM_IMAGE_MAP[base]
            ?: SYSTEM_IMAGE_MAP["ios:$base"]
            ?: SYSTEM_IMAGE_MAP["android:$base"]
    }

    private val SYSTEM_IMAGE_MAP: Map<String, String> = mapOf(
        "android:apparel" to "palette",
        "android:arrow_back" to "arrow_back",
        "android:arrow_circle_down" to "download",
        "android:chevron_forward" to "chevron_right",
        "android:content_copy" to "content_copy",
        "android:content_cut" to "content_cut",
        "android:content_paste" to "content_paste",
        "android:content_paste_search" to "search",
        "android:description" to "edit",
        "android:eco" to "star",
        "android:edit_square" to "edit",
        "android:favorite" to "favorite",
        "android:folder" to "menu",
        "android:handyman" to "settings",
        "android:hexagon" to "grid_view",
        "android:keyboard" to "keyboard",
        "android:keyboard_arrow_down" to "keyboard_arrow_down",
        "android:keyboard_external_input" to "keyboard",
        "android:keyboard_return" to "keyboard_return",
        "android:keyboard_tab" to "arrow_forward",
        "android:mobile_hand" to "menu",
        "android:mobile_hand_left" to "chevron_left",
        "android:mobile_vibrate" to "edit",
        "android:numbers" to "numbers",
        "android:orbit" to "settings",
        "android:palette" to "palette",
        "android:refresh" to "history",
        "android:select_all" to "select_all",
        "android:set_meal" to "star",
        "android:shift_lock" to "keyboard_arrow_up",
        "android:space_bar" to "space_bar",
        "android:split_scene" to "grid_view",
        "android:swap_driving_apps_wheel" to "history",
        "android:swap_horiz" to "arrow_forward",
        "android:terminal" to "abc",
        "android:toggle_on" to "check",
        "android:undo" to "undo",
        "android:upload" to "upload",
        "android:wifi" to "upload",
        "arrow.backward" to "arrow_back",
        "arrow.down.circle" to "download",
        "arrow.left" to "arrow_back",
        "arrow.right" to "arrow_forward",
        "arrow.triangle.2.circlepath" to "history",
        "arrow.turn.down.left" to "subdirectory_arrow_left",
        "arrow.up" to "arrow_upward",
        "arrow.up.and.down.and.arrow.left.and.right" to "grid_view",
        "arrow.up.circle" to "expand_less",
        "arrow.uturn.backward" to "undo",
        "arrow.uturn.left" to "undo",
        "atom" to "settings",
        "button.horizontal.top.press" to "keyboard",
        "capslock.fill" to "keyboard_arrow_up",
        "capsule.fill" to "space_bar",
        "checkmark.icloud" to "check",
        "chevron.down" to "expand_more",
        "chevron.forward" to "chevron_right",
        "chevron.left.forwardslash.chevron.right" to "abc",
        "chevron.up" to "expand_less",
        "chevron.up.circle" to "expand_less",
        "circle.fill" to "check",
        "circle.grid.3x3.fill" to "grid_view",
        "clipboard" to "content_paste",
        "command" to "keyboard",
        "delete.left" to "backspace",
        "doc.on.clipboard" to "content_paste",
        "doc.on.doc" to "content_copy",
        "ellipsis.circle" to "more_horiz",
        "face.dashed" to "mood",
        "face.smiling" to "sentiment_satisfied",
        "folder" to "menu",
        "function" to "abc",
        "gearshape" to "settings",
        "globe" to "language",
        "hand.draw" to "edit",
        "hexagon.righthalf.filled" to "grid_view",
        "ios:arrow.backward" to "arrow_back",
        "ios:arrow.down.circle" to "download",
        "ios:arrow.left.and.right" to "arrow_forward",
        "ios:arrow.right.to.line" to "arrow_forward",
        "ios:arrow.uturn.left" to "undo",
        "ios:atom" to "settings",
        "ios:capslock.fill" to "keyboard_arrow_up",
        "ios:chevron.down" to "expand_more",
        "ios:chevron.forward" to "chevron_right",
        "ios:clipboard" to "content_paste",
        "ios:command.circle" to "keyboard",
        "ios:doc.on.clipboard" to "content_paste",
        "ios:doc.on.doc" to "content_copy",
        "ios:fish" to "star",
        "ios:folder" to "menu",
        "ios:heart" to "favorite",
        "ios:hexagon.righthalf.filled" to "grid_view",
        "ios:icloud" to "upload",
        "ios:iphone.radiowaves.left.and.right" to "edit",
        "ios:keyboard" to "keyboard",
        "ios:keyboard.badge.ellipsis" to "more_horiz",
        "ios:keyboard.onehanded.left" to "chevron_left",
        "ios:keyboard.onehanded.right" to "chevron_right",
        "ios:leaf" to "star",
        "ios:number" to "numbers",
        "ios:return" to "keyboard_return",
        "ios:scissors" to "content_cut",
        "ios:selection.pin.in.out" to "select_all",
        "ios:space" to "space_bar",
        "ios:speedometer" to "tune",
        "ios:square.and.line.vertical.and.square" to "grid_view",
        "ios:square.and.pencil" to "edit",
        "ios:switch.2" to "tune",
        "ios:terminal" to "abc",
        "ios:tshirt" to "palette",
        "ios:wifi" to "upload",
        "ios:wrench.and.screwdriver" to "settings",
        "iphone.radiowaves.left.and.right" to "edit",
        "keyboard" to "keyboard",
        "keyboard.badge.ellipsis" to "more_horiz",
        "keyboard.chevron.compact.down" to "keyboard_hide",
        "keyboard.onehanded.left" to "chevron_left",
        "keyboard.onehanded.right" to "chevron_right",
        "link" to "share",
        "list.bullet" to "menu",
        "lock" to "check",
        "lock.open" to "visibility",
        "magnifyingglass" to "search",
        "memorychip" to "settings",
        "menubar.rectangle" to "menu",
        "number" to "numbers",
        "paintpalette" to "palette",
        "quote.bubble" to "edit",
        "rectangle.2.swap" to "arrow_forward",
        "return" to "keyboard_return",
        "scissors" to "content_cut",
        "selection.pin.in.out" to "select_all",
        "shift" to "keyboard_arrow_up",
        "shift.fill" to "keyboard_arrow_up",
        "slider.horizontal.3" to "tune",
        "space" to "space_bar",
        "speedometer" to "tune",
        "square.and.line.vertical.and.square" to "grid_view",
        "square.and.pencil" to "edit",
        "square.grid.2x2" to "grid_view",
        "square.stack.3d.up" to "grid_view",
        "switch.2" to "tune",
        "terminal" to "abc",
        "hexagon" to "grid_view",
        "numbers" to "numbers",
        "toggle_on" to "check",
        "favorite" to "favorite",
        "content_paste_search" to "search",
        "keyboard_arrow_down" to "keyboard_arrow_down",
        "swap_driving_apps_wheel" to "history",
        "mobile_hand" to "menu",
        "arrow_back" to "arrow_back",
        "text.bubble" to "edit",
        "textformat.size" to "abc",
        "trash.fill" to "delete",
        "tshirt" to "palette",
        "wrench.and.screwdriver" to "settings",
    
    )
}
