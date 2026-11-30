// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.t9

import java.text.BreakIterator

/**
 * 九宫格快捷符号循环（C18）：九宫格句号键空闲点按的轮换状态机。
 *
 * 空闲点按句号键打出快捷符号列的首个符号；[INTERVAL] 内再点则
 * 替换上一次打出的符号（不追加）。每次替换都钉在实际观测到的
 * 文档上：没落到宿主的写出永远不会被替换。
 */
class T9PunctuationCycle {
    /** 一次标点写出：[text] 替换 [replacing]（全新开始时为 null）。 */
    data class Edit(
        /** [text] 在符号列中的下标。 */
        val index: Int,
        /** 要打出的符号。 */
        val text: String,
        /** 本次编辑要替换的上一次符号，无则为 null。 */
        val replacing: String? = null,
        /** 计算本次编辑时依据的文档上下文（自末尾截取的有界串）。 */
        val expectedContext: String? = null,
    )

    private data class Pending(
        val symbols: List<String>,
        val index: Int,
        val context: String,
        val timestamp: Double,
        val revision: Int,
    )

    private var pending: Pending? = null

    /**
     * 此刻点按标点键的编辑。上一按在 [INTERVAL] 内、文档未变、
     * 符号列与会话纪元都相同，即轮换到下一个符号；其余一律
     * 全新开始。
     */
    fun next(
        symbols: List<String>,
        context: String?,
        now: Double,
        revision: Int,
    ): Edit? {
        if (symbols.isEmpty() || symbols.any { it.isEmpty() }) return null
        val previous = pending
        if (previous != null &&
            context != null &&
            previous.symbols == symbols &&
            previous.revision == revision &&
            now >= previous.timestamp &&
            now - previous.timestamp < INTERVAL &&
            context.takeLastOrWhole(CONTEXT_LIMIT) == previous.context &&
            context.endsWith(symbols[previous.index])
        ) {
            val index = (previous.index + 1) % symbols.size
            return Edit(
                index = index,
                text = symbols[index],
                replacing = symbols[previous.index],
                expectedContext = previous.context,
            )
        }
        return Edit(
            index = 0,
            text = symbols[0],
            replacing = null,
            expectedContext = context?.takeLastOrWhole(CONTEXT_LIMIT),
        )
    }

    /**
     * [edit] 已写出、宿主上下文 [context] 已读取后，为下一次
     * 点按布防。
     *
     * 文档代理常仍显示写出前的文本；按*预测*文本布防，下一次
     * 点按读到的新鲜上下文必须与之相等，没落地的写出才永远
     * 不会被替换。上下文变成了别的东西、或有界上下文无法把
     * 本次写出分辨出来时，一律不布防。
     */
    fun record(
        edit: Edit,
        symbols: List<String>,
        context: String?,
        now: Double,
        revision: Int,
    ) {
        reset()
        if (edit.index !in symbols.indices || symbols[edit.index] != edit.text) return
        val expected = edit.expectedContext ?: return
        val observed = context?.takeLastOrWhole(CONTEXT_LIMIT) ?: return
        val prefix = edit.replacing?.let { expected.dropLast(it.length) } ?: expected
        val predicted = (prefix + edit.text).takeLastOrWhole(CONTEXT_LIMIT)
        if (predicted == expected) return
        if (observed != predicted && observed != expected) return
        pending =
            Pending(
                symbols = symbols,
                index = edit.index,
                context = predicted,
                timestamp = now,
                revision = revision,
            )
    }

    /** 忘掉布防态（清空、切模式、按了别的键）。 */
    fun reset() {
        pending = null
    }

    /** 最后 [limit] 个用户感知字符：截断永不落在表情序列中间。 */
    private fun String.takeLastOrWhole(limit: Int): String {
        if (length <= limit) return this
        val boundary = BreakIterator.getCharacterInstance()
        boundary.setText(this)
        var start = boundary.last()
        repeat(limit) {
            val previous = boundary.previous()
            if (previous == BreakIterator.DONE) return this
            start = previous
        }
        return substring(start)
    }

    companion object {
        /** 两按之间仍算轮换的最大间隔（秒）。 */
        const val INTERVAL: Double = 0.8

        /** 替换判定保留的最大文档上下文（字符）。 */
        const val CONTEXT_LIMIT: Int = 128
    }
}
