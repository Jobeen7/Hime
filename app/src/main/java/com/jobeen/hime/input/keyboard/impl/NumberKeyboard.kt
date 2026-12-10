package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.engine.data.CandidatePinYin
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.skin.runtime.SkinColorMode
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.atKey
import com.jobeen.hime.input.keyboard.key.backspaceKey
import com.jobeen.hime.input.keyboard.key.clearKey
import com.jobeen.hime.input.keyboard.key.commitKey
import com.jobeen.hime.input.keyboard.key.layoutSwitchKey
import com.jobeen.hime.input.keyboard.key.symbolSwitchKey
import com.jobeen.hime.input.keyboard.key.miniSpaceKey
import com.jobeen.hime.input.keyboard.key.resumeLayoutKey
import com.jobeen.hime.input.keyboard.key.returnKey
import com.jobeen.hime.skin.runtime.EnterKeyVariant
import com.jobeen.hime.input.keyboard.key.sidePannelKey

@SuppressLint("ViewConstructor")
class NumberKeyboard(
    context: Context,
    colors: KeyboardColors.ColorScheme,
    layout: List<List<KeyDef>> = effectiveLayout(
        context,
        EnterKeyVariant.resolve(context),
    ),
) : BaseKeyboard(
    context,
    colors,
    layout,
    NAME,
), ISidePanelKeyboard {

    init {
        this.onPossibleCandidatePinYin(emptyList())
        this.setSidePanelItemListener { action -> this.onAction(action) }
    }

    companion object {
        const val NAME = "Number"

        /**
         * 生效布局（详设 §4.2 接缝）：出厂布局经当前皮肤快照的覆写
         * 装配；无快照/无命中时恒等返回出厂布局。编辑器预览传入
         * 显式 layout 时不走此路（不碰全局快照槽，详设 §10.2-7）。
         * 回车变体按 EnterKeyVariant 现算（皮肤生效跟皮肤、无皮肤
         * 跟内置主题），覆写在其结果上做。
         */
        fun effectiveLayout(context: Context, returnVariant: Variant): List<List<KeyDef>> {
            val raw = buildLayout(returnVariant)
            return raw
        }

        // 行宽账（行内和＋跨行键宽约 1.0，实测 0.99999，0.00001 为舍入差，
        // base 起即如此）：右列与 T9 对齐为
        // 0.18，数字列随之由 0.23333 收为 0.22333（与 T9 字母列
        // 同宽）；底行回车涨到 0.18 后，从宽键「0」扣回 0.03
        // （0.23333→0.20333），其余底行键不变
        // 布局按构造时主题现算（不再是类加载时单例）：回车变体
        // 随主题取，静态单例会在主题间串色——正是本次要修的根因
        // [splitHalf]（§3.2-19 九键分体数字半）：拆开后「返回」回九键
        // 没用（九键就在旁边那半），去掉、0 补上它的宽。
        // §3.1-7：底行新增「%」键（0.10），再从宽键「0」扣回
        // 0.10（0.20333→0.10333，与「,」/「@」同宽），其余底行
        // 键不变；「%」长按出「‰」（见下方 popups）。分体时「0」
        // 再补「返回」让出的 0.15（0.10333→0.25333）。
        fun buildLayout(
            returnVariant: Variant,
            splitHalf: Boolean = false,
        ): List<List<KeyDef>> = listOf(
            listOf(
                sidePannelKey(rowSpan = 3, visableRow = 4, dualColumnInLandscape = true),
                commitKey("1", percentWidth = 0.22333f, fontSize = 22f, id = KeyIds.Number.NUM_KEY_1),
                commitKey("2", percentWidth = 0.22333f, fontSize = 22f, id = KeyIds.Number.NUM_KEY_2),
                commitKey("3", percentWidth = 0.22333f, fontSize = 22f, id = KeyIds.Number.NUM_KEY_3),
                backspaceKey(0.18f, id = KeyIds.Number.NUM_DELETE),
            ),
            listOf(
                commitKey("4", percentWidth = 0.22333f, fontSize = 22f, id = KeyIds.Number.NUM_KEY_4),
                commitKey("5", percentWidth = 0.22333f, fontSize = 22f, id = KeyIds.Number.NUM_KEY_5),
                commitKey("6", percentWidth = 0.22333f, fontSize = 22f, id = KeyIds.Number.NUM_KEY_6),
                clearKey(0.18f, id = KeyIds.Number.NUM_CLEAR)
            ),
            listOf(
                commitKey("7", percentWidth = 0.22333f, fontSize = 22f, id = KeyIds.Number.NUM_KEY_7),
                commitKey("8", percentWidth = 0.22333f, fontSize = 22f, id = KeyIds.Number.NUM_KEY_8),
                commitKey("9", percentWidth = 0.22333f, fontSize = 22f, id = KeyIds.Number.NUM_KEY_9),
                miniSpaceKey(0.18f, id = KeyIds.Number.NUM_SPACE)
            ),
            listOfNotNull(
                if (splitHalf) null
                else resumeLayoutKey("返回", percentWidth = 0.15f, id = KeyIds.Number.NUM_RESUME),
                symbolSwitchKey(0.13f, id = KeyIds.Number.NUM_SYMBOL),
                commitKey(",", variant = Variant.Alternative, percentWidth = 0.10333f, id = KeyIds.Number.NUM_COMMA),
                commitKey(
                    "0",
                    percentWidth = if (splitHalf) 0.25333f else 0.10333f,
                    variant = Variant.Alternative,
                    id = KeyIds.Number.NUM_KEY_0,
                ),
                percentKey(percentWidth = 0.10f, id = KeyIds.Number.NUM_PERCENT),
                commitKey(".", percentWidth = 0.13f, variant = Variant.Alternative, id = KeyIds.Number.NUM_DOT),
                atKey(percentWidth = 0.10333f, id = KeyIds.Number.NUM_AT),
                returnKey(percentWidth = 0.18f, variant = returnVariant, id = KeyIds.Number.NUM_ENTER),
            ),
        )

        /**
         * 侧栏符号（§3.1-7，源仓 SymbolColumnItems 口径 17 项 ＋ F4
         * 回归补回的 `=` 与 `?`，共 19 项，自上而下）：前 5 为九宫格
         * 运算符（`=` 跟 `/` 后，与旧侧栏同组），其余为括号／比较／
         * 阶乘／幂／根／冒号／@／#／~／?。侧栏本身已可滚动
         * （SidePanelView 按内容高算 maxScroll）：19 项＞单屏 4 项即滚；
         * 横屏双列见 SidePannel.dualColumnInLandscape。
         */
        internal val SYMBOL_BAR_ITEMS: List<KeyDef> =
            listOf("+", "-", "*", "/", "=", "(", ")", ">", "<", "≥", "≤", "!", "^", "√", ":", "@", "#", "~", "?")
                .map { symbol -> symbolBarItem(symbol) }

        private fun symbolBarItem(text: String): KeyDef = KeyDef(
            appearance = KeyDef.Appearance.Text(
                displayText = text,
                textSize = 15f,
                percentWidth = 0.5f,
                margin = false,
                variant = Variant.Alternative,
            ),
            behaviors = setOf(KeyDef.Behavior.Press(KeyboardAction.CommitAction(text))),
        )

        /**
         * 百分号键（§3.1-7）：点按提交「%」，长按弹窗单项「‰」
         *（initialSelectedIndex = 0，单项恒选中，松手即提交）。
         */
        private fun percentKey(percentWidth: Float, id: String?): KeyDef = KeyDef(
            appearance = KeyDef.Appearance.Text(
                displayText = "%",
                textSize = 20f,
                variant = Variant.Alternative,
                percentWidth = percentWidth,
            ),
            behaviors = setOf(KeyDef.Behavior.Press(KeyboardAction.CommitAction("%"))),
            popups = arrayOf(
                KeyDef.Popup.Keyboard(
                    label = "%",
                    keys = listOf(KeyboardAction.CommitAction("‰")),
                    initialSelectedIndex = 0,
                ),
            ),
            id = id,
        )
    }

    override fun name(): String {
        return NAME
    }

    override fun onPossibleCandidatePinYin(data: List<CandidatePinYin>) {
        super.updateSidePanel(SYMBOL_BAR_ITEMS)
    }

    override fun updatePunctuationMode(mode: PunctuationMode)= run { }
}