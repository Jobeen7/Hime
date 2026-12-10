// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 环形缓冲丢弃计数：溢出（满时丢最旧）与相邻去重分开计，
 * 容量 1000 条不变；seq 单调递增、溢出后不断口可查。
 */
class AppLogBufferDroppedTest {

    private fun entry(i: Int) =
        AppLogEntry("00:00:00.000", 4, "T", "m$i")

    @Test
    fun dedupCountedSeparatelyFromOverflow() {
        AppLogBuffer.clear()
        val (_, d0) = AppLogBuffer.droppedCounts()
        val e = AppLogEntry("00:00:00.000", 4, "T", "same")
        AppLogBuffer.appendEntry(e)
        AppLogBuffer.appendEntry(e)
        val (_, d1) = AppLogBuffer.droppedCounts()
        assertEquals(d0 + 1, d1)
        // 去重不产生溢出、不多占槽位
        assertEquals(1, AppLogBuffer.entries.value.size)
        AppLogBuffer.clear()
    }

    @Test
    fun overflowCountedAndCapacityStays1000() {
        AppLogBuffer.clear()
        val (o0, _) = AppLogBuffer.droppedCounts()
        repeat(1001) { i -> AppLogBuffer.appendEntry(entry(i)) }
        val (o1, _) = AppLogBuffer.droppedCounts()
        assertEquals(o0 + 1, o1)
        val entries = AppLogBuffer.entries.value
        assertEquals(1000, entries.size)
        // 溢出后 seq 不断口可查：首尾 seq 差 999
        assertEquals(999L, entries.last().seq - entries.first().seq)
        // 最旧一条（m0）已被丢出
        assertTrue(entries.none { it.message == "m0" })
        assertTrue(entries.any { it.message == "m1000" })
        AppLogBuffer.clear()
    }
}
