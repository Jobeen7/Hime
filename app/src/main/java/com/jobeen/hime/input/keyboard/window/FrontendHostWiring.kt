package com.jobeen.hime.input.keyboard.window

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.isGone
import com.jobeen.hime.input.keyboard.impl.FrontendBarView
import com.jobeen.hime.input.keyboard.impl.FrontendCandidate
import com.jobeen.hime.input.keyboard.impl.FrontendInputState
import com.jobeen.hime.input.keyboard.impl.FrontendLayoutKeyboard
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.frontend.FrontendLayoutStore
import com.jobeen.hime.skin.frontend.ThemeOverrides

/**
 * 前端布局宿主：字母/拼音/数字类型挂 JSON 布局键盘 +
 * 前端工具栏/候选栏，覆盖内置键盘与面板条区；其余类型
 * （符号/表情/面板等）走内置路径，面板条区恢复。
 * 面板覆盖层（剪贴板/菜单/文本编辑/候选网格）仍由宿主
 * 面板提供，工具栏按钮经回调进入同一动作通道。
 */
class FrontendHostViews(
    private val context: Context,
    private val onAction: (KeyboardAction) -> Unit,
    private val onSwitchType: (String) -> Unit,
    private val onAppCommand: (String, String) -> Unit = { _, _ -> },
    private val onCandidateIndex: (Int) -> Unit = {},
    private val onExpandCandidates: () -> Unit = {},
    private val onToolbarButton: (String) -> Unit = {},
) {
    private var keyboardView: FrontendLayoutKeyboard? = null
    var barView: FrontendBarView? = null
        private set
    private var hiddenView: View? = null
    private var hiddenPanel: View? = null
    val isMounted: Boolean get() = keyboardView != null

    fun sync(
        kbHost: FrameLayout,
        currentKeyboard: View?,
        type: String,
        dark: Boolean,
        state: FrontendInputState,
        panelView: View? = null,
    ): Boolean {
        val layoutForType = when (type) {
            "alphabetic", "pinyin", "pinyin9", "pinyin14" -> "default"
            "numeric", "numberPad" -> "numpad"
            else -> null
        }
        if (layoutForType == null) { unmount(kbHost); return false }
        val doc = FrontendLayoutStore.activeDocument(context) ?: run {
            unmount(kbHost); return false
        }
        val existing = keyboardView
        if (existing == null) {
            val theme = ThemeOverrides.fromDocument(doc, dark)
            val bar = FrontendBarView(
                context,
                FrontendLayoutStore.activeToolbar(context),
                theme,
                dark,
                onToolbarButton = { id -> handleToolbarButton(id) },
                onCandidate = onCandidateIndex,
                onExpandCandidates = onExpandCandidates,
                onPageCandidates = { backward ->
                    onAction(KeyboardAction.PageCandidatesAction(backward))
                },
            )
            kbHost.addView(
                bar,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            barView = bar
            val view = FrontendLayoutKeyboard(
                context, doc, FrontendLayoutStore.activePopup(context), dark,
                onAction, onSwitchType,
                onAppCommand = { command, argument ->
                    handleAppCommand(command, argument)
                },
            )
            view.showLayout(layoutForType)
            view.selectForSchema(state.schemaId, state.schemaName)
            view.setState(state)
            kbHost.addView(
                view,
                2.coerceAtMost(kbHost.childCount),
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            keyboardView = view
        } else {
            if (existing.currentLayoutId() != layoutForType &&
                doc.layouts.containsKey(layoutForType)
            ) existing.showLayout(layoutForType)
            existing.setState(state)
        }
        if (currentKeyboard != null && currentKeyboard !== keyboardView) {
            currentKeyboard.isGone = true
            hiddenView = currentKeyboard
        }
        if (panelView != null && panelView !== barView) {
            panelView.isGone = true
            hiddenPanel = panelView
        }
        return true
    }

    private fun handleToolbarButton(id: String) {
        when (id) {
            "keyboard_tools" -> barView?.setExpanded(true, "keyboard_tools")
            "rime_switches" -> onAppCommand("expand_switches", "true")
            "schema" -> onAppCommand("schema_list", "")
            "deploy" -> onAction(KeyboardAction.RimeDeployAction)
            "settings" -> onAction(KeyboardAction.SettingsAction)
            "clipboard" -> onAction(KeyboardAction.ShowPasteboardAction)
            "text_services" -> onAppCommand("text_editor", "")
            "hide_keyboard" -> onAction(KeyboardAction.HideKeyboardAction)
            "theme" -> onAppCommand("theme", "")
            "size" -> onAppCommand("keyboard_adjust_start", "")
            "one_hand" -> onAppCommand("one_handed", "")
            "split_keyboard" -> onAction(KeyboardAction.ToggleSplitAction)
            else -> onToolbarButton(id)
        }
    }

    private fun handleAppCommand(command: String, argument: String) {
        when (command) {
            "expand_toolbar" -> barView?.setExpanded(
                true, argument.takeIf { it.isNotEmpty() },
            )
            "collapse_toolbar" -> barView?.setExpanded(false)
            "toggle_toolbar_container" -> {
                val bar = barView
                if (bar != null && bar.isExpanded()) bar.setExpanded(false)
                else bar?.setExpanded(true, argument.takeIf { it.isNotEmpty() })
            }
            "editor_select_step" -> {
                // 选区步进经宿主命令通道（方向参数原样传递）
                onAppCommand(command, argument)
            }
            else -> onAppCommand(command, argument)
        }
    }

    fun setCandidates(
        list: List<FrontendCandidate>,
        highlightedIndex: Int,
        hasMore: Boolean,
        preedit: String,
    ) {
        barView?.setCandidates(list, highlightedIndex, hasMore, preedit)
    }

    fun updateState(state: FrontendInputState) {
        keyboardView?.setState(state)
    }

    /** 条区布局：占面板条区矩形（宿主 layoutKb 调用）。 */
    fun layoutBar(left: Int, top: Int, right: Int, bottom: Int) {
        barView?.layout(left, top, right, bottom)
    }

    fun measureBar(widthPx: Int, heightPx: Int) {
        barView?.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
    }

    fun unmount(kbHost: FrameLayout) {
        keyboardView?.let { kbHost.removeView(it) }
        keyboardView = null
        barView?.let { kbHost.removeView(it) }
        barView = null
        hiddenView?.isGone = false
        hiddenView = null
        hiddenPanel?.isGone = false
        hiddenPanel = null
    }
}
