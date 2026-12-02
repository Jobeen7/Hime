// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateWeightStoreTest {

    @Test fun roundTrip() {
        val counts = mapOf("你好" to 3, "吗" to 1)
        assertEquals(counts, CandidateWeightStore.decode(CandidateWeightStore.encode(counts)))
    }

    @Test fun escapesCommaEqualsBackslash() {
        val counts = mapOf("a,b=c\\d" to 2, "你，好" to 1)
        assertEquals(counts, CandidateWeightStore.decode(CandidateWeightStore.encode(counts)))
    }

    @Test fun emptyAndIllegal() {
        assertEquals("", CandidateWeightStore.encode(emptyMap()))
        assertTrue(CandidateWeightStore.decode("").isEmpty())
        assertTrue(CandidateWeightStore.decode(null).isEmpty())
        val decoded = CandidateWeightStore.decode("好=3,坏,=2,差=x,多=500")
        assertEquals(mapOf("好" to 3, "多" to 99), decoded)
    }

    @Test fun capEntries() {
        val many = (0 until 600).associate { "词$it" to 1 }
        assertEquals(CandidateWeightStore.MAX_ENTRIES, CandidateWeightStore.decode(CandidateWeightStore.encode(many)).size)
    }
}
