// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import com.jobeen.hime.data.merge.LayoutEditorModel
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.skin.model.SkinAction
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/**
 * 可视化布局编辑器的草稿（纯函数层，JVM 可单测）。
 *
 * 只操作 Hime 已有的 [LayoutModel]，不新建模型；键身份以 stableId
 * 为准，重排只改顺序不改 id（[LayoutEditorModel.reorder] 的既有
 * 口径，丢键直接拒绝）。新建 26 键种子走 [MergeWiring.keyLayoutGenerate]
 * （[com.jobeen.hime.data.merge.KeyLayoutGen] 的既有入口）；9/14/18
 * 键的按方案生成属于 F05，不在本编辑器里另造一套。
 *
 * 草稿是不可变值：每次改动返回新草稿，非法操作返回 null（调用方
 * 保留旧草稿并展示原因）；保存前必须过 [validate]，有问题一律
 * 拒绝保存并逐条展示。
 *
 * [sourceTree] 是读入时的原始 JSON 树（可空）：保存时由
 * [com.jobeen.hime.skin.compat.LayoutModelJson] 据此把模型未覆盖
 * 的未知节点原样带回文件，不剥除、不静默丢弃。
 */
class LayoutEditorDraft(
    val model: LayoutModel,
    val sourceTree: JsonObject? = null,
) {
    fun validate(): List<LayoutIssue> = LayoutEditorValidator.validate(model)

    fun rename(name: String): LayoutEditorDraft? {
        if (name.isBlank()) return null
        return LayoutEditorDraft(model.copy(name = name.trim()), sourceTree)
    }

    fun setHeightPercent(value: Double?): LayoutEditorDraft? {
        if (value != null &&
            (value.isNaN() || value < LayoutEditorValidator.MIN_HEIGHT_PERCENT ||
                value > LayoutEditorValidator.MAX_HEIGHT_PERCENT)
        ) return null
        return LayoutEditorDraft(model.copy(heightPercent = value), sourceTree)
    }

    fun addRow(at: Int? = null): LayoutEditorDraft {
        val rows = model.rows.toMutableList()
        val index = at?.coerceIn(0, rows.size) ?: rows.size
        rows.add(index, listOf(newKey(label = "", tap = null)))
        return LayoutEditorDraft(model.copy(rows = rows), sourceTree)
    }

    fun removeRow(row: Int): LayoutEditorDraft? {
        if (row !in model.rows.indices || model.rows.size <= 1) return null
        val rows = model.rows.toMutableList().also { it.removeAt(row) }
        return LayoutEditorDraft(model.copy(rows = rows), sourceTree)
    }

    fun moveRow(row: Int, delta: Int): LayoutEditorDraft? {
        val target = row + delta
        if (row !in model.rows.indices || target !in model.rows.indices) return null
        val rows = model.rows.toMutableList()
        val moved = rows.removeAt(row)
        rows.add(target, moved)
        return LayoutEditorDraft(model.copy(rows = rows), sourceTree)
    }

    fun addKey(row: Int, key: LayoutKeyModel? = null): LayoutEditorDraft? {
        if (row !in model.rows.indices) return null
        val rows = model.rows.mapIndexed { i, r ->
            if (i != row) r else r + (key ?: newKey(label = "", tap = null))
        }
        return LayoutEditorDraft(model.copy(rows = rows), sourceTree)
    }

    fun removeKey(row: Int, col: Int): LayoutEditorDraft? {
        if (row !in model.rows.indices) return null
        val keys = model.rows[row]
        if (col !in keys.indices || keys.size <= 1) return null
        val rows = model.rows.mapIndexed { i, r ->
            if (i != row) r else r.filterIndexed { j, _ -> j != col }
        }
        return LayoutEditorDraft(model.copy(rows = rows), sourceTree)
    }

    /** 行内移键：经 [LayoutEditorModel.reorder] 按 stableId 重排，丢键拒绝。 */
    fun moveKey(row: Int, fromCol: Int, toCol: Int): LayoutEditorDraft? {
        if (row !in model.rows.indices) return null
        val keys = model.rows[row]
        if (fromCol !in keys.indices || toCol !in keys.indices) return null
        val reordered = LayoutEditorModel.reorder(
            keys.map { it.stableId },
            listOf(fromCol to toCol),
        ) ?: return null
        if (!LayoutEditorModel.validateIds(reordered)) return null
        val byId = keys.associateBy { it.stableId }
        val newRow = reordered.mapNotNull { byId[it] }
        if (newRow.size != keys.size) return null
        val rows = model.rows.mapIndexed { i, r -> if (i != row) r else newRow }
        return LayoutEditorDraft(model.copy(rows = rows), sourceTree)
    }

    fun updateKey(row: Int, col: Int, key: LayoutKeyModel): LayoutEditorDraft? {
        if (row !in model.rows.indices) return null
        val keys = model.rows[row]
        if (col !in keys.indices) return null
        if (key.stableId != keys[col].stableId) return null
        val rows = model.rows.mapIndexed { i, r ->
            if (i != row) r else r.mapIndexed { j, k -> if (j != col) k else key }
        }
        return LayoutEditorDraft(model.copy(rows = rows), sourceTree)
    }

    /** 侧栏键更新（整页预览检查器）：stableId 不符/无栏/越界拒绝。 */
    fun updateAuxKey(index: Int, key: LayoutKeyModel): LayoutEditorDraft? {
        val bar = model.auxBar ?: return null
        if (index !in bar.keys.indices) return null
        if (key.stableId != bar.keys[index].stableId) return null
        val keys = bar.keys.mapIndexed { i, k -> if (i != index) k else key }
        return LayoutEditorDraft(model.copy(auxBar = bar.copy(keys = keys)), sourceTree)
    }

    /** 侧栏键上下移（检查器）：越界拒绝。 */
    fun moveAuxKey(index: Int, delta: Int): LayoutEditorDraft? {
        val bar = model.auxBar ?: return null
        val target = index + delta
        if (index !in bar.keys.indices || target !in bar.keys.indices) return null
        val keys = bar.keys.toMutableList()
        val moved = keys.removeAt(index)
        keys.add(target, moved)
        return LayoutEditorDraft(model.copy(auxBar = bar.copy(keys = keys)), sourceTree)
    }

    /** 侧栏键删除（检查器）：最后一键拒绝，栏不留空壳。 */
    fun removeAuxKey(index: Int): LayoutEditorDraft? {
        val bar = model.auxBar ?: return null
        if (index !in bar.keys.indices || bar.keys.size <= 1) return null
        val keys = bar.keys.filterIndexed { i, _ -> i != index }
        return LayoutEditorDraft(model.copy(auxBar = bar.copy(keys = keys)), sourceTree)
    }

    companion object {
        /** 新键 id：8 位随机 hex，随文件落盘，与行列坐标分离。 */
        fun newStableId(): String = UUID.randomUUID().toString().replace("-", "").take(8)

        /**
         * 新键：默认宽度取行内均分（调用方在加键后按行键数重算均分，
         * 见 [withEqualWidths]）；点按缺省为输入标签文字，标签为空
         * 时点按为空——保存校验会报 missing_tap／empty_tap，不静默
         * 补一个动作。
         */
        fun newKey(
            label: String,
            tap: SkinAction? = SkinAction.Text(label),
            widthWeight: Double = 1.0,
        ): LayoutKeyModel = LayoutKeyModel(
            stableId = newStableId(),
            label = label,
            widthWeight = widthWeight,
            rowSpan = 1,
            alignSpanEnd = false,
            tap = tap,
            swipeUp = null,
            swipeDown = null,
            longPress = null,
        )

        /** 空白布局：单行单键（校验会要求补点按动作，不直接当成品保存）。 */
        fun newBlank(layoutId: String, name: String): LayoutEditorDraft {
            val model = LayoutModel(
                layoutId = layoutId,
                name = name.ifBlank { layoutId },
                rows = listOf(listOf(newKey(label = "", tap = null))),
            )
            return LayoutEditorDraft(model)
        }

        /**
         * 26 键种子：按 [MergeWiring.keyLayoutGenerate] 的 26 字母分组
         * 排成 10/9/7 三行（出厂 26 键行型），每键点按即输入该字母，
         * 行内均分宽度。分组非法或字母表不完整时返回 null。
         */
        fun newSeeded26(layoutId: String, name: String, alphabet: String = "abcdefghijklmnopqrstuvwxyz"): LayoutEditorDraft? {
            val groups = MergeWiring.keyLayoutGenerate(26, alphabet)
            if (groups.size != 26 || !MergeWiring.keyLayoutIsValid(groups, alphabet)) return null
            val rowSizes = listOf(10, 9, 7)
            val rows = mutableListOf<List<LayoutKeyModel>>()
            var cursor = 0
            for (size in rowSizes) {
                val row = groups.subList(cursor, cursor + size).map { g ->
                    newKey(label = g, tap = SkinAction.Text(g), widthWeight = 1.0 / size)
                }
                rows += row
                cursor += size
            }
            return LayoutEditorDraft(
                LayoutModel(layoutId = layoutId, name = name.ifBlank { layoutId }, rows = rows),
            )
        }

    }
}

/** 把指定行的键宽改成行内均分（加键／删键后保持行和为 1.0）。末键
 * 吸收浮点余数（`1.0 - share × (n-1)`），使行和精确为 1.0。 */
fun LayoutEditorDraft.withEqualWidths(row: Int): LayoutEditorDraft? {
    if (row !in model.rows.indices) return null
    val keys = model.rows[row]
    if (keys.isEmpty()) return null
    val share = 1.0 / keys.size
    val rows = model.rows.mapIndexed { i, r ->
        if (i != row) r else r.mapIndexed { idx, k ->
            k.copy(
                widthWeight = if (idx == keys.lastIndex) 1.0 - share * (keys.size - 1) else share,
            )
        }
    }
    return LayoutEditorDraft(model.copy(rows = rows), sourceTree)
}
