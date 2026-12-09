// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.impl

import android.content.Context
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.window.FoldKeyboardGeometry
import com.jobeen.hime.input.keyboard.window.KeyboardFoldState
import com.jobeen.hime.input.keyboard.window.OneHandMode
import com.jobeen.hime.input.keyboard.window.T9SplitPlacement
import com.jobeen.hime.skin.layout.SplitConfiguration

/**
 * 折叠屏九键分体（§3.2-19）：九键拆成数字、字母两半拼进同一条行链，
 * 默认左半数字、右半字母；中缝对调按钮点一下换边并记住。
 * 拼法复用既有分体行链机制（[SplitConfiguration] 拆点 + 缺口占位格），
 * 不新增渲染容器：数字半与字母半只是同一行的前后两段，缺口仍是
 * 行链内一个不可见占位格。纯函数（除 [shouldSplit] 读偏好）可单测。
 *
 * 侧栏（跨行键）在行链里恒放最左（BaseKeyboard 的 span bias 只认列 0），
 * 与它在行内列表里的位置无关；数字半的侧栏去掉，只留九键半那一个。
 * 数字半的删除键与九键半的删除键走同一条 BackspaceAction 管线，
 * 组字中删码由引擎处理，不另设删除分流。
 */
object T9SplitLayout {

    /** 中缝对调按钮的直径（dp）。 */
    const val SWAP_BUTTON_DP = 40f

    /** 拼好的两半行 + 每行拆点（左半行内键数）。 */
    data class Combined(val rows: List<List<KeyDef>>, val rowBreaks: List<Int>)

    /**
     * 九键分体是否启用：分体开且当前宽面激活，且不是悬浮/单手/横屏封顶
     * （那几态键盘不铺满窗口，折痕口径不适用）。
     */
    fun shouldSplit(context: Context): Boolean {
        if (MergeWiring.isFloatingOn(context)) return false
        if (MergeWiring.oneHandMode(context) != OneHandMode.OFF) return false
        if (MergeWiring.isLandscapeCentered(context)) return false
        val dm = context.resources.displayMetrics
        val widthDp = (dm.widthPixels / dm.density).toDouble()
        return MergeWiring.splitConfiguration(context).isActive(widthDp)
    }

    /** 出厂九键 + 数字半按 [numbersRight] 拼成两半行（分体变体布局）。 */
    fun combine(
        returnVariant: KeyDef.Appearance.Variant,
        numbersRight: Boolean,
    ): Combined = combine(
        NumberKeyboard.buildLayout(returnVariant, splitHalf = true),
        T9Keyboard.buildLayout(returnVariant, splitHalf = true),
        numbersRight,
    )

    /**
     * 两半行拼合：每行 = 左半行内键 + 右半行内键；数字半的侧栏去掉。
     * 拆点 = 左半行内键数（跨行键不计入行内键，与行链列号同口径）。
     */
    fun combine(
        numbersRows: List<List<KeyDef>>,
        t9Rows: List<List<KeyDef>>,
        numbersRight: Boolean,
    ): Combined {
        require(numbersRows.size == t9Rows.size) { "t9 split halves must have the same row count" }
        val numbers = numbersRows.map { row ->
            row.filterNot { it.appearance is KeyDef.Appearance.SidePannel }
        }
        val rows = numbers.indices.map { i ->
            val left = if (numbersRight) t9Rows[i] else numbers[i]
            val right = if (numbersRight) numbers[i] else t9Rows[i]
            left + right
        }
        val rowBreaks = numbers.indices.map { i ->
            val leftHalf = if (numbersRight) t9Rows[i] else numbers[i]
            leftHalf.count { it.appearance.rowSpan <= 1 }
        }
        return Combined(rows, rowBreaks)
    }

    /** 拼合行的拆点（只与左右顺序有关，与回车变体无关）。 */
    fun rowBreaks(numbersRight: Boolean): List<Int> =
        combine(KeyDef.Appearance.Variant.Normal, numbersRight).rowBreaks

    /** 九键分体的分体配置：恒分，拆点按拼合行，不走宽面激活规则。 */
    fun splitConfiguration(rowBreaks: List<Int>): SplitConfiguration =
        SplitConfiguration(activation = SplitConfiguration.Activation.ALWAYS, rowBreaks = rowBreaks)

    /**
     * 竖折痕在键盘区内时两块屏的宽（dp）：固定键盘铺满窗口，区左缘按 0 算；
     * 0.85 铺满规则在 [FoldKeyboardGeometry.splitPanels] 内把关，
     * 单手/悬浮/横屏封顶由 [shouldSplit] 先行排除。
     */
    fun foldPanels(widthDp: Float): Pair<Float, Float>? =
        FoldKeyboardGeometry.splitPanels(KeyboardFoldState.fold, 0f, widthDp)

    /**
     * 中缝对调按钮的位置（与渲染侧同一道缺口口径算，保证按钮落在中缝正中）。
     * 只在分体启用时调用。
     */
    fun placement(widthDp: Float, numbersRight: Boolean): T9SplitPlacement {
        val combined = combine(KeyDef.Appearance.Variant.Normal, numbersRight)
        val cfg = splitConfiguration(combined.rowBreaks)
        val panels = foldPanels(widthDp)
        val row0Count = combined.rows[0].count { it.appearance.rowSpan <= 1 }
        val gapFraction = cfg.gapSpacer(
            0, row0Count, widthDp.toDouble(), hasSpaceKey = false, foldPanels = panels,
        )?.second ?: 0f
        return T9SplitPlacement.resolve(widthDp, panels, FoldKeyboardGeometry.GUTTER_DP, gapFraction)
    }
}
