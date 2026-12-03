package com.jobeen.hime.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * B1：InitActivity 60 秒分档提示的纯函数单测（无 Robolectric，
 * 只碰 companion 的纯函数，不实例化 Activity）。
 */
class InitActivityTest {

    @Test
    fun stillWaitingDelay_fullAtStart() {
        assertEquals(60_000L, InitActivity.stillWaitingDelayMs(0L))
    }

    @Test
    fun stillWaitingDelay_remainingMidway() {
        assertEquals(15_000L, InitActivity.stillWaitingDelayMs(45_000L))
    }

    @Test
    fun stillWaitingDelay_zeroAtThreshold() {
        assertEquals(0L, InitActivity.stillWaitingDelayMs(60_000L))
    }

    @Test
    fun stillWaitingDelay_clampedPastThreshold() {
        assertEquals(0L, InitActivity.stillWaitingDelayMs(90_000L))
    }
}
