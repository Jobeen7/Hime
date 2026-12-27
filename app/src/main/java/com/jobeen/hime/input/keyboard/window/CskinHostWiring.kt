// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.jobeen.hime.input.keyboard.impl.CskinFloatType
import com.jobeen.hime.input.keyboard.impl.CskinFloatingPanelHost
import com.jobeen.hime.input.keyboard.impl.CskinFloatingSpec
import com.jobeen.hime.input.keyboard.impl.CskinKeyAction
import com.jobeen.hime.input.keyboard.impl.CskinLayoutKeyboard
import com.jobeen.hime.input.keyboard.impl.isAllowedCskinOpenUrl
import com.jobeen.hime.input.keyboard.key.CskinBackdropBlur
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.panel.CskinPanelRenderer
import com.jobeen.hime.input.panel.CskinPreeditColors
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
    val isMounted: Boolean get() = current != null // 宿主适配面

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
    val showing: Boolean get() = activeSpec != null // 宿主适配面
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

    const val PANEL_BAR_HEIGHT_DP = 45f

    fun panelBarHeightPx(density: Float): Int =
        if (density <= 0f) PANEL_BAR_HEIGHT_DP.roundToInt()
        else (PANEL_BAR_HEIGHT_DP * density).roundToInt().coerceAtLeast(1)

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

    fun candidateMenuDispatch(item: CandidateMenuItem): CandidateMenuAction? = when (item.action) {
        CandidateMenuAction.SELECT -> CandidateMenuAction.SELECT
        CandidateMenuAction.COPY -> CandidateMenuAction.COPY
        CandidateMenuAction.FORGET -> CandidateMenuAction.FORGET
    }

    /** Route label for diagnostics when showing the `PanelPortrait` floating menu. */
    fun panelPortraitRouteLog(stem: String = "PanelPortrait"): String =
        "[CskinRoute] panel_renderer renderer=CskinLayoutKeyboard node=panel_portrait_show stem=$stem"

    fun preeditColorsFor(document: CskinLayoutDocument, dark: Boolean): CskinPreeditColors =
        CskinPanelRenderer.preeditColorsFor(document, dark)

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
        "keyboardType" -> {
            val target = cskinTypeFor(value) ?: value ?: "pinyin"
            CskinDispatch.Key(KeyboardAction.SwitchKeyboardTypeAction(target))
        }
        "alphabeticButton", "englishButton" ->
            CskinDispatch.Key(KeyboardAction.SwitchKeyboardTypeAction("alphabetic"))
        "numericButton", "numberButton" ->
            CskinDispatch.Key(KeyboardAction.SwitchKeyboardTypeAction("numeric"))
        "pinyinButton" ->
            CskinDispatch.Key(KeyboardAction.SwitchKeyboardTypeAction("pinyin"))
        "floatKeyboardType" -> CskinDispatch.Float(
            if (value == "panel") CskinFloatType.PANEL else CskinFloatType.KEYBOARD,
        )
        "#RimeSwitcher", "#方案切换" -> CskinDispatch.Key(KeyboardAction.ShowInputMethodPickerAction)
        "dismissKeyboard", "#收起键盘" -> CskinDispatch.Key(KeyboardAction.HideKeyboardAction)
        "#keyboardPerformance" -> CskinDispatch.Key(KeyboardAction.ShowPerformanceAction)
        "#showPasteboardView" -> CskinDispatch.Key(KeyboardAction.ShowPasteboardAction)
        "#showPhraseView" -> CskinDispatch.Key(KeyboardAction.NoOpAction)
        "#toggleScriptView", "#toggleCommandView" -> CskinDispatch.Key(KeyboardAction.NoOpAction)
        "#keyboardMenu" -> CskinDispatch.Float(CskinFloatType.PANEL)
        "#candidatesBarStateToggle", "#toggleCandidates" ->
            CskinDispatch.Key(KeyboardAction.NoOpAction)
        "#简繁切换" -> CskinDispatch.Key(KeyboardAction.ToggleTraditionalAction)
        "#toggleFloatingKeyboard" -> CskinDispatch.Key(KeyboardAction.ToggleFloatingAction)
        "#toggleSplitKeyboard", "#toggleSplitState" ->
            CskinDispatch.Key(KeyboardAction.ToggleSplitAction)
        "#次选上屏" -> CskinDispatch.Key(KeyboardAction.NoOpAction)
        "backspace" -> CskinDispatch.Key(KeyboardAction.BackspaceAction)
        "space" -> CskinDispatch.Key(KeyboardAction.SpaceAction)
        "enter", "return" -> CskinDispatch.Key(KeyboardAction.ReturnAction())
        "shift" -> CskinDispatch.Key(KeyboardAction.CapsAction)
        "settings" -> CskinDispatch.Key(KeyboardAction.SettingsAction)
        else -> CskinDispatch.None
    }
}

class CskinHostViews(
    private val context: Context,
    private val onAction: (String, CskinKeyAction) -> Unit,
    private val onCandidate: (Int, String) -> Unit,
    private val onCandidateMenu: (Int, String, CandidateMenuItem) -> Unit,
) {
    private val mountState = CskinMountState()
    val floatState = CskinFloatState() // 宿主适配面
    val isMounted: Boolean get() = mountState.isMounted
    val panelView: CskinPanelRenderer? get() = panelViewRef
    val floatView: CskinFloatingPanelHost? get() = floatHost

    private var keyboardView: CskinLayoutKeyboard? = null
    private var panelViewRef: CskinPanelRenderer? = null
    private var floatHost: CskinFloatingPanelHost? = null
    private var lastRouteLog: String? = null

    fun isPanelOrFloat(view: View): Boolean = view === panelViewRef || view === floatHost

    fun lastRouteDiagnostic(): String? = lastRouteLog

    fun applyPreeditAppearance(
        preeditContainer: View?,
        preeditText: TextView?,
        document: CskinLayoutDocument,
        dark: Boolean,
    ) {
        if (preeditContainer == null) return
        CskinPanelRenderer.applyPreeditStyle(preeditContainer, preeditText, document, dark)
    }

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
                panelViewRef?.let { (it.parent as? ViewGroup)?.removeView(it) }
                panelViewRef = null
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
                val panel = panelViewRef ?: CskinPanelRenderer(
                    context = context,
                    document = pnDoc,
                    onToolbarAction = onAction,
                    onCandidate = onCandidate,
                    onCandidateMenu = onCandidateMenu,
                    dark = dark,
                    schemeName = schemeName,
                ).also {
                    panelViewRef = it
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
                panelViewRef?.updateState(state)
            }
        }
        return transition
    }

    fun updateState(state: CskinInputState) {
        keyboardView?.updateState(state)
        panelViewRef?.updateState(state)
    }

    fun setCandidates(candidates: List<String>) {
        panelViewRef?.setCandidates(candidates)
    }

    /**
     * Shows or hides the floating panel (`PanelPortrait` 2x4 sheet).
     *
     * Always guarantees a readable backing card (`minPanelAlpha = 0.92f`,
     * opaque light/dark fallback when skin background alpha <= 0x0F), subtle
     * 1dp stroke, and soft scrim backdrop so icons/labels never bleed over
     * the underlying keyboard keys.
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
        val spec = CskinFloatingSpec(
            type = type, scaleX = 0.8f, scaleY = 0.6f,
            alpha = 0.92f, locked = true,
        )
        val shouldShow = floatState.toggle(spec)
        if (!shouldShow) {
            hideFloat(host)
            return false
        }

        hideFloat(host)
        lastRouteLog = CskinHostRouting.panelPortraitRouteLog("PanelPortrait")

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
        val fallbackSolid = if (dark) 0xFF1C1C1E.toInt() else 0xFFF2F2F7.toInt()
        val rawBaseColor = panelBgStyle?.normalColor ?: fallbackSolid
        val basePanelColor = if (((rawBaseColor ushr 24) and 0xFF) <= 0x0F) {
            fallbackSolid
        } else {
            rawBaseColor
        }
        val minPanelAlpha = 0.92f
        val effectiveAlpha = (document.floatKeyboardAlpha * (panelBgStyle?.alpha ?: 1f))
            .coerceIn(0f, 1f)
        val cardAlpha = maxOf(effectiveAlpha, minPanelAlpha)
        val resolvedCardColor = applyAlphaMultiplier(basePanelColor, cardAlpha)
        val strokeColor = if (dark) 0x33FFFFFF else 0x24000000
        val cornerPx = (panelBgStyle?.cornerRadius?.takeIf { it > 0f } ?: 16f) * density

        val card = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = cornerPx
                setColor(resolvedCardColor)
                setStroke((1f * density).roundToInt().coerceAtLeast(1), strokeColor)
            }
            val blur = panelBgStyle?.blur ?: document.blur
            if (blur != null && blur.enabled) {
                CskinBackdropBlur.apply(
                    host = this,
                    blurConfig = blur,
                    tintFallbackColor = resolvedCardColor,
                    cornerRadiusPx = cornerPx,
                )
            }
            clipToOutline = true
            elevation = 10f * density
            addView(
                panelKeyboard,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        val container = CskinFloatingPanelHost(context, spec).apply {
            addView(card, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ))
            setBackgroundColor(if (dark) 0x66000000 else 0x33000000)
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
