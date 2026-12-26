// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.jobeen.hime.input.keyboard.impl.CskinFloatType
import com.jobeen.hime.input.keyboard.impl.CskinFloatingPanelHost
import com.jobeen.hime.input.keyboard.impl.CskinFloatingSpec
import com.jobeen.hime.input.keyboard.impl.CskinKeyAction
import com.jobeen.hime.input.keyboard.impl.CskinLayoutKeyboard
import com.jobeen.hime.input.keyboard.impl.isAllowedCskinOpenUrl
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.panel.CskinPanelRenderer
import com.jobeen.hime.input.panel.CskinToolbarSymbol
import com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument
import com.jobeen.hime.skin.model.CandidateMenuAction
import com.jobeen.hime.skin.model.CandidateMenuItem
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.runtime.CskinInputState
import kotlin.math.roundToInt

/**
 * CSKIN 宿主通电路由（最小窗口接线）：只决定挂/卸/派发，
 * 渲染复用既有宿主（[CskinLayoutKeyboard] / [CskinPanelRenderer] /
 * [CskinFloatingPanelHost]），不重写 Parser/Evaluator/Importer。
 * 非 CSKIN 来源恒走原键盘/原面板路径，本文件不介入。
 */

/** 挂载路由键：皮肤 + 布局页 + 深浅 + 键盘类型，任一变化即 UPDATE。 */
data class CskinMountRoute(
    val skinId: String,
    val stem: String,
    val dark: Boolean,
    val type: String,
)

enum class CskinMountTransition { MOUNT, UPDATE, UNMOUNT, NONE }

/** 挂载状态机：窗口层按转移做 View 挂/卸，单测验转移本身。 */
class CskinMountState {
    var current: CskinMountRoute? = null
        private set
    val isMounted: Boolean get() = current != null

    fun sync(next: CskinMountRoute?): CskinMountTransition {
        val prev = current
        current = next
        return when {
            prev == null && next == null -> CskinMountTransition.NONE
            prev == null -> CskinMountTransition.MOUNT
            next == null -> CskinMountTransition.UNMOUNT
            prev == next -> CskinMountTransition.NONE
            else -> CskinMountTransition.UPDATE
        }
    }
}

/** 悬浮宿主拉起/关闭状态机（floatKeyboardType 往返切换）。 */
class CskinFloatState {
    var showing: Boolean = false
        private set
    var spec: CskinFloatingSpec? = null
        private set

    /** 切换显示态，返回切换后的 showing；拉起时记录规格。 */
    fun toggle(newSpec: CskinFloatingSpec): Boolean {
        showing = !showing
        if (showing) spec = newSpec
        return showing
    }

    fun hide() {
        showing = false
    }
}

/** CSKIN 归一动作 → 窗口派发结果。 */
sealed interface CskinDispatch {
    data class Key(val action: KeyboardAction) : CskinDispatch
    data class Float(val type: CskinFloatType) : CskinDispatch
    data class OpenUrl(val url: String) : CskinDispatch
    data object Blocked : CskinDispatch
    data object None : CskinDispatch
}

object CskinHostRouting {

    /** 面板条区高度守门：CSKIN 挂载时恒 48dp，不吃皮肤声明条高。 */
    fun panelBarHeightPx(density: Float): Int {
        val d = density.takeIf { it.isFinite() && it > 0f } ?: 1f
        return (CskinPanelRenderer.PANEL_BAR_HEIGHT_DP * d).roundToInt()
    }

    /**
     * 当前键盘类型 → CSKIN config 类型；无对应页的类型
     * （表情/工具板）返回 null，不挂载、走原键盘。
     */
    fun cskinTypeFor(keyboardType: String?): String? = when (keyboardType) {
        "pinyin", "temp_pinyin" -> "pinyin"
        "alphabetic", "symbolic" -> "alphabetic"
        "numeric", "numberPad" -> "numeric"
        else -> null
    }

    fun shouldMount(source: SkinSource?, keyboardType: String?): Boolean =
        source == SkinSource.CSKIN && cskinTypeFor(keyboardType) != null

    /**
     * 渲染器分发口径（路由日志与端到端测试共用同一判定）：
     * 激活源 CSKIN 且键盘类型有 CSKIN 页 → 新渲染器，其余 legacy。
     */
    fun rendererNames(source: SkinSource?, keyboardType: String?): Pair<String, String> =
        if (shouldMount(source, keyboardType)) {
            "CskinLayoutKeyboard" to "CskinPanelRenderer"
        } else {
            "legacy" to "legacy"
        }

    /** 状态刷新口径：大小写/输入中/选项/皮肤态一次组装喂宿主。 */
    fun inputState(
        uppercased: Boolean = false,
        capsLocked: Boolean = false,
        preediting: Boolean = false,
        activeOptions: Set<String> = emptySet(),
        skinStates: Map<String, String> = emptyMap(),
        returnKeyType: Int? = null,
        returnKeyLabel: String = "换行",
    ): CskinInputState = CskinInputState(
        activeOptions = activeOptions,
        returnKeyType = returnKeyType,
        returnKeyLabel = returnKeyLabel,
        hasText = preediting,
        preediting = preediting,
        uppercased = uppercased,
        capsLocked = capsLocked,
        skinStates = skinStates,
    )

    /** 候选点击序号守门：表外序号安全丢弃。 */
    fun candidateIndexOrNull(index: Int, size: Int): Int? =
        index.takeIf { it in 0 until size }

    /** horizontalSymbols 安全空实现：不注入符号条，工具栏只渲染声明单元格。 */
    fun toolbarSymbols(): List<CskinToolbarSymbol> = emptyList()

    /**
     * candidateContextMenu 安全空实现：只有「选定」派发，
     * 复制/遗忘无对应通道时安全丢弃（不崩、不误上屏）。
     */
    fun candidateMenuDispatch(item: CandidateMenuItem): CandidateMenuAction? =
        item.action.takeIf { it == CandidateMenuAction.SELECT }

    /**
     * 归一动作派发：命令映射与转换器 stringAction 同表
     * （backspace/enter/space/shift/tab/dismissKeyboard/
     * nextKeyboard/returnLast/returnPrimary/settings），
     * keyboardType 按转换器 normalize 口径，floatKeyboardType
     * 拉悬浮宿主，openURL 只放行 https（双重守门）。
     */
    fun dispatch(action: CskinKeyAction): CskinDispatch = when (action) {
        is CskinKeyAction.Text ->
            CskinDispatch.Key(KeyboardAction.KeySequenceAction(action.text))
        is CskinKeyAction.OpenUrl ->
            if (isAllowedCskinOpenUrl(action.url)) {
                CskinDispatch.OpenUrl(action.url)
            } else {
                CskinDispatch.Blocked
            }
        is CskinKeyAction.Blocked -> CskinDispatch.Blocked
        CskinKeyAction.None -> CskinDispatch.None
        is CskinKeyAction.Command -> dispatchCommand(action.name, action.value)
    }

    private fun dispatchCommand(name: String, value: String?): CskinDispatch =
        when (name) {
            "floatKeyboardType" ->
                CskinDispatch.Float(CskinFloatingSpec.typeForActionValue(value))
            "keyboardType" -> when (value) {
                "pinyin", "pinyin26", "pinyin_fixed26", "pinyin9" ->
                    CskinDispatch.Key(KeyboardAction.SwitchKeyboardTypeAction("pinyin"))
                "alphabetic", "alphabetic26" ->
                    CskinDispatch.Key(KeyboardAction.SwitchKeyboardTypeAction("alphabetic"))
                "numeric", "calculator" ->
                    CskinDispatch.Key(KeyboardAction.SwitchKeyboardTypeAction("numeric"))
                "symbolic", "symbolics", "fuhao" ->
                    CskinDispatch.Key(KeyboardAction.SwitchKeyboardTypeAction("symbolic"))
                "emoji", "emojis", "kaomoji" ->
                    CskinDispatch.Key(KeyboardAction.SwitchKeyboardTypeAction("emojis"))
                // panel 类型无键盘页对应：拉悬浮面板（与工具栏菜单同路）。
                "panel" -> CskinDispatch.Float(CskinFloatType.PANEL)
                else -> CskinDispatch.None
            }
            "backspace" -> CskinDispatch.Key(KeyboardAction.BackspaceAction)
            "enter" -> CskinDispatch.Key(KeyboardAction.ReturnAction())
            "space" -> CskinDispatch.Key(KeyboardAction.SpaceAction)
            "shift" -> CskinDispatch.Key(KeyboardAction.CapsAction)
            "tab" -> CskinDispatch.Key(KeyboardAction.AppKeyEventAction(61))
            "dismissKeyboard", "#收起键盘" ->
                CskinDispatch.Key(KeyboardAction.HideKeyboardAction)
            "#RimeSwitcher", "#方案切换" ->
                CskinDispatch.Key(KeyboardAction.ShowInputMethodPickerAction)
            "shortcut", "shortcutCommand" -> dispatchShortcut(value)
            "nextKeyboard" -> CskinDispatch.Key(KeyboardAction.LangSwitchAction)
            "returnLastKeyboard" -> CskinDispatch.Key(KeyboardAction.ReturnLastAction)
            "returnPrimaryKeyboard" ->
                CskinDispatch.Key(KeyboardAction.ReturnPrimaryAction)
            "settings" -> CskinDispatch.Key(KeyboardAction.SettingsAction)
            "symbol" -> value?.let {
                CskinDispatch.Key(KeyboardAction.LiteralCommitAction(it))
            } ?: CskinDispatch.None
            "character" -> value?.let {
                CskinDispatch.Key(KeyboardAction.KeySequenceAction(it))
            } ?: CskinDispatch.None
            else -> CskinDispatch.None
        }

    /** # 快捷指令 → Hime 现有动作（方案菜单/收起/性能/剪贴板等）。 */
    private fun dispatchShortcut(value: String?): CskinDispatch =
        when (value) {
            "#RimeSwitcher", "#方案切换" ->
                CskinDispatch.Key(KeyboardAction.ShowInputMethodPickerAction)
            "#收起键盘", "dismissKeyboard" ->
                CskinDispatch.Key(KeyboardAction.HideKeyboardAction)
            "#keyboardPerformance" ->
                CskinDispatch.Key(KeyboardAction.ShowPerformanceAction)
            "#showPasteboardView" ->
                CskinDispatch.Key(KeyboardAction.ShowPasteboardAction)
            "#showPhraseView" ->
                CskinDispatch.Key(KeyboardAction.ShowPhraseViewAction)
            "#toggleScriptView", "#toggleCommandView" ->
                CskinDispatch.Key(KeyboardAction.ToggleCommandViewAction)
            "#keyboardMenu" ->
                CskinDispatch.Key(KeyboardAction.KeyboardMenuAction)
            "#candidatesBarStateToggle", "#toggleCandidates" ->
                CskinDispatch.Key(KeyboardAction.CandidatesBarToggleAction)
            "#简繁切换" ->
                CskinDispatch.Key(KeyboardAction.ToggleTraditionalAction)
            "#toggleFloatingKeyboard" ->
                CskinDispatch.Key(KeyboardAction.ToggleFloatingAction)
            "#toggleSplitKeyboard", "#toggleSplitState" ->
                CskinDispatch.Key(KeyboardAction.ToggleSplitAction)
            "#次选上屏" ->
                CskinDispatch.Key(KeyboardAction.SelectCandidateIndexAction(1))
            else -> CskinDispatch.None
        }
}

/**
 * 窗口层 View 宿主：按 [CskinMountState] 转移把既有三宿主
 * 挂进 kbHost / 卸下恢复原键盘与原面板。主键盘插在背景层
 * 之上（与 addKeyboardView 同层），面板紧贴原面板之后，
 * 悬浮宿主置顶。原键盘/原面板只改可见性，不销毁不重建。
 */
class CskinHostViews(
    private val context: Context,
    private val onAction: (String, CskinKeyAction) -> Unit,
    private val onCandidate: (Int, String) -> Unit,
    private val onCandidateMenu: (Int, String, CandidateMenuItem) -> Unit,
) {
    val mountState = CskinMountState()
    val floatState = CskinFloatState()

    var keyboardView: CskinLayoutKeyboard? = null
        private set
    var panelView: CskinPanelRenderer? = null
        private set
    var floatView: CskinFloatingPanelHost? = null
        private set

    val isMounted: Boolean get() = mountState.isMounted

    private var scrimView: View? = null
    private var lastState: CskinInputState? = null
    private var lastCandidates: List<String>? = null

    /** 度量/布局通用循环须跳过的视图（面板/悬浮走显式矩形）。 */
    fun isPanelOrFloat(view: View): Boolean =
        view === panelView || view === floatView

    /**
     * 同步挂载：route 为 null（非 CSKIN/无文档）即卸载并恢复
     * 原键盘/原面板可见；route 非空挂载或更新文档与状态。
     */
    fun sync(
        host: FrameLayout,
        originalKeyboard: View?,
        originalPanel: View,
        route: CskinMountRoute?,
        keyboardDocument: CskinLayoutDocument?,
        panelDocument: CskinLayoutDocument?,
        snapshot: SkinSnapshot?,
        state: CskinInputState,
        dark: Boolean = false,
        schemeName: String = "",
    ): CskinMountTransition {
        val effectiveRoute =
            if (route != null && keyboardDocument != null) route else null
        val transition = mountState.sync(effectiveRoute)
        if (effectiveRoute == null || keyboardDocument == null) {
            unmount(host, originalKeyboard, originalPanel)
            return transition
        }
        val keyboard = keyboardView ?: CskinLayoutKeyboard(
            context, keyboardDocument, snapshot, onAction, dark, schemeName,
        ).also { keyboardView = it }
        keyboard.updateAppearance(dark, schemeName)
        if (transition != CskinMountTransition.NONE) {
            keyboard.updateDocument(keyboardDocument)
        }
        if (transition != CskinMountTransition.NONE || state != lastState) {
            keyboard.updateState(state)
        }
        if (keyboard.parent !== host) {
            (keyboard.parent as? ViewGroup)?.removeView(keyboard)
            // 与 addKeyboardView 同层：背景渲染/视频两层之上。
            host.addView(
                keyboard, 2.coerceAtMost(host.childCount),
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        keyboard.visibility = View.VISIBLE
        originalKeyboard?.visibility = View.GONE

        val panelDoc = panelDocument ?: keyboardDocument
        val panel = panelView ?: CskinPanelRenderer(
            context, panelDoc, onAction, onCandidate, onCandidateMenu, dark,
            schemeName,
        ).also { panelView = it }
        panel.updateDark(dark)
        panel.updateSchemeName(schemeName)
        if (transition != CskinMountTransition.NONE) {
            panel.updateDocument(panelDoc)
            // horizontalSymbols/candidateContextMenu 安全空实现。
            panel.setToolbarSymbols(CskinHostRouting.toolbarSymbols())
            panel.setCandidateMenuItems(emptyList())
        }
        if (transition != CskinMountTransition.NONE || state != lastState) {
            panel.updateState(state)
        }
        lastState = state
        if (panel.parent !== host) {
            (panel.parent as? ViewGroup)?.removeView(panel)
            val index = (host.indexOfChild(originalPanel) + 1)
                .coerceIn(0, host.childCount)
            host.addView(
                panel, index,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        panel.visibility = View.VISIBLE
        originalPanel.visibility = View.GONE
        return transition
    }

    private fun unmount(
        host: FrameLayout,
        originalKeyboard: View?,
        originalPanel: View,
    ) {
        lastState = null
        lastCandidates = null
        keyboardView?.let { host.removeView(it) }
        panelView?.let { host.removeView(it) }
        hideFloat(host)
        originalKeyboard?.visibility = View.VISIBLE
        originalPanel.visibility = View.VISIBLE
    }

    /** 大小写/输入中/分体等状态变化时刷新已挂宿主（未挂载无操作）。 */
    fun updateState(state: CskinInputState) {
        if (!isMounted || state == lastState) return
        lastState = state
        keyboardView?.updateState(state)
        panelView?.updateState(state)
    }

    fun setCandidates(candidates: List<String>) {
        if (!isMounted || candidates == lastCandidates) return
        lastCandidates = candidates
        panelView?.setCandidates(candidates)
    }

    /**
     * floatKeyboardType 拉起/关闭悬浮宿主：内容为面板或键盘
     * 文档的既有宿主，规格取文档 floatTargetScale/alpha/locked。
     * 返回切换后的 showing。
     */
    fun toggleFloat(
        host: FrameLayout,
        document: CskinLayoutDocument,
        type: CskinFloatType,
        snapshot: SkinSnapshot?,
        state: CskinInputState,
        dark: Boolean = false,
        schemeName: String = "",
    ): Boolean {
        val spec = CskinFloatingSpec.fromDocument(document, type)
        val showing = floatState.toggle(spec)
        if (!showing) {
            floatView?.let { host.removeView(it) }
            scrimView?.let { host.removeView(it) }
            return false
        }
        val floatHost = floatView ?: CskinFloatingPanelHost(context, spec)
            .also { floatView = it }
        floatHost.updateSpec(spec)
        // 悬浮面板页（PanelPortrait）走布局键盘：2×4 共 8 格
        // 等宽不删格，图标/文字按声明 center 落位；不支持的
        // 深链格保留为等宽占位（动作映射到 Hime 页或安全丢弃）。
        val panel = type == CskinFloatType.PANEL
        val content: View = CskinLayoutKeyboard(
            context, document, snapshot, onAction, dark, schemeName,
            fillHeight = panel,
        ).also { it.updateState(state) }
        floatHost.setContent(content)
        val panelLayoutParams = if (panel && host.width > 0 && host.height > 0) {
            val density = context.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
            // PanelPortrait 默认缩放（x=0.8, y=0.6），并保底避免第 2 行裁切。
            val targetW = (host.width * 0.8f).roundToInt()
                .coerceAtLeast((280f * density).roundToInt().coerceAtMost(host.width))
            val targetH = (host.height * 0.6f).roundToInt()
                .coerceAtLeast((160f * density).roundToInt().coerceAtMost(host.height))
            FrameLayout.LayoutParams(targetW, targetH).apply { gravity = Gravity.CENTER }
        } else {
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ).apply { if (panel) gravity = Gravity.CENTER }
        }
        if (panel) {
            // 不透明底 + 深遮罩 + 居中锁定：防透字/偏移/误拖/裁切第 2 行。
            floatHost.setBackgroundColor(
                if (dark) 0xFF1C1C1E.toInt() else 0xFFD1D4D9.toInt(),
            )
            floatHost.translationX = 0f
            floatHost.translationY = 0f
            floatHost.isClickable = true
            val scrim = scrimView ?: View(context).also { scrimView = it }
            scrim.setBackgroundColor(0x88000000.toInt())
            scrim.setOnClickListener { hideFloat(host) }
            if (scrim.parent !== host) {
                (scrim.parent as? ViewGroup)?.removeView(scrim)
                host.addView(
                    scrim,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
            scrim.visibility = View.VISIBLE
            scrim.bringToFront()
        }
        if (floatHost.parent !== host) {
            (floatHost.parent as? ViewGroup)?.removeView(floatHost)
            host.addView(floatHost, panelLayoutParams)
        } else if (panel) {
            floatHost.layoutParams = panelLayoutParams
            floatHost.requestLayout()
        }
        floatHost.visibility = View.VISIBLE
        floatHost.bringToFront()
        host.requestLayout()
        return true
    }

    fun hideFloat(host: FrameLayout) {
        floatState.hide()
        floatView?.let { host.removeView(it) }
        scrimView?.let { host.removeView(it) }
    }
}
