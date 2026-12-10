// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import com.jobeen.hime.input.keyboard.window.FoldKeyboardGeometry
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction

/**
 * 分体键盘配置（纯函数，不持 View）：逐行拆点模型。
 *
 * 每行在 [rowBreaks] 指定的位置切开（第 i 项 = 第 i 行左半的键数，
 * 缺省 = 行中点），左右两半中间留出缺口；缺口宽按间隙模型算，
 * 渲染侧把缺口落成行链内一个不可见占位格（与跨行键 spacer 同机制），
 * 两半的键仍走同一条行链、各自可点。
 *
 * 行内空格键在模型层剖半：左右各得一个半宽空格（宽权重减半），
 * 两边拇指都能按到空格；两半共用同一动作标识（同一 tap、同一
 * stableId，不新增注册身份），渲染侧不复制键定义——行链只插分体
 * 缺口占位格，空格键本体仍以一个注册身份进键注册表，剖半只发生在
 * 模型层 [cut]/[splitRows] 的权重分配里。缺口宽由 [gap] 按行内键
 * 最小宽度算，空格行另按每半不小于 [MIN_SPLIT_SPACE_HALF_DP]
 * （44dp）留底，空格优先于中缝。
 *
 * 激活（[Activation]）：OFF 永不分；AUTOMATIC 只在宽面（默认
 * >600dp，如横屏手机/平板）上分；ALWAYS 任何宽度都分。
 * 间隙：automaticGap 开时缺口随宽度自动张开（宽面超出 560dp
 * 内容宽的部分让给缺口），关时按 [gapFraction] 取宽度占比；
 * 生效缺口另受每键最小 28dp 与行内键距约束，算出的缺口小于
 * 键距时视为 0（不分）。
 */
data class SplitConfiguration(
    val activation: Activation = Activation.AUTOMATIC,
    val rowBreaks: List<Int> = emptyList(),
    val gapFraction: Double = DEFAULT_GAP_FRACTION,
    val automaticGap: Boolean = true,
) {

    /** 分体何时出现，与 automaticGap（缺口怎么算）独立。 */
    enum class Activation {
        /** 已存的拆点与间距保留，但行永不切开。 */
        OFF,

        /** 只在宽面上分。 */
        AUTOMATIC,

        /** 任何宽度都分，用户明确要两半。 */
        ALWAYS,
    }

    /** 一行切开后的两半。 */
    data class SplitRow(
        val left: List<LayoutKeyModel>,
        val right: List<LayoutKeyModel>,
    ) {
        val keys: List<LayoutKeyModel> get() = left + right

        /** 每半都有键（单键行不可切时两半之一可空，仅该情形放行）。 */
        val hasKeyInEachHalf: Boolean
            get() = (left.isNotEmpty() && right.isNotEmpty()) || (left.size + right.size == 1)
    }

    /** 本分体在该宽度（dp）下是否真的出现。 */
    fun isActive(
        widthDp: Double,
        automaticAboveDp: Double = AUTOMATIC_ABOVE_DP,
    ): Boolean = when (activation) {
        Activation.OFF -> false
        Activation.ALWAYS -> true
        Activation.AUTOMATIC -> widthDp.isFinite() && widthDp > automaticAboveDp
    }

    /** 该宽度下要渲染的分体（不出现返回 null）；返回的副本在内存里
     * 记为 ALWAYS，避免内层变窄后自动规则二次把它关掉。 */
    fun resolvedForWidth(
        widthDp: Double,
        automaticAboveDp: Double = AUTOMATIC_ABOVE_DP,
    ): SplitConfiguration? {
        if (!isActive(widthDp, automaticAboveDp)) return null
        return copy(activation = Activation.ALWAYS)
    }

    /** 第 [row] 行的拆点（左半键数），不看宽度激活规则。 */
    fun breakIndex(row: Int, keyCount: Int): Int {
        if (keyCount <= 1) return keyCount
        val requested =
            if (row in rowBreaks.indices) rowBreaks[row] else (keyCount + 1) / 2
        return minOf(keyCount - 1, maxOf(1, requested))
    }

    /** 该宽度下第 [row] 行的拆点，不出现返回 null。 */
    fun breakIndex(row: Int, keyCount: Int, widthDp: Double): Int? {
        if (!isActive(widthDp)) return null
        return breakIndex(row, keyCount)
    }

    /**
     * 合拢拖动是否触发：分体生效且拖动距离达到阈值；
     * 小于阈值不合拢（误触/小幅拖动不收拢），达到阈值合拢。
     * 阈值默认 [MERGE_DRAG_THRESHOLD_DP]（手势阈值惯例值，未核实）。
     */
    fun shouldMergeOnDrag(
        dragDp: Double,
        widthDp: Double,
        thresholdDp: Double = MERGE_DRAG_THRESHOLD_DP,
    ): Boolean = isActive(widthDp) && dragDp.isFinite() && dragDp >= thresholdDp

    /**
     * 中缝区间（dp）：当前缺口在行内的横向范围；不分时返回 null。
     * 两半等宽，缺口居中：[（宽 − 缺口）/ 2，（宽 + 缺口）/ 2]。
     */
    fun seamRange(widthDp: Double, keyCount: Int, hasSpaceKey: Boolean = false): ClosedRange<Double>? {
        val gapDp = gap(widthDp, keyCount, hasSpaceKey = hasSpaceKey)
        if (gapDp <= 0.0) return null
        val start = (widthDp - gapDp) / 2.0
        return start..(start + gapDp)
    }

    /** 确认卡中缝触摸是否收回：触点落在中缝区间内则收回，否则不收回。 */
    fun seamTouchRetracts(
        touchXDp: Double,
        widthDp: Double,
        keyCount: Int,
        hasSpaceKey: Boolean = false,
    ): Boolean {
        val seam = seamRange(widthDp, keyCount, hasSpaceKey) ?: return false
        return touchXDp in seam
    }

    /**
     * 该宽度下的缺口宽（dp），0 = 不分。自动缺口 = 宽面超出
     * 560dp 内容宽的部分（拇指可及上限）；手动缺口 = 宽度 ×
     * [gapFraction]。缺口不得挤占每键最小宽度与行内键距，
     * 算出的缺口小于键距时返回 0。空格行（[hasSpaceKey]）时空格
     * 占两半、每半不小于 [MIN_SPLIT_SPACE_HALF_DP]：缺口房余量按
     * 88dp 给空格留底，而不是按一枚普通键的最小宽算（空格优先于中缝）。
     */
    fun gap(
        widthDp: Double,
        keyCount: Int,
        spacingDp: Double = 4.0,
        minKeyWidthDp: Double = 28.0,
        hasSpaceKey: Boolean = false,
    ): Double {
        if (!isActive(widthDp) || keyCount <= 1) return 0.0
        val keyFloor = if (automaticGap) {
            maxOf(MIN_AUTOMATIC_KEY_WIDTH_DP, minKeyWidthDp)
        } else {
            minKeyWidthDp
        }
        val spaceFloor = if (hasSpaceKey) MIN_SPLIT_SPACE_HALF_DP * 2 else keyFloor
        val room = maxOf(0.0, widthDp - (keyCount - 1) * keyFloor - spaceFloor - (keyCount - 1) * spacingDp)
        val maximumContentWidth = MAX_THUMB_HALF_WIDTH_DP * 2
        val requested = if (automaticGap) {
            maxOf(0.0, widthDp - maximumContentWidth)
        } else {
            widthDp * gapFraction
        }
        val result = minOf(requested, room)
        return if (result > spacingDp) result else 0.0
    }

    /** 该宽度下的缺口占行宽的比例（供行链占位格用），0 = 不分；
     * 生效比例另钳进 0–0.6（几何交叉核对的上限）。 */
    fun gapFractionFor(widthDp: Double, keyCount: Int, hasSpaceKey: Boolean = false): Double {
        if (widthDp <= 0.0) return 0.0
        return (gap(widthDp, keyCount, hasSpaceKey = hasSpaceKey) / widthDp).coerceIn(0.0, MAX_GAP_FRACTION)
    }

    /**
     * 渲染侧行链缺口：第 [row] 行（行内 [inRowCount] 个键）在该宽度
     * 下的（拆点列号，缺口占比），不分返回 null。拆点列号 = 其左侧
     * 的行内键数，与行链 spacer 的列号同口径。
     */
    fun gapSpacer(row: Int, inRowCount: Int, widthDp: Double, hasSpaceKey: Boolean = false): Pair<Int, Float>? =
        gapSpacer(row, inRowCount, widthDp, hasSpaceKey, foldPanels = null)

    /**
     * 折叠屏竖折痕在键盘区内时（[foldPanels] 非空）的行链缺口：
     * 缺口按折痕居中口径（[FoldKeyboardGeometry.defaultGap]，每半占
     * 较窄那块屏的 72%）算，其余与旧口径一致；折痕不在区内时走旧口径。
     */
    fun gapSpacer(
        row: Int,
        inRowCount: Int,
        widthDp: Double,
        hasSpaceKey: Boolean = false,
        foldPanels: Pair<Float, Float>? = null,
    ): Pair<Int, Float>? {
        val fraction = if (foldPanels != null) {
            FoldKeyboardGeometry.defaultGap(widthDp.toFloat(), FoldKeyboardGeometry.GUTTER_DP, foldPanels)
                .toDouble().coerceIn(0.0, MAX_GAP_FRACTION)
        } else {
            gapFractionFor(widthDp, inRowCount, hasSpaceKey)
        }
        if (fraction <= 0.0) return null
        return breakIndex(row, inRowCount) to fraction.toFloat()
    }

    /**
     * 分体后每半空格的 dp 宽（两半等宽：半权重 ÷ 行总权重 × 行宽）。
     * 与 [spaceHalvesMeetFloor] 同口径，供调用方在模型层核对兜底。
     */
    fun spaceHalfWidthDp(spaceWeight: Double, rowTotalWeight: Double, rowWidthDp: Double): Double {
        if (spaceWeight <= 0.0 || rowTotalWeight <= 0.0 || rowWidthDp <= 0.0) return 0.0
        return (spaceWeight / 2.0) / rowTotalWeight * rowWidthDp
    }

    /** 分体后两半空格是否都不小于最小宽度兜底（每半 ≥44dp）。 */
    fun spaceHalvesMeetFloor(spaceWeight: Double, rowTotalWeight: Double, rowWidthDp: Double): Boolean =
        spaceHalfWidthDp(spaceWeight, rowTotalWeight, rowWidthDp) >= MIN_SPLIT_SPACE_HALF_DP

    /** 各行按 [rowBreaks] 切开的排布；空格键剖半（见类注）。 */
    fun splitRows(rows: List<List<LayoutKeyModel>>): List<SplitRow> =
        rows.mapIndexed { index, keys -> cut(index, keys) }

    /** 一行切开；行内有空格键时空格剖半、两边各得一半（两半共用
     * 同一 tap 动作与 stableId，不新增注册身份）。 */
    fun cut(row: Int, keys: List<LayoutKeyModel>): SplitRow {
        val spaceAt = keys.indexOfFirst { it.isSpaceKey() }
        if (spaceAt < 0) {
            val at = breakIndex(row, keys.size)
            return SplitRow(keys.take(at), keys.drop(at))
        }
        val space = keys[spaceAt]
        val half = space.copy(widthWeight = space.widthWeight / 2)
        return SplitRow(keys.take(spaceAt) + half, listOf(half) + keys.drop(spaceAt + 1))
    }

    /** 校验：缺口占比须有限且在 0–0.85 内；拆点须在每行键数内。 */
    fun validate(rowKeyCounts: List<Int>) {
        require(gapFraction.isFinite() && gapFraction in 0.0..0.85) {
            "split gapFraction out of range: $gapFraction"
        }
        require(rowBreaks.size <= rowKeyCounts.size) {
            "split rowBreaks out of range: ${rowBreaks.size} breaks for ${rowKeyCounts.size} rows"
        }
        for ((row, count) in rowBreaks.withIndex()) {
            val keys = rowKeyCounts[row]
            require(keys <= 1 || (count in 1..<keys)) {
                "split break out of range: row $row break $count for $keys keys"
            }
        }
    }

    companion object {
        /** AUTOMATIC 下分体的宽度下限（dp）： at most 此宽的面是手机尺寸，不自动分。 */
        const val AUTOMATIC_ABOVE_DP: Double = 600.0

        /** 默认缺口占比（手动模式）。 */
        const val DEFAULT_GAP_FRACTION: Double = 0.32

        /** 单半拇指可及的最大内容宽（dp），两半共 560dp。 */
        const val MAX_THUMB_HALF_WIDTH_DP: Double = 280.0

        /** 自动缺口永不把键压到的最小键宽（dp）。 */
        const val MIN_AUTOMATIC_KEY_WIDTH_DP: Double = 32.0

        /** 分体后每半空格的最小宽度（dp）：半宽低于它点不到，缺口须让路。 */
        const val MIN_SPLIT_SPACE_HALF_DP: Double = 44.0

        /**
         * 合拢拖动阈值（dp）：拖动距离达到它才合拢。
         * 手势阈值惯例值，仓库内无现成参照，未核实，由协调器核对。
         */
        const val MERGE_DRAG_THRESHOLD_DP: Double = 24.0

        /** 生效缺口占比上限（几何交叉核对值）。 */
        const val MAX_GAP_FRACTION: Double = 0.6

        /** 偏好字符串 → 激活态；未知值回落 AUTOMATIC。 */
        fun fromActivation(value: String?): Activation = when (value?.trim()?.lowercase()) {
            "off" -> Activation.OFF
            "always" -> Activation.ALWAYS
            else -> Activation.AUTOMATIC
        }

        /** 激活态 → 偏好字符串。 */
        fun activationName(activation: Activation): String = when (activation) {
            Activation.OFF -> "off"
            Activation.ALWAYS -> "always"
            Activation.AUTOMATIC -> "automatic"
        }

        /**
         * 行链缺口合并（纯函数）：已有的占位格列/宽 + 分体缺口
         * （列号，占比），按列号升序合并且返回，供行装配直接喂
         * 给行链装配函数；缺口为 null 时原样返回。
         */
        fun mergeGap(
            coveringCols: List<Int>,
            coveringWidths: List<Float>,
            gap: Pair<Int, Float>?,
        ): Pair<List<Int>, List<Float>> {
            require(coveringCols.size == coveringWidths.size)
            if (gap == null) return coveringCols to coveringWidths
            val merged = (coveringCols.zip(coveringWidths) + gap).sortedBy { it.first }
            return merged.map { it.first } to merged.map { it.second }
        }
    }
}

/** 是否空格键（点按动作为空格命令）。 */
fun LayoutKeyModel.isSpaceKey(): Boolean =
    tap is SkinAction.Command && tap.action == WhitelistAction.SPACE
