// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.t9

/**
 * 九宫格快捷符号层（C18）：九宫格下句号键空闲点按依次打出的符号列。
 *
 * 按九宫格快捷符号模型实现：缺省文件即未改动的默认列，用户编辑前
 * 不写盘；文件读写在 [T9QuickSymbolPrefs]，模型本身不碰 IO，纯 JVM
 * 可单测。九宫格本体不动，本层只挂在九宫格布局下。
 */
enum class T9QuickSymbolError {
    INVALID_SYMBOLS,
    INVALID_SLOT,
    MALFORMED_FILE,
}

/** [T9QuickSymbolStore] 编辑与读取抛出的异常。 */
class T9QuickSymbolException(
    val error: T9QuickSymbolError,
) : Exception("t9 quick symbols: " + error.name)

/**
 * 用户九宫格快捷符号槽的值类型。
 *
 * 文件缺失即未改动的默认列；写盘前不产生任何文件。
 */
data class T9QuickSymbolSnapshot(
    val version: Int = 1,
    val symbols: String = T9QuickSymbolStore.DEFAULT_SYMBOLS,
) {
    /** 按顺序排列的槽字符。 */
    val characters: List<Char> get() = symbols.toList()
}

object T9QuickSymbolStore {
    /** 默认快捷符号序列。 */
    const val DEFAULT_SYMBOLS: String = "，。？！、…"

    /** 字形数不约束 Unicode 存储；整个符号串另有字节上限。 */
    const val MAXIMUM_FILE_BYTES: Int = 16 * 1024

    /** 快捷符号列最多容纳的槽位数。 */
    const val MAXIMUM_SLOTS: Int = 12

    /**
     * 合法列：非空、不超槽位上限、不含空白／控制字符。
     *
     * 一个槽恰好是一个可绘制的 BMP 字符——循环绘制与
     * [replaceSlotResult] 寻址都按单 Char 计：代理区（surrogate）
     * 一律拒绝，存下的列永远不会含半个增补平面字符。
     */
    fun isValid(symbols: String): Boolean {
        if (symbols.isEmpty()) return false
        if (symbols.encodeToByteArray().size > MAXIMUM_FILE_BYTES) return false
        if (symbols.codePointCount(0, symbols.length) > MAXIMUM_SLOTS) return false
        return symbols.none { it.isWhitespace() || it.isISOControl() || it.isSurrogate() }
    }

    /**
     * 整列显式编辑：替换最近一次存下的列。重复符号直接拒绝，
     * 不静默改掉用户要求的顺序。
     *
     * 返回新快照与是否真的变了（重选已存的列不写盘）。
     */
    @Throws(T9QuickSymbolException::class)
    fun replaceSymbolsResult(
        current: T9QuickSymbolSnapshot?,
        symbols: String,
    ): Pair<T9QuickSymbolSnapshot, Boolean> {
        if (!isValid(symbols) || symbols.toSet().size != symbols.length) {
            throw T9QuickSymbolException(T9QuickSymbolError.INVALID_SYMBOLS)
        }
        if (current != null && current.symbols == symbols) return current to false
        return T9QuickSymbolSnapshot(symbols = symbols) to true
    }

    /**
     * 替换一个槽：永远以最近一次存下的值为准，不认调用方手里
     * 的旧列。显式选回显示中的默认值仍会持久化；重选已存的值
     * 不写盘。
     */
    @Throws(T9QuickSymbolException::class)
    fun replaceSlotResult(
        current: T9QuickSymbolSnapshot?,
        index: Int,
        symbol: String,
    ): Pair<T9QuickSymbolSnapshot, Boolean> {
        if (symbol.length != 1 || !isValid(symbol)) {
            throw T9QuickSymbolException(T9QuickSymbolError.INVALID_SYMBOLS)
        }
        val existing = current ?: T9QuickSymbolSnapshot()
        val values = existing.symbols.toMutableList()
        if (index !in values.indices) throw T9QuickSymbolException(T9QuickSymbolError.INVALID_SLOT)
        values[index] = symbol[0]
        val updated = values.joinToString("")
        // 整列规则复核结果列：槽编辑绝不能造出整列编辑会拒绝的
        // 重复或不可渲染列。
        if (!isValid(updated) || updated.toSet().size != updated.length) {
            throw T9QuickSymbolException(T9QuickSymbolError.INVALID_SYMBOLS)
        }
        if (current != null && existing.symbols == updated) return existing to false
        return T9QuickSymbolSnapshot(symbols = updated) to true
    }
}
