// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class ParallelInputTest {
    @Test fun neighbor_needsThree() {
        NeighborCorrection.clearAll()
        // 只学直接邻键（s 的邻键含 d、不含 j）：用邻键对验阈值。
        NeighborCorrection.recordMistake('s', 'd'); NeighborCorrection.recordMistake('s', 'd')
        assertEquals('s', NeighborCorrection.correct('s'))
        NeighborCorrection.recordMistake('s', 'd')
        assertEquals('d', NeighborCorrection.correct('s'))
        NeighborCorrection.clearAll()
    }
    @Test fun fuzzy_emptyAndLatin() {
        assertEquals("", FuzzySound.normalize(""))
        assertEquals("hello", FuzzySound.normalize("hello"))
    }
    @Test fun schemes_eight() {
        assertEquals(8, SchemePresets.all.size)
        assertNotNull(SchemePresets.byId("wanxiang"))
        assertNull(SchemePresets.byId("nope"))
    }
}
