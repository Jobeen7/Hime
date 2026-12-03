// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** S7/D3 响应看门狗定时器：布防／撤防／重布／调度失败。 */
class AsrProcessingTimeoutTest {

    private class FakeScheduler {
        var delayMs: Long? = null
        var task: (() -> Unit)? = null
        var cancelled = false
        val scheduler: (Long, () -> Unit) -> (() -> Unit) = { delay, t ->
            delayMs = delay
            task = t
            { cancelled = true }
        }

        fun fire() {
            val t = task
            task = null
            t?.invoke()
        }
    }

    @Test
    fun schedule_firesOnceWithGivenDelay() {
        val fake = FakeScheduler()
        val timeout = AsrProcessingTimeout(fake.scheduler)
        var fired = 0
        timeout.schedule(10_000L) { fired++ }
        assertTrue(timeout.isScheduled)
        assertEquals(10_000L, fake.delayMs)
        fake.fire()
        assertEquals(1, fired)
        assertFalse(timeout.isScheduled)
        // 已到时再调 fire：任务已取走，不重复触发。
        fake.fire()
        assertEquals(1, fired)
    }

    @Test
    fun cancel_preventsFiring() {
        val fake = FakeScheduler()
        val timeout = AsrProcessingTimeout(fake.scheduler)
        var fired = 0
        timeout.schedule(10_000L) { fired++ }
        timeout.cancel()
        assertFalse(timeout.isScheduled)
        assertTrue(fake.cancelled)
        fake.fire()
        assertEquals(0, fired)
    }

    @Test
    fun reschedule_cancelsPreviousAndFiresNew() {
        val fake = FakeScheduler()
        val timeout = AsrProcessingTimeout(fake.scheduler)
        var fired = 0
        timeout.schedule(10_000L) { fired += 1 }
        val firstTask = fake.task
        timeout.schedule(20_000L) { fired += 10 }
        assertTrue(fake.cancelled)
        assertEquals(20_000L, fake.delayMs)
        // 重布产生新任务（旧任务已撤防，不再是当前任务）。
        assertTrue(fake.task !== firstTask)
        fake.fire()
        assertEquals(10, fired)
    }

    @Test
    fun schedulerFailure_isSilent_noWatchdog() {
        val timeout = AsrProcessingTimeout({ _, _ -> throw RuntimeException("scheduler boom") })
        // 调度抛错不得把调用方炸掉：只表现为无看门狗。
        timeout.schedule(10_000L) { throw AssertionError("must not fire") }
        assertFalse(timeout.isScheduled)
        timeout.cancel()
    }

    @Test
    fun cancel_withoutSchedule_isNoop() {
        val timeout = AsrProcessingTimeout(FakeScheduler().scheduler)
        timeout.cancel()
        assertFalse(timeout.isScheduled)
    }
}
