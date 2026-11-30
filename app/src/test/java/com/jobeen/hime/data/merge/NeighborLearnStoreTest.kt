// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NeighborLearnStoreTest {

    @Test fun encodeDecodeRoundTrip() {
        val counts = mapOf(('g' to 'f') to 3, ('s' to 'j') to 12)
        val encoded = NeighborLearnStore.encode(counts)
        assertEquals(counts, NeighborLearnStore.decode(encoded))
    }

    @Test fun encodeEmptyIsEmpty() {
        assertEquals("", NeighborLearnStore.encode(emptyMap()))
        assertTrue(NeighborLearnStore.decode("").isEmpty())
        assertTrue(NeighborLearnStore.decode(null).isEmpty())
    }

    @Test fun decodeToleratesGarbage() {
        // 非法项只丢不抛；合法项照收。
        val decoded = NeighborLearnStore.decode("g>f=3,zzz,g>f,G>f=3,g>f=x,s>j=2,")
        assertEquals(mapOf(('g' to 'f') to 3, ('s' to 'j') to 2), decoded)
    }

    @Test fun encodeCapsCountAndEntries() {
        assertEquals("g>f=99", NeighborLearnStore.encode(mapOf(('g' to 'f') to 500)))
        val many = ('a'..'z').flatMap { w -> ('a'..'z').map { i -> (w to i) to 1 } }.toMap()
        assertEquals(NeighborLearnStore.MAX_ENTRIES, NeighborLearnStore.decode(NeighborLearnStore.encode(many)).size)
        assertEquals(NeighborLearnStore.MAX_ENTRIES, NeighborLearnStore.encode(many).split(',').size)
    }

    @Test fun snapshotRestoreSurvivesRestart() {
        // 模拟重启：快照 → 清内存 → 恢复后纠错仍在。
        NeighborCorrection.clearAll()
        try {
            repeat(3) { NeighborCorrection.recordMistake('g', 'f') }
            assertEquals('f', NeighborCorrection.correct('g'))
            val snapshot = NeighborCorrection.snapshot()
            NeighborCorrection.clearAll()
            assertEquals('g', NeighborCorrection.correct('g'))
            NeighborCorrection.restore(snapshot)
            assertEquals('f', NeighborCorrection.correct('g'))
            // 未达阈值不恢复为已学：2 次不纠。
            NeighborCorrection.clearAll()
            repeat(2) { NeighborCorrection.recordMistake('s', 'j') }
            val partial = NeighborCorrection.snapshot()
            NeighborCorrection.clearAll()
            NeighborCorrection.restore(partial)
            assertEquals('s', NeighborCorrection.correct('s'))
        } finally {
            NeighborCorrection.clearAll()
        }
    }

    @Test fun restoreIgnoresInvalid() {
        NeighborCorrection.clearAll()
        try {
            // 大写键与 0 计数一律丢弃，只留合法项。
            NeighborCorrection.restore(mapOf(('G' to 'f') to 5, ('g' to 'F') to 5, ('g' to 'f') to 3))
            assertEquals('f', NeighborCorrection.correct('g'))
            NeighborCorrection.restore(mapOf(('s' to 'j') to 0))
            assertEquals('s', NeighborCorrection.correct('s'))
        } finally {
            NeighborCorrection.clearAll()
        }
    }
}
