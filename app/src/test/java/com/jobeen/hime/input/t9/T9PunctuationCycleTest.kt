// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.t9

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 九宫格快捷符号循环：短连点只替换上一次打出的符号，不追加。 */
class T9PunctuationCycleTest {
    private val symbols = listOf("，", "。", "？", "！", "、", "…")

    @Test
    fun firstTapInsertsFirstSymbol() {
        val cycle = T9PunctuationCycle()
        val edit = cycle.next(symbols, "你好", 100.0, 1)
        assertEquals(T9PunctuationCycle.Edit(index = 0, text = "，", replacing = null, expectedContext = "你好"), edit)
    }

    @Test
    fun repeatWithinIntervalReplacesPreviousSymbol() {
        val cycle = T9PunctuationCycle()
        // 首按：写出前上下文是空串。
        val first = cycle.next(symbols, "", 100.0, 1)!!
        // 写出已落地（宿主上下文现为 "，"），按预测文本布防。
        cycle.record(first, symbols, "，", 100.0, 1)
        // 0.5 秒内再按：替换 "，" 为 "。"。
        val second = cycle.next(symbols, "，", 100.5, 1)!!
        assertEquals(1, second.index)
        assertEquals("。", second.text)
        assertEquals("，", second.replacing)
    }

    @Test
    fun repeatAfterIntervalStartsFresh() {
        val cycle = T9PunctuationCycle()
        val first = cycle.next(symbols, "", 0.0, 1)!!
        cycle.record(first, symbols, "，", 0.0, 1)
        // 0.8 秒整已出间隔：全新开始，再打首符号。
        // 基点取 0.0：100.8−100.0 在 double 下略小于 0.8，
        // 边界用大基点测不准，0.8−0.0 恒等于 0.8。
        val second = cycle.next(symbols, "，", 0.8, 1)!!
        assertNull(second.replacing)
        assertEquals("，", second.text)
    }

    @Test
    fun contextChangedByOtherTextStartsFresh() {
        val cycle = T9PunctuationCycle()
        val first = cycle.next(symbols, "", 100.0, 1)!!
        cycle.record(first, symbols, "，", 100.0, 1)
        // 0.5 秒内但光标前已不是 "，"（中间插了别的字）：全新开始。
        val second = cycle.next(symbols, "，好", 100.5, 1)!!
        assertNull(second.replacing)
        assertEquals("，", second.text)
    }

    @Test
    fun revisionChangeStartsFresh() {
        val cycle = T9PunctuationCycle()
        val first = cycle.next(symbols, "", 100.0, 1)!!
        cycle.record(first, symbols, "，", 100.0, 1)
        // 会话纪元变了（中间起了组字或按了别的键）：全新开始。
        val second = cycle.next(symbols, "，", 100.5, 2)!!
        assertNull(second.replacing)
    }

    @Test
    fun cycleWrapsAroundToFirstSymbol() {
        val cycle = T9PunctuationCycle()
        val two = listOf("，", "。")
        val first = cycle.next(two, "", 100.0, 1)!!
        cycle.record(first, two, "，", 100.0, 1)
        val second = cycle.next(two, "，", 100.5, 1)!!
        assertEquals("。", second.text)
        cycle.record(second, two, "。", 100.5, 1)
        // 到列尾再按：绕回首符号。
        val third = cycle.next(two, "。", 101.0, 1)!!
        assertEquals("，", third.text)
        assertEquals("。", third.replacing)
    }

    @Test
    fun unlandedWriteIsNeverReplaced() {
        val cycle = T9PunctuationCycle()
        val first = cycle.next(symbols, "", 100.0, 1)!!
        // 写出后读到的上下文仍是写出前的空串（文档代理滞后）：
        // 预测文本与观测到的旧上下文相等，仍布防。
        cycle.record(first, symbols, "", 100.0, 1)
        // 但下一次点按时宿主上下文仍是空串——写出根本没落地：
        // 不满足“上下文以 “，” 结尾”，全新开始，不删旧文。
        val second = cycle.next(symbols, "", 100.5, 1)!!
        assertNull(second.replacing)
        assertEquals("，", second.text)
    }

    @Test
    fun resetForgetsArmedState() {
        val cycle = T9PunctuationCycle()
        val first = cycle.next(symbols, "", 100.0, 1)!!
        cycle.record(first, symbols, "，", 100.0, 1)
        cycle.reset()
        val second = cycle.next(symbols, "，", 100.5, 1)!!
        assertNull(second.replacing)
    }

    @Test
    fun emptySymbolListYieldsNoEdit() {
        val cycle = T9PunctuationCycle()
        assertNull(cycle.next(emptyList(), "", 100.0, 1))
        assertNull(cycle.next(listOf("，", ""), "", 100.0, 1))
    }
}
