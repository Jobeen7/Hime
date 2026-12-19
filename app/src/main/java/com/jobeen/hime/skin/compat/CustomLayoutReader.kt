// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.R
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * F10 自定义 JSON 直读：解析布局/外观文件（rows[].keys[]，label/text/width），
 * 直接在 Hime 运行时映射为 LayoutModel 规格，选即用，不经外部转换包。
 */
object CustomLayoutReader {

    const val MAX_ROWS = 64
    const val MAX_KEYS_TOTAL = 1024
    const val MAX_KEYS_PER_ROW = 128

    /**
     * FMT-m36：坏宽度不再静默回落 1.0、无 label/text 的键不再静默跳过——
     * 两者都经 [issuesOut] 记一条 issue（与 [LayoutModelJson] 同口径）。
     * 宽度非法时仍回落 1.0（行为不变），缺 label 的键仍跳过（无身份可立）。
     */
    fun parse(
        tree: JsonObject,
        layoutId: String,
        issuesOut: MutableList<LayoutModelJson.LayoutDecodeIssue>? = null,
    ): CompatLayout? {
        val name = (tree["name"] as? JsonPrimitive)?.contentOrNull ?: layoutId
        val bg = (tree["background"] as? JsonPrimitive)?.contentOrNull
        val accent = (tree["accent"] as? JsonPrimitive)?.contentOrNull
        val rowsNode = tree["rows"] as? JsonArray ?: return null
        if (rowsNode.size > MAX_ROWS) return null
        val rows = mutableListOf<List<CompatKey>>()
        var totalKeys = 0
        for ((rowIdx, rowNode) in rowsNode.withIndex()) {
            val rowObj = rowNode as? JsonObject ?: continue
            val keysNode = rowObj["keys"] as? JsonArray ?: continue
            if (keysNode.size > MAX_KEYS_PER_ROW) return null
            totalKeys += keysNode.size
            if (totalKeys > MAX_KEYS_TOTAL) return null
            val row = mutableListOf<CompatKey>()
            for (keyNode in keysNode) {
                val keyObj = keyNode as? JsonObject ?: continue
                val label = (keyObj["label"] as? JsonPrimitive)?.contentOrNull
                    ?: (keyObj["text"] as? JsonPrimitive)?.contentOrNull
                if (label == null) {
                    if ((issuesOut?.size ?: 0) < 100) issuesOut?.add(
                        LayoutModelJson.LayoutDecodeIssue(
                            R.string.layout_issue_key_label_missing, listOf(rowIdx + 1),
                        ),
                    )
                    continue
                }
                val text = (keyObj["text"] as? JsonPrimitive)?.contentOrNull ?: label
                val widthRaw = (keyObj["width"] as? JsonPrimitive)?.contentOrNull
                val widthParsed = widthRaw?.toDoubleOrNull()
                if (widthRaw != null && (widthParsed == null || widthParsed <= 0.0)) {
                    if ((issuesOut?.size ?: 0) < 100) issuesOut?.add(
                        LayoutModelJson.LayoutDecodeIssue(
                            R.string.layout_issue_key_width_invalid, listOf(rowIdx + 1, label),
                        ),
                    )
                }
                val width = if (widthParsed == null || widthParsed <= 0.0) 1.0 else widthParsed
                row.add(CompatKey(label = label, widthWeight = width.coerceIn(0.1, 10.0), text = text))
            }
            if (row.isNotEmpty()) rows.add(row.toList())
        }
        if (rows.isEmpty()) return null
        return CompatLayout(layoutId = layoutId, name = name, rows = rows, style = CompatStyleSnapshot(backgroundPath = bg, accentColor = accent))
    }
}
