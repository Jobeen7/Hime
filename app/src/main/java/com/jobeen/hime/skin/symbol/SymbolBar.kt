// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.symbol

/**
 * 符号栏类型记忆与打开态（重点候选 8-6）：
 *
 * - 类型记住、打开态不记住——类型经 [SymbolBarTypeStore] 持久化
 *   （接线层注入偏好实现），打开态只存在于 [SymbolBarState] 实例内；
 * - 类型切换走生产侧 [SymbolBarState.switchType]（第七遍 w7-g2
 *   N7-P3-4：零生产调用的 SymbolBarTypeCycler 已删）。
 *
 * 注意：本文件曾经的 JSON 规格解析（`SymbolBarKey`／`SymbolBarSpec`／
 * `SymbolBarParser`，皮肤顶层 `symbolBar` 节点）已随 G2-N-P2-B 删除——
 * 全树无生产调用方、无皮肤文件用该节点；活的符号键模型在
 * [com.jobeen.hime.skin.symbolbar.SymbolBarConfig]（YAML 解析）。
 */

/**
 * 符号栏类型记忆存储（重点候选 8-6）：
 * 类型记住、打开态不记住——类型经本接口持久化（接线层注入
 * 偏好实现），打开态只存在于 SymbolBarState 实例内。
 */
interface SymbolBarTypeStore {
    fun load(): String?
    fun save(type: String?)
}

/** 内存实现（默认；接线层可替换为偏好实现以跨进程记住类型）。 */
class InMemorySymbolBarTypeStore : SymbolBarTypeStore {
    private var stored: String? = null
    override fun load(): String? = stored
    override fun save(type: String?) {
        stored = type
    }
}

/**
 * 符号栏状态：每次新建实例时打开态恒为关闭（不记住），类型从
 * 存储恢复（记住）；切换类型即写存储。
 */
class SymbolBarState(
    private val store: SymbolBarTypeStore = InMemorySymbolBarTypeStore(),
) {
    var currentType: String? = store.load()
        private set

    var isOpen: Boolean = false
        private set

    fun open() {
        isOpen = true
    }

    fun close() {
        isOpen = false
    }

    fun switchType(type: String) {
        currentType = type
        store.save(type)
    }
}
