// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

import android.content.Context
import android.graphics.drawable.GradientDrawable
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
import com.jobeen.hime.input.keyboard.key.CskinBackdropBlur
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.panel.CskinPanelRenderer
import com.jobeen.hime.input.panel.CskinToolbarSymbol
import com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument
import com.jobeen.hime.skin.compat.cskin.applyAlphaMultiplier
import com.jobeen.hime.skin.model.CandidateMenuAction
import com.jobeen.hime.skin.model.CandidateMenuItem
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.runtime.CskinInputState
import kotlin.math.roundToInt

data class CskinMountRoute(
    val skinId: String,
    val stem: String,
    val dark: Boolean,
    val type: String,
)

enum class CskinMountTransition { MOUNT, UPDATE, UNMOUNT, NONE }

class CskinMountState {
    private var current: CskinMountRoute? = null
    val isMounted: Boolean get() = current != null // 宿主兼容面

    fun sync(next: CskinMountRoute?): CskinMountTransition {
        val prev = current
        current = next
        return when {
            prev == null && next == null -> CskinMountTransition.NONE
            prev == null && next != null -> CskinMountTransition.MOUNT
            prev != null && next == null -> CskinMountTransition.UNMOUNT
            prev == next -> CskinMountTransition.NONE
            else -> CskinMountTransition.UPDATE
        }
    }
}

class CskinFloatState {
    private var activeSpec: CskinFloatingSpec? = null
    val showing: Boolean get() = activeSpec != null // 宿主兼容面
    val spec: CskinFloatingSpec? get() = activeSpec

    fun toggle(newSpec: CskinFloatingSpec): Boolean {
        val showingSame = activeSpec == newSpec
        activeSpec = if (showingSame) null else newSpec
        return !showingSame
    }

    fun hide() {
        activeSpec = null
    }
}

sealed interface CskinDispatch {
    data class Key(val action: KeyboardAction) : CskinDispatch
    data class Float(val type: CskinFloatType) : CskinDispatch
    data class OpenUrl(val url: String) : CskinDispatch
    data object Blocked : CskinDispatch
    data object None : CskinDispatch
}

object CskinHostRouting {

    private const val PANEL_BAR_HEIGHT_DP = 45f

    fun panelBarHeightPx(density: Float): Int =
        (PANEL_BAR_HEIGHT_DP * (density.takeIf { it > 0f } ?: 1f)).roundToInt()

    /** Complete layout routing for 26-key, 9-key, 14-key, alphabetic, symbolic, numeric, and panel. */
    fun cskinTypeFor(keyboardType: String?): String? = when (keyboardType?.trim()?.lowercase()) {
        "pinyin", "temp_pinyin", "pinyin26" -> "pinyin"
        "pinyin9", "t9", "ninekey" -> "pinyin9"
        "pinyin14", "t14", "merged14" -> "pinyin14"
        "alphabetic", "english", "qwerty" -> "alphabetic"
        "symbolic", "symbol", "symbols" -> "symbolic"
        "numeric" -> "numeric"
        "numberpad", "number_pad" -> "numberPad"
        "panel", "floatpanel", "panelportrait" -> "panel"
        else -> null
    }

    fun shouldMount(source: SkinSource?, keyboardType: String?): Boolean =
        source == SkinSource.CSKIN && cskinTypeFor(keyboardType) != null

    fun rendererNames(source: SkinSource?, keyboardType: String?): Pair<String, String> =
        if (shouldMount(source, keyboardType)) {
            "CskinLayoutKeyboard" to "CskinPanelRenderer"
        } else {
            "legacy" to "legacy"
        }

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
        preediting = preediting,
        uppercased = uppercased,
        capsLocked = capsLocked,
        skinStates = skinStates,
    )

    fun candidateIndexOrNull(index: Int, size: Int): Int? =
        if (index in 0 until size) index else null

    /** Zero-arg compatibility overload; prefer [toolbarSymbolsFor] when a document is available. */
    fun toolbarSymbols(): List<CskinToolbarSymbol> = listOf(
        CskinToolbarSymbol("，", mapOf("symbol" to "，")),
        CskinToolbarSymbol("。", mapOf("symbol" to "。")),
        CskinToolbarSymbol("？", mapOf("symbol" to "？")),
        CskinToolbarSymbol("！", mapOf("symbol" to "！")),
    )

    fun toolbarSymbolsFor(document: CskinLayoutDocument): List<CskinToolbarSymbol> =
        if (document.toolbarEntries.isNotEmpty()) {
            document.toolbarEntries.map { CskinToolbarSymbol(label = it.label, action = it.action) }
        } else {
            toolbarSymbols()
        }

    /** Dispatches SELECT, COPY, and FORGET without dropping COPY or FORGET. */
    fun candidateMenuDispatch(item: CandidateMenuItem): CandidateMenuAction? = when (item.action) {
        CandidateMenuAction.SELECT -> CandidateMenuAction.SELECT
        CandidateMenuAction.COPY -> CandidateMenuAction.COPY
        CandidateMenuAction.FORGET -> CandidateMenuAction.FORGET
    }

    fun dispatch(action: CskinKeyAction): CskinDispatch = when (action) {
        is CskinKeyAction.None -> CskinDispatch.None
        is CskinKeyAction.Blocked -> CskinDispatch.Blocked
        is CskinKeyAction.OpenUrl ->
            if (isAllowedCskinOpenUrl(action.url)) CskinDispatch.OpenUrl(action.url)
            else CskinDispatch.Blocked
        is CskinKeyAction.Text -> CskinDispatch.Key(KeyboardAction.KeySequenceAction(action.text))
        is CskinKeyAction.Command -> dispatchCommand(action.name, action.value)
    }

    private fun dispatchCommand(name: String, value: String?): CskinDispatch = when (name) {
        "floatKeyboardType" -> CskinDispatch.Float(CskinFloatingSpec.typeForActionValue(value))
        "#RimeSwitcher", "#方案切换" -> CskinDispatch.Key(KeyboardAction.ShowInputMethodPickerAction)
        "#收起键盘", "dismissKeyboard" -> CskinDispatch.Key(KeyboardAction.HideKeyboardAction)
        "#keyboardPerformance" -> CskinDispatch.Key(KeyboardAction.ShowPerformanceAction)
        "#showPasteboardView" -> CskinDispatch.Key(KeyboardAction.ShowPasteboardAction)
        "#showPhraseView" -> CskinDispatch.Key(KeyboardAction.ShowPhraseViewAction)
        "#toggleScriptView", "#toggleCommandView" -> CskinDispatch.Key(KeyboardAction.ToggleCommandViewAction)
        "#keyboardMenu" -> CskinDispatch.Float(CskinFloatType.PANEL)
        "#candidatesBarStateToggle", "#toggleCandidates" ->
            CskinDispatch.Key(KeyboardAction.CandidatesBarToggleAction)
        "#简繁切换" -> CskinDispatch.Key(KeyboardAction.ToggleTraditionalAction)
        "#toggleFloatingKeyboard" -> CskinDispatch.Key(KeyboardAction.ToggleFloatingAction)
        "#toggleSplitKeyboard", "#toggleSplitState" ->
            CskinDispatch.Key(KeyboardAction.ToggleSplitAction)
        "#次选上屏" -> CskinDispatch.Key(KeyboardAction.SelectCandidateIndexAction(1))
        "backspace" -> CskinDispatch.Key(KeyboardAction.BackspaceAction)
        "space" -> CskinDispatch.Key(KeyboardAction.SpaceAction)
        "enter", "return" -> CskinDispatch.Key(KeyboardAction.ReturnAction())
        "shift" -> CskinDispatch.Key(KeyboardAction.CapsAction)
        "settings" -> CskinDispatch.Key(KeyboardAction.SettingsAction)
        else -> CskinDispatch.None // 未知命令安全丢弃（仓库无通用 Command 动作）
    }
}

class CskinHostViews(
    private val context: Context,
    private val onAction: (String, CskinKeyAction) -> Unit,
    private val onCandidate: (Int, String) -> Unit,
    private val onCandidateMenu: (Int, String, CandidateMenuItem) -> Unit,
) {
    private val mountState = CskinMountState()
    val floatState = CskinFloatState() // 宿主兼容面

    private var keyboardView: CskinLayoutKeyboard? = null
    var panelView: CskinPanelRenderer? = null
        private set
    private var floatHost: CskinFloatingPanelHost? = null
    val floatView: CskinFloatingPanelHost? get() = floatHost // 宿主兼容面
    val isMounted: Boolean get() = mountState.isMounted

    fun isPanelOrFloat(view: View): Boolean = view === panelView || view === floatHost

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
        val transition = mountState.sync(if (keyboardDocument != null) route else null)
        when (transition) {
            CskinMountTransition.UNMOUNT -> {
                keyboardView?.let { host.removeView(it) }
                keyboardView = null
                panelView?.let { (it.parent as? ViewGroup)?.removeView(it) }
                panelView = null
                hideFloat(host)
                originalKeyboard?.visibility = View.VISIBLE
                originalPanel.visibility = View.VISIBLE
            }
            CskinMountTransition.MOUNT, CskinMountTransition.UPDATE -> {
                val kbDoc = keyboardDocument ?: return CskinMountTransition.NONE
                val pnDoc = panelDocument ?: kbDoc

                val kb = keyboardView ?: CskinLayoutKeyboard(
                    context = context,
                    document = kbDoc,
                    snapshot = snapshot,
                    onAction = onAction,
                    dark = dark,
                    schemeName = schemeName,
                ).also {
                    keyboardView = it
                    val insertIndex = 2.coerceAtMost(host.childCount)
                    host.addView(
                        it,
                        insertIndex,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM,
                        ),
                    )
                }
                kb.updateDocument(kbDoc)
                kb.updateAppearance(dark, schemeName)
                kb.updateState(state)
                originalKeyboard?.visibility = View.GONE

                val panelParent = originalPanel.parent as? ViewGroup
                val panel = panelView ?: CskinPanelRenderer(
                    context = context,
                    document = pnDoc,
                    onToolbarAction = onAction,
                    onCandidate = onCandidate,
                    onCandidateMenu = onCandidateMenu,
                    dark = dark,
                    schemeName = schemeName,
                ).also {
                    panelView = it
                    val idx = panelParent?.indexOfChild(originalPanel) ?: -1
                    if (panelParent != null && idx >= 0) {
                        panelParent.addView(
                            it,
                            idx + 1,
                            ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            ),
                        )
                    }
                }
                panel.updateDocument(pnDoc)
                panel.updateDark(dark)
                panel.updateSchemeName(schemeName)
                panel.updateState(state)
                panel.setToolbarSymbols(CskinHostRouting.toolbarSymbolsFor(pnDoc))
                originalPanel.visibility = View.GONE
            }
            CskinMountTransition.NONE -> {
                keyboardView?.updateState(state)
                panelView?.updateState(state)
            }
        }
        return transition
    }

    fun updateState(state: CskinInputState) {
        keyboardView?.updateState(state)
        panelView?.updateState(state)
    }

    fun setCandidates(candidates: List<String>) {
        panelView?.setCandidates(candidates)
    }

    /**
     * Shows or hides the floating panel (`PanelPortrait` 2x4 sheet), respecting
     * the skin's declared background color, alpha, corner radius, and blur
     * rather than hardcoding opaque `#1C1C1E` / `#D1D4D9`.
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
        val density = context.resources.displayMetrics.density
        // 宿主签名适配：仓库 CskinFloatingSpec 用 scaleX/scaleY/alpha/locked（面板恒不透明固定）。
        val spec = CskinFloatingSpec.fromDocument(document, type)
        val shouldShow = floatState.toggle(spec)
        if (!shouldShow) {
            hideFloat(host)
            return false
        }

        hideFloat(host)
        val panelKeyboard = CskinLayoutKeyboard(
            context = context,
            document = document,
            snapshot = snapshot,
            onAction = onAction,
            dark = dark,
            schemeName = schemeName,
            fillHeight = true,
        )
        panelKeyboard.updateState(state)

        val panelBgStyle = (document.panelBackgroundStyleName ?: document.backgroundStyleName)
            ?.let { document.styles[it] }
        val basePanelColor = panelBgStyle?.normalColor
            ?: if (dark) 0xE61C1C1E.toInt() else 0xE6F2F2F7.toInt()
        val effectiveAlpha = (document.floatKeyboardAlpha * (panelBgStyle?.alpha ?: 1f)).coerceIn(0f, 1f)
        val resolvedPanelColor = applyAlphaMultiplier(basePanelColor, effectiveAlpha)
        val cornerPx = (panelBgStyle?.cornerRadius?.takeIf { it > 0f } ?: 16f) * density

        val card = FrameLayout(context).apply {
            val blur = panelBgStyle?.blur ?: document.blur
            if (blur != null && blur.enabled) {
                CskinBackdropBlur.apply(
                    host = this,
                    blurConfig = blur,
                    tintFallbackColor = resolvedPanelColor,
                    cornerRadiusPx = cornerPx,
                )
            } else {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = cornerPx
                    setColor(resolvedPanelColor)
                }
            }
            clipToOutline = true
            elevation = 8f * density
            addView(
                panelKeyboard,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        // 宿主签名适配：仓库 CskinFloatingPanelHost(context, spec)，card 作子视图挂入。
        val container = CskinFloatingPanelHost(context, spec).apply {
            addView(
                card,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        floatHost = container
        host.addView(
            container,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        return true
    }

    fun hideFloat(host: FrameLayout) {
        floatState.hide()
        floatHost?.let { host.removeView(it) }
        floatHost = null
    }
}
