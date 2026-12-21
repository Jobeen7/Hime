// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import org.junit.Assert.assertEquals
import org.junit.Test

/** 三滑杆字号比例单调化存量迁移：旧 0=100%、1–29 钳 30%、30–100 原值。 */
class KeyboardPagePrefsFontPercentTest {
    @Test fun legacyZeroIsFullSize() {
        assertEquals(100, migrateLegacyFontPercent(0))
        assertEquals(100, migrateLegacyFontPercent(null))
    }
    @Test fun legacyBelowFloorKeepsConsumedFloor() {
        assertEquals(30, migrateLegacyFontPercent(1))
        assertEquals(30, migrateLegacyFontPercent(10))
        assertEquals(30, migrateLegacyFontPercent(29))
    }
    @Test fun legacyInRangeKept() {
        assertEquals(30, migrateLegacyFontPercent(30))
        assertEquals(65, migrateLegacyFontPercent(65))
        assertEquals(100, migrateLegacyFontPercent(100))
    }
    @Test fun monotonic() {
        var prev = 0
        for (v in listOf(30, 40, 50, 60, 70, 80, 90, 100)) {
            val m = migrateLegacyFontPercent(v)
            assertEquals(true, m > prev)
            prev = m
        }
    }
}
