// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat.cskin

import org.junit.Assert.assertTrue
import org.junit.Test

/** S5：布局树总量预算（每层 take(512) 不等于总量有界）。 */
class CskinLayoutBudgetTest {

    private fun count(nodes: List<CskinLayoutNode>): Int = nodes.sumOf { node ->
        1 + when (node) {
            is CskinLayoutNode.HStack -> count(node.subviews)
            is CskinLayoutNode.VStack -> count(node.subviews)
            is CskinLayoutNode.Cell -> 0
        }
    }

    @Test
    fun totalNodesBoundedAcrossLevels() {
        // 每层 512 个 HStack、深 4 层：无总量预算时节点数爆炸。
        // 共享同一子列表引用构造（不真展开 512^4 个对象），
        // 解析遍历仍按展开计数，预算须截断总量。
        var level: List<Any> = listOf(mapOf("Cell" to "a"))
        repeat(4) {
            val child = level
            level = List(512) { mapOf("HStack" to mapOf("subviews" to child)) }
        }
        val nodes = CskinConfigParser.parseLayoutTree(level)
        assertTrue(
            "total ${count(nodes)} > budget",
            count(nodes) <= CskinConfigParser.MAX_LAYOUT_NODES,
        )
    }
}
