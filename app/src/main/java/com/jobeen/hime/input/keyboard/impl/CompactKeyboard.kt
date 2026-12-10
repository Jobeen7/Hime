// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.engine.data.CandidatePinYin
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.symbol.SharedPrefsUserSymbolBarStore
import com.jobeen.hime.skin.symbol.UserSymbolBarStore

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
    // M1：标点双表走 BaseKeyboard 共用实现（T9/Compact/T15 同表）。
    var punctuations = BaseKeyboard.FULL_WIDTH_PUNCTUATIONS
    private var state: PunctuationMode = PunctuationMode.FullWidth

    /**
     * 最近一次下发的候选拼音（P1-7 重放，与 T9Keyboard 同款）：
     * updatePunctuationMode 切标点时重放它，而不是喂空列表——
     * 有候选时侧栏保持拼音，无候选时重放空列表、符号栏按新标点
     * 模式重算。
     */
    private var lastCandidatePinYin: List<CandidatePinYin> = emptyList()

    private val userSymbolStore: UserSymbolBarStore = SharedPrefsUserSymbolBarStore(context)

    /** 左竖栏用户符号项（M1 共用 holder，以本类原缓存版为准）。 */
    private val sidePanelUserSymbols = SidePanelUserSymbols(userSymbolStore)

    /** JSON aux_bar 项（T14 路）；T17/T18 不传即空表，旧行为不变。 */
    private val auxBarItems: List<KeyDef> = auxBarDefs.orEmpty()

    init {
        this.updatePunctuationMode(state)
        this.setSidePanelItemListener { action -> this.onAction(action) }
    }

    override fun onPossibleCandidatePinYin(data: List<CandidatePinYin>) {
        lastCandidatePinYin = data
        // M1：喂项决策、自定义入口、用户符号项均为共用实现；“自定义”
        // 入口的就地处理收进 BaseKeyboard.onAction。
        super.updateSidePanel(
            BaseKeyboard.resolveSidePanelItems(
                candidates = data,
                auxBarItems = auxBarItems,
                customEntry = SymbolKeyboard.customEntryDef(),
                userSymbolItems = { sidePanelUserSymbols.items(state) },
                pinyinItems = { com.jobeen.hime.input.panel.component.PinYinKeyDefCache.get(data) },
            ),
        )
    }

    override fun onAttach() {
        this.onPossibleCandidatePinYin(emptyList())
        super.onAttach()
    }

    override fun updatePunctuationMode(mode: PunctuationMode) {
        val changed = mode != state
        state = mode
        punctuations = when (mode) {
            PunctuationMode.FullWidth -> BaseKeyboard.FULL_WIDTH_PUNCTUATIONS
            PunctuationMode.HalfWidth -> BaseKeyboard.HALF_WIDTH_PUNCTUATIONS
        }
        if (changed) {
            // P1-7：重放最近一次候选拼音，不喂空列表——有候选时
            // 侧栏不被刷成符号栏，无候选时重放空列表才刷符号栏。
            this.onPossibleCandidatePinYin(lastCandidatePinYin)
        }
        super.updatePunctuationMode(mode)
    }
}
