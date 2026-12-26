// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.panel

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import com.jobeen.hime.input.keyboard.impl.CskinActionResolver
import com.jobeen.hime.input.keyboard.impl.CskinKeyAction
import com.jobeen.hime.input.keyboard.impl.CskinVisuals
import com.jobeen.hime.skin.compat.cskin.CskinStyleType
import com.jobeen.hime.skin.icon.MaterialSymbols
import com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument
import com.jobeen.hime.skin.compat.cskin.CskinLayoutNode
import com.jobeen.hime.skin.model.CandidateMenuAction
import com.jobeen.hime.skin.model.CandidateMenuItem
import com.jobeen.hime.skin.model.containsPeerVariable
import com.jobeen.hime.skin.model.resolveSchemaNameVariable
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.skin.runtime.CskinStateEvaluator

/** 工具栏横滑符号项（horizontalSymbols 数据源条目归一形态）。 */
data class CskinToolbarSymbol(
    val label: String,
    val action: Any? = null,
)

/** 工具栏格渲染数据：图标字形或文字，绝不含英文内部名。 */
data class CskinToolbarChip(
    val label: String,
    val isIcon: Boolean,
    val colorArgb: Int,
    val action: CskinKeyAction = CskinKeyAction.None,
    val name: String = "",
    /** 矢量图标形状（工具栏 7 图标）；非空时渲染层自绘，不用字形。 */
    val iconKind: String? = null,
)

/**
 * CSKIN 面板宿主：工具栏（toolbarLayout 单元格 + horizontalSymbols
 * 横滑条）、横向候选栏（horizontalCandidatesLayout 声明时启用，
 * 候选横滑）、候选长按菜单（candidateContextMenu 归一项，
 * 缺省选定/复制/遗忘）。动作经 [CskinActionResolver] 归一，
 * openURL 非 https 在此层即拦截为 Blocked，不外发。
 */
class CskinPanelRenderer(
    context: Context,
    private var document: CskinLayoutDocument,
    private val onToolbarAction: (String, CskinKeyAction) -> Unit = { _, _ -> },
    private val onCandidate: (Int, String) -> Unit = { _, _ -> },
    private val onCandidateMenu: (Int, String, CandidateMenuItem) -> Unit = { _, _, _ -> },
    private var dark: Boolean = false,
    private var schemeName: String = "",
) : LinearLayout(context) {

    private val density: Float =
        resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
    private val toolbarRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
    }
    private val candidateRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private var state: CskinInputState = CskinInputState()
    private var symbols: List<CskinToolbarSymbol> = emptyList()
    private var menuItems: List<CandidateMenuItem> = defaultCandidateMenuItems()

    init {
        orientation = VERTICAL
        addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                // 必须开启 isFillViewport，否则内部 weight=1f 且 width=0 的等宽图标会被压成 0 像素导致整行空白。
                isFillViewport = true
                addView(
                    toolbarRow,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
            },
            LayoutParams(LayoutParams.MATCH_PARENT, (PANEL_BAR_HEIGHT_DP * density).toInt()),
        )
        addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(
                    candidateRow,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
        )
        renderToolbar()
    }

    fun updateDocument(newDocument: CskinLayoutDocument) {
        document = newDocument
        renderToolbar()
    }

    fun updateState(newState: CskinInputState) {
        state = newState
        renderToolbar()
    }

    fun updateSchemeName(newSchemeName: String) {
        if (schemeName == newSchemeName) return
        schemeName = newSchemeName
        renderToolbar()
    }

    fun updateDark(newDark: Boolean) {
        if (dark == newDark) return
        dark = newDark
        renderToolbar()
    }

    /** horizontalSymbols 数据源（皮肤顶层列表归一后注入）横滑渲染。 */
    fun setToolbarSymbols(items: List<CskinToolbarSymbol>) {
        symbols = items
        renderToolbar()
    }

    /** candidateContextMenu 归一项；空表回落缺省三项。 */
    fun setCandidateMenuItems(items: List<CandidateMenuItem>) {
        menuItems = items.ifEmpty { defaultCandidateMenuItems() }
    }

    private fun renderToolbar() {
        // 工具栏底垫灰（极低透明键盘底同口径），单行居中。
        val kbBg = document.styles["keyboardBackgroundStyle"]?.normalColor
        setBackgroundColor(
            kbBg?.let { CskinVisuals.padColor(it, dark) }
                ?: if (dark) CskinVisuals.DARK_PAD else CskinVisuals.LIGHT_PAD,
        )
        toolbarRow.removeAllViews()
        val chips = toolbarChips(document, state, dark, schemeName)
        for (chip in chips) {
            val kind = chip.iconKind
            val view: View = if (kind != null) {
                CskinToolbarIconView(context, kind, chip.colorArgb).apply {
                    isClickable = true
                    setOnClickListener { onToolbarAction(chip.name, chip.action) }
                }
            } else {
                chip(chip.label) {
                    onToolbarAction(chip.name, chip.action)
                }.apply {
                    setTextColor(chip.colorArgb)
                    textSize = if (chip.isIcon) 22f else 15f
                    if (chip.isIcon) {
                        MaterialSymbols.typeface(context)?.let { typeface = it }
                    }
                }
            }
            // 等距单行：每格等宽权重。
            toolbarRow.addView(
                view,
                LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f),
            )
        }
        for (symbol in symbols) {
            toolbarRow.addView(chip(symbol.label) {
                onToolbarAction(symbol.label, CskinActionResolver.resolveRaw(symbol.action))
            })
        }
    }

    /** 横向候选栏：点选上屏回调，长按弹 candidateContextMenu。 */
    fun setCandidates(candidates: List<String>) {
        candidateRow.removeAllViews()
        candidates.forEachIndexed { index, text ->
            val view = chip(text) { onCandidate(index, text) }
            view.setOnLongClickListener { anchor ->
                showCandidateMenu(anchor, index, text)
                true
            }
            candidateRow.addView(view)
        }
    }

    private fun showCandidateMenu(anchor: View, index: Int, text: String) {
        val popup = PopupMenu(context, anchor)
        menuItems.forEachIndexed { i, item -> popup.menu.add(0, i, i, item.name) }
        popup.setOnMenuItemClickListener { menuItem ->
            menuItems.getOrNull(menuItem.itemId)?.let { onCandidateMenu(index, text, it) }
            true
        }
        popup.show()
    }

    private fun chip(label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            val padH = (12 * density).toInt()
            val padV = (8 * density).toInt()
            setPadding(padH, padV, padH, padV)
            isClickable = true
            setOnClickListener { onClick() }
        }

    companion object {
        /** 面板条区高度（dp），与皮肤声明 toolbarHeight=45 一致。 */
        const val PANEL_BAR_HEIGHT_DP: Float = 45f

        /** toolbarLayout 单元格名（递归栈展平，声明顺序）。 */
        fun toolbarCellNames(document: CskinLayoutDocument): List<String> {
            val out = ArrayList<String>()
            fun walk(nodes: List<CskinLayoutNode>) {
                for (node in nodes) when (node) {
                    is CskinLayoutNode.Cell -> out += node.buttonName
                    is CskinLayoutNode.HStack -> walk(node.subviews)
                    is CskinLayoutNode.VStack -> walk(node.subviews)
                }
            }
            walk(document.toolbarLayout)
            return out
        }

        /** 横向候选栏是否由皮肤声明（horizontalCandidatesLayout 非空）。 */
        fun hasHorizontalCandidates(document: CskinLayoutDocument): Boolean =
            document.horizontalCandidatesLayout.isNotEmpty()

        /**
         * 工具栏格（纯函数）：toolbarLayout 单元格顺序，横滑数据源
         * 单元格按 maxColumns 展开条目；图标格为字形，未知图标
         * 标签为空，绝不把英文内部名叠画在图标上。
         */
        fun toolbarChips(
            document: CskinLayoutDocument,
            state: CskinInputState,
            dark: Boolean = false,
            schemeName: String = "",
        ): List<CskinToolbarChip> {
            val out = ArrayList<CskinToolbarChip>()
            // 同名单元格只渲染一次（重复按钮去重）。
            for (name in toolbarCellNames(document).distinct()) {
                val button = document.buttons[name]
                if (button?.dataSource != null || button?.type == "horizontalSymbols") {
                    val limit = button.maxColumns ?: document.toolbarEntries.size
                    for (entry in document.toolbarEntries.take(limit)) {
                        out += entryChip(document, entry.styleName, entry.label, dark, schemeName)
                            .copy(
                                action = CskinActionResolver.resolveRaw(entry.action),
                                name = entry.label,
                            )
                    }
                } else if (button != null) {
                    out += toolbarChip(document, name, state, dark, schemeName)
                }
            }
            return out
        }

        fun toolbarChip(
            document: CskinLayoutDocument,
            name: String,
            state: CskinInputState,
            dark: Boolean = false,
            schemeName: String = "",
        ): CskinToolbarChip {
            val button = document.buttons[name]
                ?: return CskinToolbarChip("", false, ink(dark), name = name)
            val effective = CskinStateEvaluator.effectiveOverride(button, state)
            val chip = styleChip(
                document, effective.foregroundStyles.orEmpty(), dark, schemeName,
            )
            return chip.copy(
                action = CskinActionResolver.resolve(button, state),
                name = name,
            )
        }

        private fun entryChip(
            document: CskinLayoutDocument,
            styleName: String?,
            label: String,
            dark: Boolean,
            schemeName: String = "",
        ): CskinToolbarChip {
            val styleButton = styleName?.let { document.buttons[it] }
            val fg = styleButton?.base?.foregroundStyles.orEmpty()
                .ifEmpty { listOfNotNull(styleName) }
            return styleChip(document, fg, dark, schemeName)
        }

        private fun ink(dark: Boolean): Int =
            if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()

        private fun styleChip(
            document: CskinLayoutDocument,
            foregroundNames: List<String>,
            dark: Boolean,
            schemeName: String = "",
        ): CskinToolbarChip {
            val pad = if (dark) CskinVisuals.DARK_PAD else CskinVisuals.LIGHT_PAD
            for (name in foregroundNames) {
                val style = document.styles[name] ?: continue
                when (style.type) {
                    CskinStyleType.SYSTEM_IMAGE -> {
                        val raw = style.normalColor ?: ink(dark)
                        val color = if (dark) {
                            // 深色工具栏白色线条图标（目标截图口径）。
                            0xFFFFFFFF.toInt()
                        } else {
                            CskinVisuals.ensureContrast(
                                CskinVisuals.compositeOverPad(raw, dark), pad,
                            )
                        }
                        // 工具栏 7 图标矢量自绘（形状对齐原版）。
                        CskinVisuals.toolbarIconKind(style)?.let { kind ->
                            return CskinToolbarChip("", true, color, iconKind = kind)
                        }
                        val glyph = CskinVisuals.glyphFor(style)
                            ?: return CskinToolbarChip("", true, ink(dark))
                        return CskinToolbarChip(glyph, true, color)
                    }
                    CskinStyleType.TEXT -> {
                        val raw = style.text?.takeIf { it.isNotBlank() }
                            ?: continue
                        // $rimeSchemaName 替换当前方案名；未知 $ 记号
                        // 不原文上屏，跳过该层找下一前景。
                        if (raw.startsWith("$") && !containsPeerVariable(raw)) {
                            continue
                        }
                        val text = resolveSchemaNameVariable(raw, schemeName)
                        if (text.isBlank()) continue
                        return CskinToolbarChip(text, false, ink(dark))
                    }
                    else -> Unit
                }
            }
            return CskinToolbarChip("", false, ink(dark))
        }

        fun defaultCandidateMenuItems(): List<CandidateMenuItem> = listOf(
            CandidateMenuItem("选定", CandidateMenuAction.SELECT),
            CandidateMenuItem("复制", CandidateMenuAction.COPY),
            CandidateMenuItem("遗忘", CandidateMenuAction.FORGET),
        )
    }
}

/**
 * 工具栏矢量图标（对照原版形状自绘）：六边形 / # / 椭圆滑块 /
 * 终端 / 空心心 / 剪贴板放大镜 / 收起箭头。线宽圆头，居中 24dp。
 */
class CskinToolbarIconView(
    context: Context,
    private val kind: String,
    private val colorArgb: Int,
) : View(context) {

    private val paint = android.graphics.Paint(
        android.graphics.Paint.ANTI_ALIAS_FLAG,
    ).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
        color = colorArgb
    }
    private val fill = android.graphics.Paint(
        android.graphics.Paint.ANTI_ALIAS_FLAG,
    ).apply {
        style = android.graphics.Paint.Style.FILL
        color = colorArgb
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val minW = (44f * d).toInt()
        val minH = (CskinPanelRenderer.PANEL_BAR_HEIGHT_DP * d).toInt()
        setMeasuredDimension(
            resolveSize(minW, widthMeasureSpec),
            resolveSize(minH, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val d = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val s = 24f * d
        val cx = width / 2f
        val cy = height / 2f
        val l = cx - s / 2f
        val t = cy - s / 2f
        paint.strokeWidth = 1.8f * d
        fun x(f: Float) = l + s * f
        fun y(f: Float) = t + s * f
        when (kind) {
            "hexagon" -> {
                val path = android.graphics.Path()
                for (i in 0..5) {
                    val a = Math.toRadians(60.0 * i)
                    val px = cx + (s * 0.42f * kotlin.math.cos(a)).toFloat()
                    val py = cy + (s * 0.42f * kotlin.math.sin(a)).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                canvas.drawPath(path, paint)
            }
            "hash" -> {
                canvas.drawLine(x(0.38f), y(0.12f), x(0.32f), y(0.88f), paint)
                canvas.drawLine(x(0.68f), y(0.12f), x(0.62f), y(0.88f), paint)
                canvas.drawLine(x(0.14f), y(0.38f), x(0.86f), y(0.38f), paint)
                canvas.drawLine(x(0.14f), y(0.64f), x(0.86f), y(0.64f), paint)
            }
            "toggle" -> {
                canvas.drawRoundRect(
                    x(0.06f), y(0.28f), x(0.94f), y(0.72f),
                    s * 0.22f, s * 0.22f, paint,
                )
                canvas.drawCircle(x(0.72f), cy, s * 0.13f, fill)
            }
            "terminal" -> {
                canvas.drawRoundRect(
                    x(0.08f), y(0.18f), x(0.92f), y(0.82f),
                    s * 0.12f, s * 0.12f, paint,
                )
                val path = android.graphics.Path().apply {
                    moveTo(x(0.28f), y(0.36f))
                    lineTo(x(0.46f), y(0.5f))
                    lineTo(x(0.28f), y(0.64f))
                }
                canvas.drawPath(path, paint)
                canvas.drawLine(x(0.54f), y(0.66f), x(0.74f), y(0.66f), paint)
            }
            "heart" -> {
                val path = android.graphics.Path().apply {
                    moveTo(cx, y(0.86f))
                    cubicTo(x(0.08f), y(0.58f), x(0.14f), y(0.16f), x(0.34f), y(0.16f))
                    cubicTo(x(0.44f), y(0.16f), x(0.5f), y(0.24f), cx, y(0.32f))
                    cubicTo(x(0.5f), y(0.24f), x(0.56f), y(0.16f), x(0.66f), y(0.16f))
                    cubicTo(x(0.86f), y(0.16f), x(0.92f), y(0.58f), cx, y(0.86f))
                    close()
                }
                canvas.drawPath(path, paint)
            }
            "clipboardSearch" -> {
                canvas.drawRoundRect(
                    x(0.18f), y(0.12f), x(0.72f), y(0.88f),
                    s * 0.1f, s * 0.1f, paint,
                )
                canvas.drawRoundRect(
                    x(0.34f), y(0.06f), x(0.56f), y(0.2f),
                    s * 0.06f, s * 0.06f, paint,
                )
                canvas.drawCircle(x(0.62f), y(0.62f), s * 0.17f, paint)
                canvas.drawLine(x(0.74f), y(0.74f), x(0.9f), y(0.9f), paint)
            }
            "chevronDown" -> {
                val path = android.graphics.Path().apply {
                    moveTo(x(0.2f), y(0.36f))
                    lineTo(cx, y(0.64f))
                    lineTo(x(0.8f), y(0.36f))
                }
                canvas.drawPath(path, paint)
            }
        }
    }
}
