// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import android.content.res.Resources
import androidx.annotation.StringRes
import com.jobeen.hime.R

/**
 * 可视化布局编辑器的校验（纯函数，JVM 可单测）。
 *
 * 宽度口径（与 [LayoutModel] 的“文件存原始值”裁定一致，但编辑器
 * 存的是行内占比）：[LayoutKeyModel.widthWeight] 在编辑器存取
 * 时是行宽占比（0, 1]，行内占比之和必须 ≤ 1.0。旧文件里的任意
 * 权重由 [com.jobeen.hime.skin.compat.LayoutModelJson] 在读入时
 * 只在行和 > 1.0 时按行归一成占比（与运行时 [com.jobeen.hime.skin.compat.CustomLayoutStore.keyDefs]
 * 的既有归一口径相同），行和 ≤ 1.0 的占比原样保留；存回时即为占比，不再是任意权重。
 *
 * 校验只报问题、不改模型：非法改动由编辑器在保存时拒绝并把
 * 问题逐条展示，绝不静默丢键、静默改宽。
 */
/**
 * 校验问题（第七遍 G3-P2-3）：只存 strings.xml 模板 id＋参数，
 * 由展示方按当前语言解析；[format] 按当前语言解析。
 */
data class LayoutIssue(
    /** 行下标（0 起；-1 = 整布局级问题）。 */
    val row: Int,
    /** 列下标（0 起；-1 = 整行／整布局级问题）。 */
    val column: Int,
    val code: String,
    @StringRes val template: Int,
    val args: List<Any> = emptyList(),
) {
    fun format(resources: Resources): String =
        resources.getString(template, *args.toTypedArray())
}

object LayoutEditorValidator {

    /** 行宽和上限：占比之和超过 1.0 即非法。 */
    const val MAX_ROW_SUM = 1.0

    /** 浮点比较容差：导出／导入的百分比换算允许此量级的舍入误差。 */
    const val EPSILON = 1e-6

    /** 布局高度百分比域（[LayoutModel] 四档总高字段，20–200；
     * 百分比以整屏高为基准，消费侧钳制 20–100）。 */
    const val MIN_HEIGHT_PERCENT = 20.0
    const val MAX_HEIGHT_PERCENT = 200.0

    const val MAX_ROWS = 64
    const val MAX_KEYS_TOTAL = 1024
    const val MAX_KEYS_PER_ROW = 128
    const val MAX_AUX_KEYS = 64
    const val MAX_LABEL_CHARS = 64

    /**
     * FMT-m22：校验器补三处缺口——
     * - 跨列区间：spanCol/spanColEnd 任一出现即校验 0 ≤ spanCol < spanColEnd；
     * - 悬空 styleRef：给 [keyStyles]（keyStyles 表名集合）时才校验，
     *   不给则跳过（布局文件本身不带该表，渲染期按快照 style 回落）；
     * - 长按多项：沿用既有 `long_press_too_many`（编辑器只保留首个，
     *   解码期 [com.jobeen.hime.skin.compat.LayoutModelJson] 同码记 issue）。
     */
    fun validate(model: LayoutModel, keyStyles: Set<String>? = null): List<LayoutIssue> {
        val issues = mutableListOf<LayoutIssue>()
        if (model.rows.isEmpty()) {
            issues += LayoutIssue(-1, -1, "layout_empty", R.string.layout_issue_validator_empty)
            return issues
        }
        model.heightPercent?.let { h ->
            if (h.isNaN() || h < MIN_HEIGHT_PERCENT || h > MAX_HEIGHT_PERCENT) {
                issues += LayoutIssue(
                    -1, -1, "bad_height_percent",
                    R.string.layout_issue_validator_bad_height, listOf(formatNumber(h)),
                )
            }
        }
        // 总高分档字段（D 项）：与 heightPercent 同域（20–200），同码。
        listOf(
            model.heightPercentLandscape,
            model.heightPercentTablet,
            model.heightPercentTabletLandscape,
        ).forEach { h ->
            if (h != null && (h.isNaN() || h < MIN_HEIGHT_PERCENT || h > MAX_HEIGHT_PERCENT)) {
                issues += LayoutIssue(
                    -1, -1, "bad_height_percent",
                    R.string.layout_issue_validator_bad_height, listOf(formatNumber(h)),
                )
            }
        }
        val totalKeys = model.rows.sumOf { it.size } + (model.auxBar?.keys?.size ?: 0)
        if (model.rows.size > MAX_ROWS || totalKeys > MAX_KEYS_TOTAL ||
            model.rows.any { it.size > MAX_KEYS_PER_ROW } ||
            (model.auxBar?.keys?.size ?: 0) > MAX_AUX_KEYS
        ) {
            issues += LayoutIssue(
                -1, -1, "too_many_keys",
                R.string.layout_issue_yaml_too_many_keys,
                listOf(model.name, MAX_KEYS_TOTAL),
            )
        }
        val seenIds = mutableSetOf<String>()
        model.rows.forEachIndexed { rowIdx, row ->
            if (row.isEmpty()) {
                issues += LayoutIssue(rowIdx, -1, "row_empty", R.string.layout_issue_validator_row_empty, listOf(rowIdx + 1))
                return@forEachIndexed
            }
            var sum = 0.0
            row.forEachIndexed { colIdx, key ->
                if (!seenIds.add(key.stableId)) {
                    issues += LayoutIssue(
                        rowIdx, colIdx, "duplicate_stable_id",
                        R.string.layout_issue_validator_dup_id,
                        listOf(rowIdx + 1, colIdx + 1, key.stableId),
                    )
                }
                val w = key.widthWeight
                if (w.isNaN() || w <= 0.0 || w > 1.0) {
                    issues += LayoutIssue(
                        rowIdx, colIdx, "bad_width",
                        R.string.layout_issue_validator_bad_width,
                        listOf(rowIdx + 1, colIdx + 1, formatNumber(w)),
                    )
                } else {
                    sum += w
                }
                when (val tap = key.tap) {
                    null -> issues += LayoutIssue(
                        rowIdx, colIdx, "missing_tap",
                        R.string.layout_issue_validator_missing_tap, listOf(rowIdx + 1, colIdx + 1),
                    )
                    is com.jobeen.hime.skin.model.SkinAction.Text -> if (tap.value.isEmpty()) {
                        issues += LayoutIssue(
                            rowIdx, colIdx, "empty_tap",
                            R.string.layout_issue_validator_empty_tap, listOf(rowIdx + 1, colIdx + 1),
                        )
                    }
                    else -> Unit
                }
                val longPress = key.longPress
                if (longPress != null && longPress.size > 1) {
                    issues += LayoutIssue(
                        rowIdx, colIdx, "long_press_too_many",
                        R.string.layout_issue_validator_long_press_too_many,
                        listOf(rowIdx + 1, colIdx + 1, longPress.size),
                    )
                }
                if (key.rowSpan < 1) {
                    issues += LayoutIssue(
                        rowIdx, colIdx, "bad_row_span",
                        R.string.layout_issue_validator_bad_row_span,
                        listOf(rowIdx + 1, colIdx + 1, key.rowSpan),
                    )
                }
                if (key.spanCol != null || key.spanColEnd != null) {
                    val spanOk = key.spanCol != null && key.spanColEnd != null &&
                        key.spanCol >= 0 && key.spanCol < key.spanColEnd
                    if (!spanOk) {
                        issues += LayoutIssue(
                            rowIdx, colIdx, "bad_span",
                            R.string.layout_issue_validator_bad_span,
                            listOf(
                                rowIdx + 1, colIdx + 1,
                                key.spanCol?.toString() ?: "?",
                                key.spanColEnd?.toString() ?: "?",
                            ),
                        )
                    }
                }
                key.styleRef?.let { ref ->
                    if (keyStyles != null && ref !in keyStyles) {
                        issues += LayoutIssue(
                            rowIdx, colIdx, "dangling_style_ref",
                            R.string.layout_issue_validator_dangling_style_ref,
                            listOf(rowIdx + 1, colIdx + 1, ref),
                        )
                    }
                }
            }
            if (sum > MAX_ROW_SUM + EPSILON) {
                issues += LayoutIssue(
                    rowIdx, -1, "row_width_over",
                    R.string.layout_issue_validator_row_width_over,
                    listOf(rowIdx + 1, formatNumber(sum)),
                )
            }
        }
        return issues
    }

    /** 仅供校验消息：去掉无意义的尾零，NaN／无穷大原样输出。 */
    internal fun formatNumber(v: Double): String {
        if (v.isNaN() || v.isInfinite()) return v.toString()
        val s = "%.4f".format(v).trimEnd('0').trimEnd('.')
        return s.ifEmpty { "0" }
    }
}
