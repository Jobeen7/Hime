// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import com.jobeen.hime.input.keyboard.key.KeyboardAction
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 组合动作分发行为（G3-M1）：窗口路径与分发层共用同一分发器，
 * delay 之后的动作不得在延时到期前分发；嵌套 combine 的子动作
 * 同样逐个经 dispatch（窗口拦截不被绕过，G3-m1）。
 */
class CombineActionDispatcherTest {

    private fun commit(text: String) = KeyboardAction.CommitAction(text)

    /** 记录已分发动作与待执行的延时续发（手动触发，模拟到期）。 */
    private class Harness {
        val dispatched = mutableListOf<KeyboardAction>()
        val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
        val dispatcher = CombineActionDispatcher(
            dispatch = { dispatched += it },
            schedule = { delayMs, block -> scheduled += delayMs to block },
        )

        fun fireNext() {
            val (_, block) = scheduled.removeAt(0)
            block()
        }
    }

    @Test
    fun `delay defers rest until scheduled block fires`() {
        val h = Harness()
        h.dispatcher.dispatchCombine(
            listOf(commit("a"), KeyboardAction.DelayAction(500), commit("b")),
        )
        assertEquals(listOf(commit("a")), h.dispatched)
        assertEquals(listOf(500L), h.scheduled.map { it.first })
        h.fireNext()
        assertEquals(listOf(commit("a"), commit("b")), h.dispatched)
    }

    @Test
    fun `multiple delays defer each segment in order`() {
        val h = Harness()
        h.dispatcher.dispatchCombine(
            listOf(
                commit("a"), KeyboardAction.DelayAction(100),
                commit("b"), KeyboardAction.DelayAction(200),
                commit("c"),
            ),
        )
        assertEquals(listOf(commit("a")), h.dispatched)
        h.fireNext()
        assertEquals(listOf(commit("a"), commit("b")), h.dispatched)
        assertEquals(listOf(200L), h.scheduled.map { it.first })
        h.fireNext()
        assertEquals(listOf(commit("a"), commit("b"), commit("c")), h.dispatched)
    }

    @Test
    fun `nested combine sub actions go through dispatch with delay honored`() {
        val h = Harness()
        h.dispatcher.dispatchCombine(
            listOf(
                KeyboardAction.CombineAction(
                    listOf(
                        KeyboardAction.LayoutSwitchAction("numeric"),
                        KeyboardAction.DelayAction(50),
                        commit("x"),
                    ),
                ),
            ),
        )
        // 嵌套子动作逐个经 dispatch（窗口层 transformed 由此拦截），
        // 且嵌套内的 delay 同样延后其后的动作。
        assertEquals(
            listOf(KeyboardAction.LayoutSwitchAction("numeric")),
            h.dispatched,
        )
        h.fireNext()
        assertEquals(
            listOf(KeyboardAction.LayoutSwitchAction("numeric"), commit("x")),
            h.dispatched,
        )
    }

    @Test
    fun `no delay dispatches all immediately and schedules nothing`() {
        val h = Harness()
        h.dispatcher.dispatchCombine(listOf(commit("a"), commit("b")))
        assertEquals(listOf(commit("a"), commit("b")), h.dispatched)
        assertEquals(emptyList<Long>(), h.scheduled.map { it.first })
    }

    @Test
    fun `zero delay and trailing delay schedule nothing`() {
        val h = Harness()
        h.dispatcher.dispatchCombine(
            listOf(commit("a"), KeyboardAction.DelayAction(0), commit("b")),
        )
        assertEquals(listOf(commit("a"), commit("b")), h.dispatched)
        h.dispatcher.dispatchCombine(
            listOf(commit("c"), KeyboardAction.DelayAction(300)),
        )
        assertEquals(listOf(commit("a"), commit("b"), commit("c")), h.dispatched)
        assertEquals(emptyList<Long>(), h.scheduled.map { it.first })
    }
}
