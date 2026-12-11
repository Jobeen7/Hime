// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.buildCompactKeyboardLayout
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.skin.runtime.EnterKeyVariant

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
        fun buildLayout(returnVariant: Variant): List<List<KeyDef>> =
            buildCompactKeyboardLayout(
                keyCount = 17,
                keyIds = listOf(KeyIds.T17.T17_KEY_1, KeyIds.T17.T17_KEY_2, KeyIds.T17.T17_KEY_3, KeyIds.T17.T17_KEY_4, KeyIds.T17.T17_KEY_5, KeyIds.T17.T17_KEY_6, KeyIds.T17.T17_KEY_7, KeyIds.T17.T17_KEY_8, KeyIds.T17.T17_KEY_9, KeyIds.T17.T17_KEY_10, KeyIds.T17.T17_KEY_11, KeyIds.T17.T17_KEY_12, KeyIds.T17.T17_KEY_13, KeyIds.T17.T17_KEY_14, KeyIds.T17.T17_KEY_15, KeyIds.T17.T17_KEY_16, KeyIds.T17.T17_KEY_17),
                deleteId = KeyIds.T17.T17_DELETE,
                newlineId = KeyIds.T17.T17_NEWLINE,
                enterId = KeyIds.T17.T17_ENTER,
                numberKeyboardName = NumberKeyboard.NAME,
                numberId = KeyIds.T17.T17_LAYOUT_NUMBER,
                periodId = KeyIds.T17.T17_PERIOD,
                spaceId = KeyIds.T17.T17_SPACE,
                schemaId = KeyIds.T17.T17_SCHEMA,
                rows = listOf(Triple(0, 6, 0.11167f), Triple(6, 6, 0.11167f), Triple(12, 5, 0.134f)),
                returnVariant = returnVariant,
            )
    }

    override fun name(): String {
        return NAME
    }
}
