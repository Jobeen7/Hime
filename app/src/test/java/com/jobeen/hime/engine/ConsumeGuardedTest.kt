// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * consumeGuarded（P1-1）：actions / jobs 两条消费循环的共用守卫。
 * 单条抛 Error（OOM/StackOverflow）也不得杀死循环，下一条仍执行；
 * 只有 CancellationException 重抛、终止循环。
 */
class ConsumeGuardedTest {

    @Test
    fun errorInOneItem_doesNotKillLoop_nextItemStillRuns() {
        val items = Channel<Int>(10)
        items.trySend(1)
        items.trySend(2)
        items.trySend(3)
        items.close()
        val ran = mutableListOf<Int>()
        val failures = mutableListOf<Pair<Throwable, Int>>()
        runBlocking {
            consumeGuarded(
                items = items,
                onItem = {
                    if (it == 1) throw OutOfMemoryError("boom")
                    ran += it
                },
                onFailure = { t, item -> failures += t to item },
            )
        }
        assertEquals("Error 只丢该条，后续条目仍执行", listOf(2, 3), ran)
        assertEquals(1, failures.size)
        assertTrue(failures[0].first is OutOfMemoryError)
        assertEquals(1, failures[0].second)
    }

    @Test
    fun exceptionInOneItem_doesNotKillLoop() {
        val items = Channel<Int>(10)
        items.trySend(1)
        items.trySend(2)
        items.close()
        val ran = mutableListOf<Int>()
        runBlocking {
            consumeGuarded(
                items = items,
                onItem = {
                    if (it == 1) throw RuntimeException("boom")
                    ran += it
                },
                onFailure = { _, _ -> },
            )
        }
        assertEquals(listOf(2), ran)
    }

    @Test
    fun cancellationException_isRethrownAndStopsLoop() {
        val items = Channel<Int>(10)
        items.trySend(1)
        items.trySend(2)
        items.close()
        val ran = mutableListOf<Int>()
        val cancelled = mutableListOf<Int>()
        try {
            runBlocking {
                consumeGuarded(
                    items = items,
                    onItem = {
                        if (it == 1) throw CancellationException("cancel")
                        ran += it
                    },
                    onFailure = { _, _ -> fail("取消不得走 onFailure") },
                    onCancelled = { _, item -> cancelled += item },
                )
            }
            fail("CancellationException 必须重抛")
        } catch (_: CancellationException) {
            // 预期：取消终止循环。
        }
        assertTrue("取消后下一条不再执行", ran.isEmpty())
        assertEquals(listOf(1), cancelled)
    }
}
