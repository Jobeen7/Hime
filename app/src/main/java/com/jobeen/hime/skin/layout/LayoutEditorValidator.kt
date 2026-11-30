// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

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
data class LayoutIssue(
    /** 行下标（0 起；-1 = 整布局级问题）。 */
    val row: Int,
    /** 列下标（0 起；-1 = 整行／整布局级问题）。 */
    val column: Int,
    val code: String,
    val message: String,
)

object LayoutEditorValidator {

    /** 行宽和上限：占比之和超过 1.0 即非法。 */
    const val MAX_ROW_SUM = 1.0

    /** 浮点比较容差：导出／导入的百分比换算允许此量级的舍入误差。 */
    const val EPSILON = 1e-6

    /** 布局高度百分比域（[LayoutModel.heightPercent] 的既有域 50–200）。 */
    const val MIN_HEIGHT_PERCENT = 50.0
    const val MAX_HEIGHT_PERCENT = 200.0

    fun validate(model: LayoutModel): List<LayoutIssue> {
        val issues = mutableListOf<LayoutIssue>()
        if (model.rows.isEmpty()) {
            issues += LayoutIssue(-1, -1, "layout_empty", "布局没有任何行")
            return issues
        }
        model.heightPercent?.let { h ->
            if (h.isNaN() || h < MIN_HEIGHT_PERCENT || h > MAX_HEIGHT_PERCENT) {
                issues += LayoutIssue(
                    -1, -1, "bad_height_percent",
                    "布局高度 ${formatNumber(h)} 超出 ${MIN_HEIGHT_PERCENT.toInt()}–${MAX_HEIGHT_PERCENT.toInt()}",
                )
            }
        }
        val seenIds = mutableSetOf<String>()
        model.rows.forEachIndexed { rowIdx, row ->
            if (row.isEmpty()) {
                issues += LayoutIssue(rowIdx, -1, "row_empty", "第 ${rowIdx + 1} 行没有任何按键")
                return@forEachIndexed
            }
            var sum = 0.0
            row.forEachIndexed { colIdx, key ->
                if (!seenIds.add(key.stableId)) {
                    issues += LayoutIssue(
                        rowIdx, colIdx, "duplicate_stable_id",
                        "第 ${rowIdx + 1} 行第 ${colIdx + 1} 键与其它键重名（id ${key.stableId}）",
                    )
                }
                val w = key.widthWeight
                if (w.isNaN() || w <= 0.0 || w > 1.0) {
                    issues += LayoutIssue(
                        rowIdx, colIdx, "bad_width",
                        "第 ${rowIdx + 1} 行第 ${colIdx + 1} 键宽度 ${formatNumber(w)} 不在 (0, 1] 内",
                    )
                } else {
                    sum += w
                }
                when (val tap = key.tap) {
                    null -> issues += LayoutIssue(
                        rowIdx, colIdx, "missing_tap",
                        "第 ${rowIdx + 1} 行第 ${colIdx + 1} 键未设置点按动作",
                    )
                    is com.jobeen.hime.skin.model.SkinAction.Text -> if (tap.value.isEmpty()) {
                        issues += LayoutIssue(
                            rowIdx, colIdx, "empty_tap",
                            "第 ${rowIdx + 1} 行第 ${colIdx + 1} 键点按动作为空文字",
                        )
                    }
                    else -> Unit
                }
                val longPress = key.longPress
                if (longPress != null && longPress.size > 1) {
                    issues += LayoutIssue(
                        rowIdx, colIdx, "long_press_too_many",
                        "第 ${rowIdx + 1} 行第 ${colIdx + 1} 键长按动作有 ${longPress.size} 个，" +
                            "键盘一次长按只能取第 1 个，请只保留 1 个",
                    )
                }
                if (key.rowSpan < 1) {
                    issues += LayoutIssue(
                        rowIdx, colIdx, "bad_row_span",
                        "第 ${rowIdx + 1} 行第 ${colIdx + 1} 键跨行数 ${key.rowSpan} 小于 1",
                    )
                }
            }
            if (sum > MAX_ROW_SUM + EPSILON) {
                issues += LayoutIssue(
                    rowIdx, -1, "row_width_over",
                    "第 ${rowIdx + 1} 行宽度和为 ${formatNumber(sum)}，超过 1.0：请调小该行按键宽度",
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
