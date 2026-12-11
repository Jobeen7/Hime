// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

/**
 * 可视化布局编辑器的纯函数模型。
 * 键身份以 stableId 为准：重排只改顺序不改 ID，丢键直接拒绝。
 * 网络/文件 IO 全部在调用方，热路径不做 IO。
 */
object LayoutEditorModel {
    fun reorder(ids: List<String>, moves: List<Pair<Int, Int>>): List<String>? {
        val cur = ids.toMutableList()
        if (cur.toSet().size != cur.size) return null
        for (m in moves) {
            val from = m.first; val to = m.second
            if (from < 0 || from >= cur.size || to < 0 || to >= cur.size) return null
            val v = cur.removeAt(from)
            cur.add(to, v)
        }
        if (cur.toSet() != ids.toSet()) return null
        return cur
    }

    fun validateIds(ids: List<String>): Boolean {
        if (ids.isEmpty()) return false
        if (ids.toSet().size != ids.size) return false
        for (id in ids) if (id.trim().length == 0) return false
        return true
    }
}

