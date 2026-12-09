// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.skin.layout.CompactLayoutGenerator
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.input.keyboard.key.backspaceKey
import com.jobeen.hime.input.keyboard.key.compactAlphabetKey
import com.jobeen.hime.input.keyboard.key.layoutSwitchKey
import com.jobeen.hime.input.keyboard.key.newlineKey
import com.jobeen.hime.input.keyboard.key.peroidKey
import com.jobeen.hime.input.keyboard.key.returnKey
import com.jobeen.hime.skin.runtime.EnterKeyVariant
import com.jobeen.hime.input.keyboard.key.schemaSwitchKey
import com.jobeen.hime.input.keyboard.key.sidePannelKey
import com.jobeen.hime.input.keyboard.key.spaceKey

/**
 * 17 键紧凑拼音键盘（紧凑布局思路，自研；分组取万象原分组）：
 * QWERTY 行内相邻键合并的 17 个字母键（qw/er/t/yu/i/op/as/df/
 * g/h/j/kl/z/x/cv/bn/m），点按发首字母、长按发次字母，同一词库
 * 与学习词，组合消歧见 PinYinUtil.possibleCompactCombinations
 * 与 native CompactPinyinMap。侧栏／标点模式／回车变体与 T9 同口径。
 *
 * 分组不是左起合并：第二行 G/H 单键夹在合并对之间、第三行 CV/BN
 * 在中部，左起合并算不出——分组为显式表，见
 * CompactLayoutGenerator.T17_GROUPS（逐项取自
 * layout_9_18_26keys.json 的 wanxiang_17key 模式）。
 *
 * 行和（每行行内宽＋覆盖 span 宽＝1.0，spanScale＝1）：
 * - 行 0：侧栏 .15＋6×.11167＋退格 .18≈1.0
 * - 行 1：侧栏 .15＋6×.11167＋换行 .18≈1.0
 * - 行 2：侧栏 .15＋5×.134＋回车 .18（跨行）＝1.0
 * - 行 3：.15＋.13＋.41＋.13＝.82＋回车跨行 .18＝1.0
 */
@SuppressLint("ViewConstructor")
class T17Keyboard(
    context: Context,
    colors: KeyboardColors.ColorScheme,
    layout: List<List<KeyDef>> = effectiveLayout(
        EnterKeyVariant.resolve(context),
    ),
) : CompactKeyboard(
    context,
    colors,
    layout,
    NAME,
) {

    companion object {
        const val NAME = "T17"

        /** 出厂布局（皮肤 v3 下线后无覆写）。 */
        fun effectiveLayout(returnVariant: Variant): List<List<KeyDef>> =
            buildLayout(returnVariant)

        /** 出厂布局（纯函数）：分组按 QWERTY 顺序流排，行宽和见类注释。 */
        fun buildLayout(returnVariant: Variant): List<List<KeyDef>> {
            val groups = CompactLayoutGenerator.groupingFor(17)?.groups
                ?: error("unreachable T17 grouping")
            fun key(index: Int, width: Float) = compactAlphabetKey(
                groups[index].letters, width,
                id = when (index) {
                    0 -> KeyIds.T17.T17_KEY_1
                    1 -> KeyIds.T17.T17_KEY_2
                    2 -> KeyIds.T17.T17_KEY_3
                    3 -> KeyIds.T17.T17_KEY_4
                    4 -> KeyIds.T17.T17_KEY_5
                    5 -> KeyIds.T17.T17_KEY_6
                    6 -> KeyIds.T17.T17_KEY_7
                    7 -> KeyIds.T17.T17_KEY_8
                    8 -> KeyIds.T17.T17_KEY_9
                    9 -> KeyIds.T17.T17_KEY_10
                    10 -> KeyIds.T17.T17_KEY_11
                    11 -> KeyIds.T17.T17_KEY_12
                    12 -> KeyIds.T17.T17_KEY_13
                    13 -> KeyIds.T17.T17_KEY_14
                    14 -> KeyIds.T17.T17_KEY_15
                    15 -> KeyIds.T17.T17_KEY_16
                    else -> KeyIds.T17.T17_KEY_17
                },
            )
            return listOf(
                listOf(
                    sidePannelKey(rowSpan = 3, visableRow = 4),
                    key(0, 0.11167f), key(1, 0.11167f), key(2, 0.11167f),
                    key(3, 0.11167f), key(4, 0.11167f), key(5, 0.11167f),
                    backspaceKey(0.18f, id = KeyIds.T17.T17_DELETE),
                ),
                listOf(
                    key(6, 0.11167f), key(7, 0.11167f), key(8, 0.11167f),
                    key(9, 0.11167f), key(10, 0.11167f), key(11, 0.11167f),
                    newlineKey(0.18f, id = KeyIds.T17.T17_NEWLINE),
                ),
                listOf(
                    key(12, 0.134f), key(13, 0.134f), key(14, 0.134f),
                    key(15, 0.134f), key(16, 0.134f),
                    returnKey(percentWidth = 0.18f, rowSpan = 2, variant = returnVariant, id = KeyIds.T17.T17_ENTER),
                ),
                listOf(
                    layoutSwitchKey("?123", NumberKeyboard.NAME, percentWidth = 0.15f, id = KeyIds.T17.T17_LAYOUT_NUMBER),
                    peroidKey(percentWidth = 0.13f, id = KeyIds.T17.T17_PERIOD),
                    spaceKey(percentWidth = 0.41f, id = KeyIds.T17.T17_SPACE),
                    schemaSwitchKey(0.13f, id = KeyIds.T17.T17_SCHEMA),
                ),
            )
        }
    }

    override fun name(): String {
        return NAME
    }
}
