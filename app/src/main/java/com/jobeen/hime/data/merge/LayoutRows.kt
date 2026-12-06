// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 布局行装配（纯函数）：把统一键位 [LayoutImport.KeyDef] 装成可渲染行。
 * 键值后缀约定（与 LayoutImport 展平一致）：`value;w=<宽>;r=<行号>`，
 * 无后缀时缺省宽 1.0；行号缺失的有效键按出现顺序每 10 键一行兜底。
 * 显式行号键原地成行（行号保持顺序，行内按输入顺序），兜底行插在
 * 显式行之后。空与全非法返回空，绝不抛异常。
 */
object LayoutRows {

    data class RowKey(val label: String, val text: String, val width: Double)

    private const val FALLBACK_PER_ROW = 10
    private const val MAX_WIDTH = 10.0

    fun build(keys: List<LayoutImport.KeyDef>): List<List<RowKey>> {
        data class Parsed(val key: RowKey, val row: Int?)
        val parsed = mutableListOf<Parsed>()
        for (k in keys) {
            if (k.label.isBlank()) continue
            val parts = k.value.split(';')
            val text = parts[0].trim()
            if (text.isEmpty()) continue
            var width = 1.0
            var row: Int? = null
            for (part in parts.drop(1)) {
                val p = part.trim()
                if (p.startsWith("w=")) {
                    p.removePrefix("w=").toDoubleOrNull()?.let {
                        if (it.isFinite()) width = it.coerceIn(0.1, MAX_WIDTH)
                    }
                } else if (p.startsWith("r=")) {
                    row = p.removePrefix("r=").toIntOrNull()?.takeIf { it >= 0 }
                }
            }
            parsed.add(Parsed(RowKey(k.label.trim(), text, width), row))
        }
        if (parsed.isEmpty()) return emptyList()

        val explicit = parsed.filter { it.row != null }
        val fallback = parsed.filter { it.row == null }
        val rows = mutableListOf<List<RowKey>>()
        // 显式行：按行号分组，行号升序，行内保持输入序
        for ((_, group) in explicit.groupBy { it.row ?: 0 }.toSortedMap()) {
            rows.add(group.map { it.key })
        }
        // 兜底行：每 10 键一行
        for (chunk in fallback.chunked(FALLBACK_PER_ROW)) {
            rows.add(chunk.map { it.key })
        }
        return rows.filter { it.isNotEmpty() }
    }
}
