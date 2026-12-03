// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine.rime.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** S11：通知队列丢弃计数与记日志节流。 */
class NotificationDropTrackerTest {
    @Test fun capacityIsBounded() {
        assertEquals(256, RIME_NOTIFICATION_QUEUE_CAPACITY)
    }

    @Test fun firstDropLogs() {
        val tracker = NotificationDropTracker()
        assertEquals(1L, tracker.recordDrop())
        assertTrue(tracker.shouldLog(1L))
    }

    @Test fun intermediateDropsDoNotLog() {
        val tracker = NotificationDropTracker()
        repeat(2) { tracker.recordDrop() }
        assertFalse(tracker.shouldLog(2L))
        assertFalse(tracker.shouldLog(99L))
    }

    @Test fun everyHundredthDropLogs() {
        val tracker = NotificationDropTracker()
        repeat(100) { tracker.recordDrop() }
        assertEquals(100L, tracker.totalDropped)
        assertTrue(tracker.shouldLog(100L))
        assertTrue(tracker.shouldLog(200L))
        assertFalse(tracker.shouldLog(101L))
    }
}
