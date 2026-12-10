// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.engine.data.CandidatePinYin
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.symbol.SharedPrefsUserSymbolBarStore
import com.jobeen.hime.skin.symbol.UserSymbolBarOps
import com.jobeen.hime.skin.symbol.UserSymbolBarStore
import com.jobeen.hime.ui.SymbolBarSettingsActivity

/**
 * 紧凑拼音键盘基类（14/18 键共用，T9Keyboard 的侧栏逻辑同款，
 * 只写一次；T9 本体不动，不复用它的代码——避免改动已验证的 T9）：
 *
 * - 左竖栏：无候选时显示用户符号栏（16 符号＋末尾“自定义”入口，
 *   与 T9 同源同序）；有候选拼音时显示拼音候选。
 * - T14 路 JSON aux_bar 接线（A2 口径）：T14Keyboard 传入 aux_bar
 *   的 7 符号时，无候选喂 7 符号＋自定义入口（8 项）；取不到 JSON
 *   aux_bar（传 null／空表）时回落用户符号栏；有候选时仍喂拼音。
 * - 标点模式：全角／半角两套标点表，切换时刷新竖栏。
 * - “自定义”入口就地处理：直接起符号设置页。
 */
@SuppressLint("ViewConstructor")
abstract class CompactKeyboard(
    context: Context,
    colors: KeyboardColors.ColorScheme,
    layout: List<List<KeyDef>>,
    /** 单键补丁寻址（主题编辑器）：透传给 [BaseKeyboard]，见其注释。 */
    patchLayoutId: String? = null,
    /**
     * JSON aux_bar 侧栏项（T14 路由 T14Keyboard 传入，仿
     * GenericLayoutKeyboard 同名口径）：非空时无候选喂它＋自定义入口；
     * 空／缺省 = 旧行为（用户符号栏）。T17/T18 不传，行为零变化。
     */
    auxBarDefs: List<KeyDef>? = null,
) : BaseKeyboard(
    context,
    colors,
    layout,
    patchLayoutId,
), ISidePanelKeyboard {
    /** 14/18 键与九宫格一样有专用换行键（第二行那颗）。 */
    override val hasDedicatedNewlineKey: Boolean = true
    private val fullWidthPunctuations = listOf("，", "。", "？", "！", "：", "~", "...")
    private val halfWidthPunctuations = listOf(",", ".", "!", "?", ":", "~", "...")
    var punctuations = fullWidthPunctuations
    private var state: PunctuationMode = PunctuationMode.FullWidth

    /**
     * 最近一次下发的候选拼音（P1-7 重放，与 T9Keyboard 同款）：
     * updatePunctuationMode 切标点时重放它，而不是喂空列表——
     * 有候选时侧栏保持拼音，无候选时重放空列表、符号栏按新标点
     * 模式重算。
     */
    private var lastCandidatePinYin: List<CandidatePinYin> = emptyList()

    private val userSymbolStore: UserSymbolBarStore = SharedPrefsUserSymbolBarStore(context)

    /** JSON aux_bar 项（T14 路）；T17/T18 不传即空表，旧行为不变。 */
    private val auxBarItems: List<KeyDef> = auxBarDefs.orEmpty()

    /**
     * 左竖栏符号 KeyDef 缓存：按标点模式两份（全角／半角）。每份
     * 记下构建时的原始符号列；用户改符号栏后符号列变化即失效
     * 重建，只标点模式变化不丢另一份。
     */
    private val symbolDefsCache =
        mutableMapOf<PunctuationMode, Pair<List<String>, List<KeyDef>>>()

    init {
        this.updatePunctuationMode(state)
        this.setSidePanelItemListener { action -> this.onAction(action) }
    }

    private fun customEntryDef(): KeyDef = KeyDef(
        appearance = KeyDef.Appearance.Text(
            displayText = customEntryLabel(),
            textSize = 12f,
            percentWidth = 0.5f,
            margin = false,
            variant = Variant.Normal,
        ),
        behaviors = setOf(KeyDef.Behavior.Press(KeyboardAction.OpenSymbolBarSettingsAction)),
    )

    /** 左竖栏符号 KeyDef：用户 16 符号＋末尾“自定义”入口（与 T9 同款）。 */
    private fun symbolItemDefs(): List<KeyDef> {
        val symbols = userSymbolStore.load().symbols
        val cached = symbolDefsCache[state]
        if (cached != null && cached.first == symbols) return cached.second
        val defs = symbols.map { ch ->
            val display = UserSymbolBarOps.displaySymbol(ch, state)
            KeyDef(
                appearance = KeyDef.Appearance.Text(
                    displayText = display,
                    textSize = 15f,
                    percentWidth = 0.5f,
                    margin = false,
                    variant = Variant.Alternative
                ),
                behaviors = setOf(KeyDef.Behavior.Press(KeyboardAction.CommitAction(display))),
            )
        } + customEntryDef()
        symbolDefsCache[state] = symbols to defs
        return defs
    }

    override fun onPossibleCandidatePinYin(data: List<CandidatePinYin>) {
        lastCandidatePinYin = data
        super.updateSidePanel(
            resolveSidePanelItems(
                candidates = data,
                auxBarItems = auxBarItems,
                customEntry = customEntryDef(),
                userSymbolItems = { symbolItemDefs() },
                pinyinItems = { com.jobeen.hime.input.panel.component.PinYinKeyDefCache.get(data) },
            ),
        )
    }

    /** “自定义”入口就地处理：直接起符号设置页，不下发引擎、不进服务分发。 */
    override fun onAction(action: KeyboardAction) {
        if (action is KeyboardAction.OpenSymbolBarSettingsAction) {
            val intent = Intent(context, SymbolBarSettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
            return
        }
        super.onAction(action)
    }

    override fun onAttach() {
        this.onPossibleCandidatePinYin(emptyList())
        super.onAttach()
    }

    override fun updatePunctuationMode(mode: PunctuationMode) {
        val changed = mode != state
        state = mode
        punctuations = when (mode) {
            PunctuationMode.FullWidth -> fullWidthPunctuations
            PunctuationMode.HalfWidth -> halfWidthPunctuations
        }
        if (changed) {
            // P1-7：重放最近一次候选拼音，不喂空列表——有候选时
            // 侧栏不被刷成符号栏，无候选时重放空列表才刷符号栏。
            this.onPossibleCandidatePinYin(lastCandidatePinYin)
        }
        super.updatePunctuationMode(mode)
    }

    companion object {
        /**
         * 侧栏喂项决策（纯函数，单测 T14AuxBarWiringTest 覆盖）：
         * 有候选喂拼音；无候选且有 aux_bar 项时喂 7 符号＋自定义入口；
         * 否则喂用户符号栏（回落）。未走的分支不构建（userSymbolItems
         * 读符号存、pinyinItems 建拼音项，只在走该分支时调一次）。
         */
        internal fun resolveSidePanelItems(
            candidates: List<CandidatePinYin>,
            auxBarItems: List<KeyDef>,
            customEntry: KeyDef,
            userSymbolItems: () -> List<KeyDef>,
            pinyinItems: () -> List<KeyDef>,
        ): List<KeyDef> = when {
            candidates.isNotEmpty() -> pinyinItems()
            auxBarItems.isNotEmpty() -> auxBarItems + customEntry
            else -> userSymbolItems()
        }
    }
}
