// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction

/** 兼容层中间规格：三个直读器（YAML 主题 / 皮肤包 / 自定义 JSON）共用，再映射到 LayoutModel。 */
data class CompatKey(
    val label: String,
    val widthWeight: Double = 1.0,
    val text: String = "",
    /** 点按动作；null = 直送组字文本（label/text）。 */
    val tap: SkinAction? = null,
    val swipeUp: SkinAction? = null,
    val swipeDown: SkinAction? = null,
    val swipeLeft: SkinAction? = null,
    val swipeRight: SkinAction? = null,
    val longPress: List<SkinAction>? = null,
)
data class CompatStyleSnapshot(val backgroundPath: String? = null, val accentColor: String? = null, val mappingText: String = "")
data class CompatLayout(val layoutId: String, val name: String, val rows: List<List<CompatKey>>, val style: CompatStyleSnapshot)

object CompatLayoutMapper {
    /**
     * 把中间规格映射为 Hime 运行时可消费的 LayoutModel。
     * stableId 行列确定（`r{row}c{idx}-{label.hashCode()}`）：同 label + 同列号
     * 在不同行不再撞 id；身份仍与行列坐标分离（落盘后重排不改存量键 id，
     * 此处只是导入期首次分配）。
     * 动作按直读器给定的 tap/swipe/longPress 原样保留，不再全压成 Text；
     * 未给动作时回落为 Text 直送组字。
     */
    fun toLayoutModel(layout: CompatLayout): LayoutModel {
        val rows = layout.rows.mapIndexed { rowIdx, row ->
            row.mapIndexed { idx, key ->
                val label = key.label.ifBlank { key.text }
                LayoutKeyModel(
                    stableId = "r${rowIdx}c${idx}-${key.label.hashCode()}",
                    label = label,
                    widthWeight = key.widthWeight.coerceAtLeast(0.1),
                    rowSpan = 1,
                    alignSpanEnd = false,
                    tap = key.tap ?: SkinAction.Text(key.text.ifBlank { label }),
                    swipeUp = key.swipeUp,
                    swipeDown = key.swipeDown,
                    longPress = key.longPress,
                    swipeLeft = key.swipeLeft,
                    swipeRight = key.swipeRight,
                )
            }
        }
        return LayoutModel(layoutId = layout.layoutId, name = layout.name, rows = rows)
    }
}
