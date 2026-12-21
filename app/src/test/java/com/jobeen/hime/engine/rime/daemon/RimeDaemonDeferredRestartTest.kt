package com.jobeen.hime.engine.rime.daemon

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G4-P3-2：延期重启的续执行不得落在主线程——dispatcher.stop() 内含
 * 最长 2 秒 runBlocking，随 appScope（MainScope）走即堵主线程。
 * 夹具用单线程调用方作用域（线程名 deferred-caller）：旧写法
 * `scope.launch { }` 继承调用方调度器，续执行即落在该线程；修后
 * `launch(Dispatchers.IO)` 续执行必在 IO 线程。
 */
class RimeDaemonDeferredRestartTest {

    private fun callerScope(): Pair<CoroutineScope, java.util.concurrent.ExecutorService> {
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "deferred-caller") }
        return CoroutineScope(executor.asCoroutineDispatcher()) to executor
    }

    @Test
    fun deferredRestart_runsOffCallerThread() = runBlocking {
        val (scope, executor) = callerScope()
        val done = CompletableDeferred<String>()
        try {
            RimeDaemon.scheduleDeferredRestart(
                scope = scope,
                awaitReady = {},
                isReady = { true },
                restart = { done.complete(Thread.currentThread().name) },
            )
            val threadName = withTimeout(10_000) { done.await() }
            // 注意：协程调试代理会在线程名后追加 " @coroutine#N"，须按前缀判，
            // 不能全字相等——否则旧写法（继承调用方调度器）也会误绿。
            assertFalse(
                "deferred restart ran on caller thread: $threadName",
                threadName.startsWith("deferred-caller"),
            )
        } finally {
            scope.cancel()
            executor.shutdown()
        }
    }

    @Test
    fun lifecycleBusy_actionDeferredNotRunOnCaller() = runBlocking {
        val (scope, executor) = callerScope()
        val lock = java.util.concurrent.locks.ReentrantLock()
        val ran = AtomicBoolean(false)
        // 锁须由另一线程持有：同线程 tryLock 会重入成功、测不出延期。
        val locked = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val holder = Thread {
            lock.lock()
            locked.countDown()
            release.await()
            lock.unlock()
        }
        try {
            holder.start()
            locked.await()
            val job = RimeDaemon.runLifecycleOrDefer(lock, scope) { ran.set(true) }
            // 锁被占：调用方不排队等，动作尚未执行
            assertTrue(job != null)
            assertFalse(ran.get())
            release.countDown()
            withTimeout(10_000) { job!!.join() }
            assertTrue(ran.get())
            // 锁空闲：当场执行、无延期任务
            val ranNow = AtomicBoolean(false)
            val immediate = RimeDaemon.runLifecycleOrDefer(lock, scope) { ranNow.set(true) }
            assertTrue(immediate == null)
            assertTrue(ranNow.get())
        } finally {
            release.countDown()
            holder.join(10_000)
            scope.cancel()
            executor.shutdown()
        }
    }

    @Test
    fun deferredRestart_skippedWhenNotReady() = runBlocking {
        val (scope, executor) = callerScope()
        val restarted = AtomicBoolean(false)
        try {
            val job = RimeDaemon.scheduleDeferredRestart(
                scope = scope,
                awaitReady = {},
                isReady = { false },
                restart = { restarted.set(true) },
            )
            withTimeout(10_000) { job.join() }
            assertFalse(restarted.get())
        } finally {
            scope.cancel()
            executor.shutdown()
        }
    }

    @Test
    fun deferredRestart_runsAfterAwaitReady() = runBlocking {
        val (scope, executor) = callerScope()
        val restarted = AtomicBoolean(false)
        var awaited = false
        try {
            val job = RimeDaemon.scheduleDeferredRestart(
                scope = scope,
                awaitReady = {
                    delay(50)
                    awaited = true
                },
                isReady = { true },
                restart = { restarted.set(true) },
            )
            withTimeout(10_000) { job.join() }
            assertTrue(awaited)
            assertTrue(restarted.get())
        } finally {
            scope.cancel()
            executor.shutdown()
        }
    }

    @Test
    fun deferredRestart_awaitFailureStillChecksReadiness() = runBlocking {
        val (scope, executor) = callerScope()
        val restarted = AtomicBoolean(false)
        try {
            val job = RimeDaemon.scheduleDeferredRestart(
                scope = scope,
                awaitReady = { throw IllegalStateException("probe failed") },
                isReady = { true },
                restart = { restarted.set(true) },
            )
            withTimeout(10_000) { job.join() }
            // 探活抛错不取消续执行（runCatching 口径与旧分支一致）。
            assertTrue(restarted.get())
        } finally {
            scope.cancel()
            executor.shutdown()
        }
    }
}
