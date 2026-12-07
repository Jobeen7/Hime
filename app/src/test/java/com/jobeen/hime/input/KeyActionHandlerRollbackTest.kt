package com.jobeen.hime.input

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G4-P3-4：上屏回退的 runCatching 包 suspend 的 revert 会吞掉取消——
 * 取消判 0 字、账本空即误弹空回退提示。取消必须重抛、不弹提示。
 */
class KeyActionHandlerRollbackTest {

    @Test
    fun cancelledRevert_showsNoToast() = runBlocking {
        var toasts = 0
        val job = launch {
            handleRollbackOutcome(
                revert = {
                    delay(60_000)
                    1
                },
                ledgerSize = { 0 },
                showEmptyToast = { toasts++ },
            )
        }
        delay(100)
        job.cancel()
        job.join()
        assertEquals(0, toasts)
        assertTrue(job.isCancelled)
    }

    @Test
    fun failingRevert_showsToastWhenLedgerEmpty() = runBlocking {
        var toasts = 0
        handleRollbackOutcome(
            revert = { throw IllegalStateException("delete failed") },
            ledgerSize = { 0 },
            showEmptyToast = { toasts++ },
        )
        assertEquals(1, toasts)
    }

    @Test
    fun zeroDeleted_withLedgerEntries_showsNoToast() = runBlocking {
        var toasts = 0
        handleRollbackOutcome(
            revert = { 0 },
            ledgerSize = { 2 },
            showEmptyToast = { toasts++ },
        )
        assertEquals(0, toasts)
    }

    @Test
    fun deletedPositive_showsNoToast() = runBlocking {
        var toasts = 0
        handleRollbackOutcome(
            revert = { 3 },
            ledgerSize = { 0 },
            showEmptyToast = { toasts++ },
        )
        assertEquals(0, toasts)
    }
}
