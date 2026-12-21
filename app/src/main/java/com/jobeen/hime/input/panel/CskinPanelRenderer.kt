// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.panel

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import com.jobeen.hime.input.keyboard.impl.CskinActionResolver
import com.jobeen.hime.input.keyboard.impl.CskinKeyAction
import com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument
import com.jobeen.hime.skin.compat.cskin.CskinLayoutNode
import com.jobeen.hime.skin.model.CandidateMenuAction
import com.jobeen.hime.skin.model.CandidateMenuItem
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.skin.runtime.CskinStateEvaluator

/** 工具栏横滑符号项（horizontalSymbols 数据源条目归一形态）。 */
data class CskinToolbarSymbol(
    val label: String,
    val action: Any? = null,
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
) : LinearLayout(context) {

    private val density: Float =
        resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
    private val toolbarRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val candidateRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private var state: CskinInputState = CskinInputState()
    private var symbols: List<CskinToolbarSymbol> = emptyList()
    private var menuItems: List<CandidateMenuItem> = defaultCandidateMenuItems()

    init {
        orientation = VERTICAL
        addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(toolbarRow)
            },
            // 条区高度走 Hime 普通口径 48dp（M-R4：皮肤声明的条高
            // 只在转换层折算总高百分比，不作运行时条区配置）。
            LayoutParams(LayoutParams.MATCH_PARENT, (PANEL_BAR_HEIGHT_DP * density).toInt()),
        )
        addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(candidateRow)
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
        toolbarRow.removeAllViews()
        for (name in toolbarCellNames(document)) {
            val button = document.buttons[name] ?: continue
            val effective = CskinStateEvaluator.effectiveOverride(button, state)
            val label = effective.foregroundStyles.orEmpty()
                .mapNotNull { document.styles[it]?.text }
                .firstOrNull() ?: name
            toolbarRow.addView(chip(label) {
                onToolbarAction(name, CskinActionResolver.resolve(button, state))
            })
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
        /** 面板条区高度（dp），与普通候选条口径一致。 */
        const val PANEL_BAR_HEIGHT_DP: Float = 48f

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

        fun defaultCandidateMenuItems(): List<CandidateMenuItem> = listOf(
            CandidateMenuItem("选定", CandidateMenuAction.SELECT),
            CandidateMenuItem("复制", CandidateMenuAction.COPY),
            CandidateMenuItem("遗忘", CandidateMenuAction.FORGET),
        )
    }
}
