// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.runtime.LayoutTypeRouting
import com.jobeen.hime.skin.runtime.SkinColorMode

/**
 * 布局切换板（工具类型 layoutSwitch 的无绑定回退视图）：
 * 对端面板为 6 个拼音布局钮（9/14/17/18/26/27 键）；Hime
 * 的拼音主布局只有五档，故首行只列 9 键／14 键／15 键／18 键／
 * 26 键五钮，各钮按名切布局（LayoutSwitchAction，与既有布局键同口径）；
 * 次行列 C21 四套附加布局（注音／仓颉／罗马字／假名），目标为
 * `custom:<布局 id>`，由通用布局键盘按预设渲染。
 * 皮肤为 layoutSwitch 绑定了自定义布局时不走本板——类型解析
 * 优先返回 custom:<布局 id>，由通用布局键盘渲染。
 */
@SuppressLint("ViewConstructor")
class LayoutSwitchKeyboard(
    context: Context,
    colors: KeyboardColors.ColorScheme,
    layout: List<List<KeyDef>> = effectiveLayout(context),
) : BaseKeyboard(context, colors, layout) {

    override fun name(): String = NAME

    companion object {
        const val NAME = "layoutSwitch"

        /**
         * 生效布局：出厂行经当前皮肤快照的覆写装配；无快照/
         * 无命中时恒等返回出厂行（与 NumberKeyboard 同口径）。
         */
        fun effectiveLayout(context: Context): List<List<KeyDef>> {
            val raw = buildLayout()
            return raw
        }

        /** 出厂行（纯函数）：首行六钮，次行四钮（C21 附加布局），行宽和各为 1.0。 */
        fun buildLayout(): List<List<KeyDef>> = listOf(
            listOf(
                layoutButton("9键", T9Keyboard.NAME, 1f / 6),
                layoutButton("14键", T14Keyboard.NAME, 1f / 6),
                layoutButton("15键", T15Keyboard.NAME, 1f / 6),
                layoutButton("17键", T17Keyboard.NAME, 1f / 6),
                layoutButton("18键", T18Keyboard.NAME, 1f / 6),
                layoutButton("26键", QwertyKeyboard.NAME, 1f / 6),
            ),
            listOf(
                layoutButton("注音", LayoutTypeRouting.nameFor("zhuyin41"), 0.25f),
                layoutButton("仓颉", LayoutTypeRouting.nameFor("cangjie26"), 0.25f),
                layoutButton("罗马字", LayoutTypeRouting.nameFor("romaji26"), 0.25f),
                layoutButton("假名", LayoutTypeRouting.nameFor("kana12"), 0.25f),
            ),
        )

        private fun layoutButton(
            displayText: String,
            target: String,
            percentWidth: Float,
        ): KeyDef = KeyDef(
            appearance = KeyDef.Appearance.Text(
                displayText = displayText,
                textSize = 18f,
                percentWidth = percentWidth,
                variant = Variant.Alternative,
            ),
            behaviors = setOf(
                KeyDef.Behavior.Press(KeyboardAction.LayoutSwitchAction(target)),
            ),
        )
    }
}
