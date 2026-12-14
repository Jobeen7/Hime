// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

/**
 * 编辑器草稿撤销/重做历史（纯逻辑，JVM 可单测）。
 *
 * 来源仓布局文件编辑器有 undo/redo 全程历史；Hime 此前只有
 * 助手应用的一步撤销，手动编辑改错无路可退。本类只管值栈：
 * push 新值清重做栈、同值不重复入栈、容量有界丢最旧。
 * 调用方负责把 undo/redo 返回值写回草稿状态。
 */
class DraftHistory<T>(private val capacity: Int = 50) {

    private val undoStack = ArrayDeque<T>()
    private val redoStack = ArrayDeque<T>()

    var current: T? = null
        private set

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun push(value: T) {
        if (value == current) return
        current?.let { undoStack.addLast(it) }
        while (undoStack.size >= capacity.coerceAtLeast(1)) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        current = value
    }

    fun undo(): T? {
        if (undoStack.isEmpty()) return null
        current?.let { redoStack.addLast(it) }
        val previous = undoStack.removeLast()
        current = previous
        return previous
    }

    fun redo(): T? {
        if (redoStack.isEmpty()) return null
        current?.let { undoStack.addLast(it) }
        val next = redoStack.removeLast()
        current = next
        return next
    }
}
