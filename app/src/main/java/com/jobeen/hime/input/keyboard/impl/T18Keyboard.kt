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
 * 18 键紧凑拼音键盘（紧凑布局思路，自研）：
 * QWERTY 行内相邻键合并的 18 个字母键（qw/er/ty/u/i/o/p/as/df/
 * gh/j/k/l/zx/cv/b/n/m），点按发首字母、长按发次字母，同一词库
 * 与学习词，组合消歧见 PinYinUtil.possibleCompactCombinations
 * 与 native CompactPinyinMap。侧栏／标点模式／回车变体与 T9 同口径。
 *
 * 行和（每行行内宽＋覆盖 span 宽＝1.0，spanScale＝1；.11167/.09571
 * 的末位舍入与 T9 的 .22333 同量级，spanScale 偏离＜0.0001）：
 * - 行 0：侧栏 .15＋5×.134＋退格 .18＝1.0
 * - 行 1：侧栏 .15＋6×.11167＋换行 .18≈1.0
 * - 行 2：侧栏 .15＋7×.09571＋回车 .18（跨行）≈1.0
 * - 行 3：.15＋.13＋.41＋.13＝.82＋回车跨行 .18＝1.0
 */
@SuppressLint("ViewConstructor")
class T18Keyboard(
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
        const val NAME = "T18"

        /** 出厂布局（皮肤 v3 下线后无覆写）。 */
        fun effectiveLayout(returnVariant: Variant): List<List<KeyDef>> =
            buildLayout(returnVariant)

        /** 出厂布局（纯函数）：分组按 QWERTY 顺序流排，行宽和见类注释。 */
        fun buildLayout(returnVariant: Variant): List<List<KeyDef>> =
            buildCompactKeyboardLayout(
                keyCount = 18,
                keyIds = listOf(KeyIds.T18.T18_KEY_1, KeyIds.T18.T18_KEY_2, KeyIds.T18.T18_KEY_3, KeyIds.T18.T18_KEY_4, KeyIds.T18.T18_KEY_5, KeyIds.T18.T18_KEY_6, KeyIds.T18.T18_KEY_7, KeyIds.T18.T18_KEY_8, KeyIds.T18.T18_KEY_9, KeyIds.T18.T18_KEY_10, KeyIds.T18.T18_KEY_11, KeyIds.T18.T18_KEY_12, KeyIds.T18.T18_KEY_13, KeyIds.T18.T18_KEY_14, KeyIds.T18.T18_KEY_15, KeyIds.T18.T18_KEY_16, KeyIds.T18.T18_KEY_17, KeyIds.T18.T18_KEY_18),
                deleteId = KeyIds.T18.T18_DELETE,
                newlineId = KeyIds.T18.T18_NEWLINE,
                enterId = KeyIds.T18.T18_ENTER,
                numberKeyboardName = NumberKeyboard.NAME,
                numberId = KeyIds.T18.T18_LAYOUT_NUMBER,
                periodId = KeyIds.T18.T18_PERIOD,
                spaceId = KeyIds.T18.T18_SPACE,
                schemaId = KeyIds.T18.T18_SCHEMA,
                rows = listOf(Triple(0, 5, 0.134f), Triple(5, 6, 0.11167f), Triple(11, 7, 0.09571f)),
                returnVariant = returnVariant,
            )
    }

    override fun name(): String {
        return NAME
    }
}
