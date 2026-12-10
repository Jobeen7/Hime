package com.jobeen.hime.skin.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P4 主线程阻塞看门狗：滞后上报、延时重投、停止语义（手动调度驱动）。
 *
 * 重投口径（Jime 2602a9ef「看门狗重投加延时修烧电」）：立即重投等于
 * 主线程空转死循环（Jime 真机实测：诊断模式开着、后台 1 小时 CPU 56 分钟），
 * 故重投只走延时通道（TICK_INTERVAL_MS = 100L）；立即投递数恒为 1。
 */
class MainThreadWatchdogTest {

    private class Harness(
        var now: Long = 0L,
        onLag: ((Long) -> Unit)? = null,
    ) {
        val posts = mutableListOf<Runnable>()
        val removes = mutableListOf<Runnable>()
        /** (runnable, delayMs)：延时重投通道（修后唯一重投路）。 */
        val delayedPosts = mutableListOf<Pair<Runnable, Long>>()
        val lags = mutableListOf<Long>()
        val watchdog = MainThreadWatchdog(
            post = { r -> posts.add(r) },
            remove = { r -> removes.add(r) },
            postDelayed = { r, delayMs -> delayedPosts.add(r to delayMs) },
            clockMs = { now },
            onLag = onLag ?: { lag -> lags += lag },
        )

        /** 跑最近一次调度的 tick（首投走 posts，重投走 delayedPosts）。 */
        fun runLastTick() {
            (delayedPosts.lastOrNull()?.first ?: posts.last()).run()
        }
    }

    @Test
    fun lagOverThreshold_reportsOnceAndRepostsWithDelay() {
        val h = Harness()
        h.watchdog.start()
        assertEquals(1, h.posts.size)
        assertEquals(0, h.delayedPosts.size)
        h.now = 1500L
        h.runLastTick()
        assertEquals(listOf(1500L), h.lags)
        assertEquals(1, h.posts.size)
        assertEquals(1, h.delayedPosts.size)
        assertEquals(MainThreadWatchdog.TICK_INTERVAL_MS, h.delayedPosts.single().second)
        h.now = 1600L
        h.runLastTick()
        assertEquals(listOf(1500L), h.lags)
        assertEquals(1, h.posts.size)
        assertEquals(2, h.delayedPosts.size)
    }

    @Test
    fun lagAtOrUnderThreshold_noReport() {
        val h = Harness()
        h.watchdog.start()
        h.now = 1000L
        h.runLastTick()
        assertTrue(h.lags.isEmpty())
        assertEquals(1, h.posts.size)
        assertEquals(1, h.delayedPosts.size)
        h.now = 1500L
        h.runLastTick()
        assertTrue(h.lags.isEmpty())
    }

    @Test
    fun stop_preventsTickWork() {
        val h = Harness()
        h.watchdog.start()
        val tick = h.posts.single()
        h.watchdog.stop()
        assertEquals(listOf(tick), h.removes)
        h.now = 5000L
        tick.run()
        assertTrue(h.lags.isEmpty())
        assertEquals(1, h.posts.size)
        assertEquals(0, h.delayedPosts.size)
    }

    @Test
    fun stopFromOnLag_noRepost() {
        lateinit var h: Harness
        h = Harness(onLag = { lag ->
            h.lags.add(lag)
            h.watchdog.stop()
        })
        h.watchdog.start()
        h.now = 2000L
        h.runLastTick()
        assertEquals(listOf(2000L), h.lags)
        assertEquals(1, h.posts.size)
        assertEquals(0, h.delayedPosts.size)
    }

    @Test
    fun doubleStart_postsOnce() {
        val h = Harness()
        h.watchdog.start()
        h.watchdog.start()
        assertEquals(1, h.posts.size)
    }

    /**
     * 回归（Jime 2602a9ef）：重投只走延时通道，立即投递数恒为 1，
     * 延时恒等于 TICK_INTERVAL_MS（100ms）。
     */
    @Test
    fun repostUsesDelay_notImmediatePost() {
        val h = Harness()
        h.watchdog.start()
        assertEquals(1, h.posts.size)
        assertEquals(0, h.delayedPosts.size)
        h.runLastTick()
        assertEquals(1, h.posts.size)
        assertEquals(1, h.delayedPosts.size)
        assertEquals(MainThreadWatchdog.TICK_INTERVAL_MS, h.delayedPosts.single().second)
        h.runLastTick()
        assertEquals(1, h.posts.size)
        assertEquals(2, h.delayedPosts.size)
        assertTrue(h.delayedPosts.all { it.second == MainThreadWatchdog.TICK_INTERVAL_MS })
    }
}
