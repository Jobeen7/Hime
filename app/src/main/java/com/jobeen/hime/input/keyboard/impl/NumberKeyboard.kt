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

    override fun onAttach() {
        // 设置页改完数字符号后回来即跟变（与九宫格同口径）。
        this.onPossibleCandidatePinYin(emptyList())
        super.onAttach()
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
        // 没用（九键就在旁边那半），去掉、0 补上它的宽
        // （0.20333→0.35333）。
        // 底行照参考实现：返回 !?# , 0 . @ 回车——% 不在底行，
        // 在左侧符号栏默认列（+ - × ÷ = % √ ~ ? !）；符号键与
        // 回车键锁出厂字形（!?# 与随编辑框动作的发送等状态字形），
        // 不被图标主题图盖住。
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
                symbolSwitchKey(0.13f, id = KeyIds.Number.NUM_SYMBOL)
                    .apply { factoryGlyphOnly = true },
                commitKey(",", variant = Variant.Alternative, percentWidth = 0.10333f, id = KeyIds.Number.NUM_COMMA),
                commitKey(
                    "0",
                    percentWidth = if (splitHalf) 0.35333f else 0.20333f,
                    variant = Variant.Alternative,
                    id = KeyIds.Number.NUM_KEY_0,
                ),
                commitKey(".", percentWidth = 0.13f, variant = Variant.Alternative, id = KeyIds.Number.NUM_DOT),
                atKey(percentWidth = 0.10333f, id = KeyIds.Number.NUM_AT),
                returnKey(percentWidth = 0.18f, variant = returnVariant, id = KeyIds.Number.NUM_ENTER)
                    .apply { factoryGlyphOnly = true },
            ),
        )
    }

    override fun name(): String {
        return NAME
    }

    override fun onPossibleCandidatePinYin(data: List<CandidatePinYin>) {
        // 数字左栏不吃拼音候选：恒喂数字独立符号列＋末尾“自定义”
        // 入口（与中文九键两份数据、各改各的，共用编辑器）；
        // * 显示 ×、/ 显示 ÷，上屏同字形，计算器口径一致。
        super.updateSidePanel(SidePanelSymbols.numberItems(context))
    }

    override fun updatePunctuationMode(mode: PunctuationMode) {
        // 底行标点随标点模式换算（参考实现口径）：全角 ，。＠、
        // 半角 ,.@；左侧符号栏运算符恒半角——侧栏视图不吃
        // updateMode 换算（SidePanelKeyView 沿用基类空实现），
        // 符号项上屏字形不变，计算器口径不受影响。
        super.updatePunctuationMode(mode)
    }
}