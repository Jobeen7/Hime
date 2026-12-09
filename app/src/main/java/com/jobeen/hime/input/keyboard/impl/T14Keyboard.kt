// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.skin.layout.CompactLayoutGenerator
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.pack.LayoutPackStore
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
 * 14 键紧凑拼音键盘（紧凑布局思路，自研）：
 * QWERTY 行内相邻键合并的 14 个字母键（qw/er/ty/ui/op/as/df/gh/
 * jk/l/zx/cv/bn/m），点按发首字母、长按发次字母，同一词库与学习词，
 * 组合消歧见 PinYinUtil.possibleCompactCombinations 与 native
 * CompactPinyinMap。侧栏／标点模式／回车变体与 T9 同口径。
 *
 * 行和（每行行内宽＋覆盖 span 宽＝1.0，spanScale＝1）：
 * - 行 0：侧栏 .15＋4×.1675＋退格 .18＝1.0
 * - 行 1：侧栏 .15＋5×.134＋换行 .18＝1.0
 * - 行 2：侧栏 .15＋5×.134＋回车 .18（跨行）＝1.0
 * - 行 3：.15＋.13＋.41＋.13＝.82＋回车跨行 .18＝1.0
 *
 * JSON aux_bar 接线（A2 口径）：构造时取 `pack-9-18-26keys` 的
 * `wanxiang_14key` 模型转 7 个侧栏项传入 [CompactKeyboard]；无候选时
 * 侧栏喂 7 符号＋自定义入口，有候选时仍喂拼音，取不到模型时回落
 * 用户符号栏。栏宽仍为 15%（本批不动，见研究报告 §6）。
 */
@SuppressLint("ViewConstructor")
class T14Keyboard(
    context: Context,
    colors: KeyboardColors.ColorScheme,
    layout: List<List<KeyDef>> = effectiveLayout(
        EnterKeyVariant.resolve(context),
    ),
    /** JSON aux_bar 侧栏项（取不到传 null → 回落用户符号栏）。 */
    auxBarDefs: List<KeyDef>? = resolveAuxBarDefs(context),
) : CompactKeyboard(
    context,
    colors,
    layout,
    NAME,
    auxBarDefs = auxBarDefs,
) {

    companion object {
        const val NAME = "T14"

        /**
         * JSON aux_bar 取模型（现读现解，构造时调一次，不进热路径；
         * 包未列／资产缺失／无此键盘返回 null → 回落用户符号栏）。
         */
        fun resolveAuxBarDefs(context: Context): List<KeyDef>? =
            auxBarDefsFor(
                LayoutPackStore.modelForKeyboard(context, "pack-9-18-26keys", "wanxiang_14key"),
            )

        /**
         * 模型 → 侧栏项（纯映射，单测 T14AuxBarWiringTest 覆盖）：
         * 无模型／无栏／空栏 → null（回落用户符号栏）；有栏 →
         * [LayoutKeyDefBuilder.toSidePanelDefs] 的 7 项。
         */
        internal fun auxBarDefsFor(model: LayoutModel?): List<KeyDef>? =
            model?.let { LayoutKeyDefBuilder.toSidePanelDefs(it) }?.takeIf { it.isNotEmpty() }

        /** 出厂布局（皮肤 v3 下线后无覆写）。 */
        fun effectiveLayout(returnVariant: Variant): List<List<KeyDef>> =
            buildLayout(returnVariant)

        /** 出厂布局（纯函数）：分组按 QWERTY 顺序流排，行宽和见类注释。 */
        fun buildLayout(returnVariant: Variant): List<List<KeyDef>> {
            val groups = CompactLayoutGenerator.groupingFor(14)?.groups
                ?: error("unreachable T14 grouping")
            fun key(index: Int, width: Float) = compactAlphabetKey(
                groups[index].letters, width,
                id = when (index) {
                    0 -> KeyIds.T14.T14_KEY_1
                    1 -> KeyIds.T14.T14_KEY_2
                    2 -> KeyIds.T14.T14_KEY_3
                    3 -> KeyIds.T14.T14_KEY_4
                    4 -> KeyIds.T14.T14_KEY_5
                    5 -> KeyIds.T14.T14_KEY_6
                    6 -> KeyIds.T14.T14_KEY_7
                    7 -> KeyIds.T14.T14_KEY_8
                    8 -> KeyIds.T14.T14_KEY_9
                    9 -> KeyIds.T14.T14_KEY_10
                    10 -> KeyIds.T14.T14_KEY_11
                    11 -> KeyIds.T14.T14_KEY_12
                    12 -> KeyIds.T14.T14_KEY_13
                    else -> KeyIds.T14.T14_KEY_14
                },
            )
            return listOf(
                listOf(
                    sidePannelKey(rowSpan = 3, visableRow = 4),
                    key(0, 0.1675f), key(1, 0.1675f), key(2, 0.1675f), key(3, 0.1675f),
                    backspaceKey(0.18f, id = KeyIds.T14.T14_DELETE),
                ),
                listOf(
                    key(4, 0.134f), key(5, 0.134f), key(6, 0.134f), key(7, 0.134f), key(8, 0.134f),
                    newlineKey(0.18f, id = KeyIds.T14.T14_NEWLINE),
                ),
                listOf(
                    key(9, 0.134f), key(10, 0.134f), key(11, 0.134f), key(12, 0.134f), key(13, 0.134f),
                    returnKey(percentWidth = 0.18f, rowSpan = 2, variant = returnVariant, id = KeyIds.T14.T14_ENTER),
                ),
                listOf(
                    layoutSwitchKey("?123", NumberKeyboard.NAME, percentWidth = 0.15f, id = KeyIds.T14.T14_LAYOUT_NUMBER),
                    peroidKey(percentWidth = 0.13f, id = KeyIds.T14.T14_PERIOD),
                    spaceKey(percentWidth = 0.41f, id = KeyIds.T14.T14_SPACE),
                    schemaSwitchKey(0.13f, id = KeyIds.T14.T14_SCHEMA),
                ),
            )
        }
    }

    override fun name(): String {
        return NAME
    }
}
