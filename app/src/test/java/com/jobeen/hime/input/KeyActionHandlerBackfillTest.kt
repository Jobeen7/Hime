package com.jobeen.hime.input

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G4-P2-1：异步回填（助手直填／外部真 IPC）取消后绝不再提交。
 * 旧 bug：外层只 catch (ex: Exception)，withContext 退出时交付的
 * CancellationException 落进该分支，纪元仍当前即再次 commitOrPair——
 * 重复触发分支已同步提交原文一次，旧任务又提交一次，原文上屏两次。
 * 骨架 [backfillAsyncText] 是两处 launch 体的共用实现，取消语义
 * 只此一处：取消显式重抛、回填前 ensureActive＋复检纪元。
 */
class KeyActionHandlerBackfillTest {

    @Test
    fun cancelledWork_commitsNothing() = runBlocking {
        val commits = mutableListOf<String>()
        val job = launch {
            backfillAsyncText(
                work = {
                    delay(60_000)
                    "reply"
                },
                originalText = "orig",
                isCurrent = { true },
                onStale = { error("must not go stale") },
                onFailure = { error("cancel must rethrow, not fall back: $it") },
                commit = { commits += it },
            )
        }
        delay(100)
        job.cancel()
        job.join()
        assertTrue("cancelled backfill must not commit, got $commits", commits.isEmpty())
        assertTrue(job.isCancelled)
    }

    @Test
    fun failedWork_fallsBackToOriginalSilently() = runBlocking {
        val commits = mutableListOf<String>()
        val failures = mutableListOf<Throwable>()
        backfillAsyncText(
            work = { throw IllegalStateException("network down") },
            originalText = "orig",
            isCurrent = { true },
            onStale = { error("must not go stale") },
            onFailure = { failures += it },
            commit = { commits += it },
        )
        // work 异常属网络失败：静默回退原文，不走 onFailure（与旧生产口径一致）。
        assertEquals(listOf("orig"), commits)
        assertEquals(0, failures.size)
    }

    @Test
    fun commitThrowing_retriesFallbackOnce() = runBlocking {
        val commits = mutableListOf<String>()
        val failures = mutableListOf<Throwable>()
        var firstCommit = true
        backfillAsyncText(
            work = { "reply" },
            originalText = "orig",
            isCurrent = { true },
            onStale = { error("must not go stale") },
            onFailure = { failures += it },
            commit = {
                if (firstCommit) {
                    firstCommit = false
                    throw IllegalStateException("commit failed")
                }
                commits += it
            },
        )
        assertEquals(listOf("orig"), commits)
        assertEquals(1, failures.size)
    }

    @Test
    fun staleEpoch_commitsNothing() = runBlocking {
        val commits = mutableListOf<String>()
        var staled = false
        backfillAsyncText(
            work = { "reply" },
            originalText = "orig",
            isCurrent = { false },
            onStale = { staled = true },
            onFailure = { error("stale must not fall back: $it") },
            commit = { commits += it },
        )
        assertTrue(commits.isEmpty())
        assertTrue(staled)
    }

    @Test
    fun failedWork_staleEpoch_commitsNothing() = runBlocking {
        val commits = mutableListOf<String>()
        var staled = false
        backfillAsyncText(
            work = { throw IllegalStateException("network down") },
            originalText = "orig",
            isCurrent = { false },
            onStale = { staled = true },
            onFailure = { error("stale must not fall back: $it") },
            commit = { commits += it },
        )
        assertTrue(commits.isEmpty())
        assertTrue(staled)
    }

    @Test
    fun successfulWork_commitsReply() = runBlocking {
        val commits = mutableListOf<String>()
        backfillAsyncText(
            work = { "reply" },
            originalText = "orig",
            isCurrent = { true },
            onStale = { error("must not go stale") },
            onFailure = { error("must not fail: $it") },
            commit = { commits += it },
        )
        assertEquals(listOf("reply"), commits)
    }

    @Test
    fun nullWorkResult_fallsBackToOriginal() = runBlocking {
        val commits = mutableListOf<String>()
        backfillAsyncText(
            work = { null },
            originalText = "orig",
            isCurrent = { true },
            onStale = { error("must not go stale") },
            onFailure = { error("must not fail: $it") },
            commit = { commits += it },
        )
        assertEquals(listOf("orig"), commits)
    }
}
