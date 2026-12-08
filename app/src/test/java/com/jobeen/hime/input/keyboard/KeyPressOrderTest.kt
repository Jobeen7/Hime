package com.jobeen.hime.input.keyboard

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * §3.1-12 多指 hold 追踪单测（TDD 先行：本地内存不足，Gradle 未执行，
 * 以下测试已写、未跑，不许写成已通过）。
 *
 * 口径（对标来源 KeyPressOrder.idle）：pressDown 返回按下前是否空闲
 * （无别指按着）；release 抬手一次；reset 会话结束复位。
 */
class KeyPressOrderTest {

    @Before
    fun setUp() {
        KeyPressOrder.reset()
    }

    @After
    fun tearDown() {
        KeyPressOrder.reset()
    }

    @Test
    fun firstPressReportsIdle() {
        assertTrue(KeyPressOrder.idle)
        assertTrue(KeyPressOrder.pressDown())
        assertEquals(1, KeyPressOrder.heldCount)
        assertFalse(KeyPressOrder.idle)
    }

    @Test
    fun secondPressReportsNotIdle() {
        assertTrue(KeyPressOrder.pressDown())
        assertFalse(KeyPressOrder.pressDown())
        assertEquals(2, KeyPressOrder.heldCount)
        assertFalse(KeyPressOrder.idle)
    }

    @Test
    fun releaseReturnsToIdle() {
        KeyPressOrder.pressDown()
        KeyPressOrder.pressDown()
        KeyPressOrder.release()
        assertFalse(KeyPressOrder.idle)
        assertEquals(1, KeyPressOrder.heldCount)
        KeyPressOrder.release()
        assertTrue(KeyPressOrder.idle)
        assertEquals(0, KeyPressOrder.heldCount)
    }

    @Test
    fun releaseNeverGoesBelowZero() {
        KeyPressOrder.release()
        KeyPressOrder.release()
        assertEquals(0, KeyPressOrder.heldCount)
        assertTrue(KeyPressOrder.idle)
        // 漏计数后的一次正常按下/抬手仍能回到空闲
        assertTrue(KeyPressOrder.pressDown())
        KeyPressOrder.release()
        assertTrue(KeyPressOrder.idle)
    }

    @Test
    fun resetClearsHeldCount() {
        KeyPressOrder.pressDown()
        KeyPressOrder.pressDown()
        KeyPressOrder.reset()
        assertEquals(0, KeyPressOrder.heldCount)
        assertTrue(KeyPressOrder.idle)
        assertTrue(KeyPressOrder.pressDown())
    }
}
