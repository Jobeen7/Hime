package com.jobeen.hime.engine.rime.daemon

import com.jobeen.hime.engine.rime.core.Rime
import com.jobeen.hime.engine.rime.core.RimeApi
import com.jobeen.hime.engine.rime.core.RimeLifecycle
import com.jobeen.hime.engine.rime.core.RimeMessage
import com.jobeen.hime.engine.rime.core.whenReady
import com.jobeen.hime.base.util.appScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

object RimeDaemon {
    private val realRime by lazy { Rime() }

    private val rimeImpl by lazy {
        object : RimeApi by realRime {
            // 显式转发，不依赖委托生成的转发集：转发集按本类编译时
            // 的接口形态生成，接口新增方法后本文件若未重编（增量编
            // 译），转发集会缺新方法、运行时抛 AbstractMethodError
            // （v1.1.12.7 起空组字退格闪退实锤）。RimeApi 再新增方
            // 法时必须在此同步显式转发，并有契约测试兜底
            override suspend fun emitKey(value: Int, modifiers: Int, isVirtual: Boolean) {
                realRime.emitKey(value, modifiers, isVirtual)
            }

            override suspend fun highlightCandidate(index: Int, onCurrentPage: Boolean): Boolean {
                return realRime.highlightCandidate(index, onCurrentPage)
            }

            override suspend fun syncUserData(): Boolean {
                return realRime.syncUserData()
            }

            override suspend fun t9PinyinList(): String {
                return realRime.t9PinyinList()
            }

            override suspend fun t9SetPinyin(pinyin: String): Boolean {
                return realRime.t9SetPinyin(pinyin)
            }
        }
    }

    // ConcurrentHashMap：ensureEstablished 的读在锁外且位于每个按键 job 的
    // 热路径上，普通 HashMap 与锁内增删并发会读到扩容中间态。
    // 声明为 MutableMap 接口类型，让 `in` 走 Kotlin 的 containsKey 语义
    private val sessions: MutableMap<String, RimeSession> =
        java.util.concurrent.ConcurrentHashMap<String, RimeSession>()

    // 两把锁分开：sessionLock 只护会话表（微秒级），绝不跨 native
    // 启停；lifecycleLock 串行化 finalize/startup（stop 同步等待
    // 最长约 2 秒）。旧写法一把锁跨 native，会话增删全排队等停机。
    private val sessionLock = ReentrantLock()
    private val lifecycleLock = ReentrantLock()

    private fun establish(name: String) = object : RimeSession {
        private inline fun <T> ensureEstablished(block: () -> T) = if (name in sessions) {
            block()
        } else {
            throw IllegalStateException("Session $name is not established")
        }

        override suspend fun <T> runOnReady(block: suspend RimeApi.() -> T): T = ensureEstablished {
            realRime.lifecycle.whenReady { block(rimeImpl) }
        }

        override val lifecycleScope: CoroutineScope
            get() = realRime.lifecycle.lifecycleScope
    }

    fun createSession(name: String): RimeSession {
        val (session, isNew) = sessionLock.withLock {
            sessions[name]?.let { return@withLock it to false }
            val created = establish(name)
            sessions[name] = created
            created to true
        }
        if (isNew) {
            // STOPPING 期同样触发启动（E-M5）：只在 STOPPED 时启动会让
            // 停机窗口内建的会话注定失败。启停在 lifecycleLock 下串行；
            // 锁被占（重启/停机在途）时不在调用方线程排队等 native，
            // 挪到 IO 等锁后复检——会话可能已被销毁、引擎可能已就绪。
            runLifecycleOrDefer {
                if (sessions.isNotEmpty() &&
                    (realRime.lifecycle.currentState == RimeLifecycle.State.STOPPED ||
                        realRime.lifecycle.currentState == RimeLifecycle.State.STOPPING)
                ) {
                    realRime.startup()
                }
            }
        }
        return session
    }

    fun destroySession(name: String) {
        val becameEmpty = sessionLock.withLock {
            sessions.remove(name) != null && sessions.isEmpty()
        }
        if (becameEmpty) {
            runLifecycleOrDefer {
                // 复检：等待期间可能已建新会话，那时不能停引擎。
                if (sessions.isEmpty()) realRime.finalize()
            }
        }
    }

    /**
     * lifecycleLock 空闲时当场执行；被占时挪到 IO 线程等锁后执行，
     * 调用方（可能是主线程）不排队等 native 停机。返回延期任务，
     * 当场执行时为 null。参数注入供单测驱动。
     */
    internal fun runLifecycleOrDefer(
        lock: ReentrantLock = lifecycleLock,
        scope: CoroutineScope = appScope,
        action: () -> Unit,
    ): Job? {
        if (lock.tryLock()) {
            try {
                action()
            } finally {
                lock.unlock()
            }
            return null
        }
        return scope.launch(Dispatchers.IO) { lock.withLock(action) }
    }

    suspend fun observeMessages(onMessage: suspend (RimeMessage<*>) -> Unit) {
        realRime.messageFlow.collect { onMessage(it) }
    }

    /**
     * Restart Rime instance to deploy while keep the session
     */
    fun restartRime(fullCheck: Boolean = false) {
        if (realRime.lifecycle.currentState == RimeLifecycle.State.STARTING) {
            // 启动中收到的重启请求不能直接执行：finalize 与 startup 都会被
            // 状态机以「状态不符」拒绝，重启被静默丢失。排队到就绪后重走流程。
            Timber.i("restartRime deferred until startup completes")
            scheduleDeferredRestart(
                scope = appScope,
                awaitReady = { realRime.lifecycle.whenReady { } },
                isReady = { realRime.lifecycle.currentState == RimeLifecycle.State.READY },
                restart = { restartRime(fullCheck) },
            )
            return
        }
        doRestartRime(fullCheck)
    }

    /**
     * 延期重启的续执行（G4-P3-2 接缝）：就绪后重走重启，但续执行
     * 必须不在主线程——[Rime.finalize] 经 dispatcher.stop() 内含最长
     * 2 秒 runBlocking，随 appScope（MainScope）走即堵主线程。IO 上
     * 续执行：finalize／startup 均无主线程要求（ReentrantLock＋线程
     * 无关的 stop）。参数全部注入，单测可断言续执行线程。
     */
    internal fun scheduleDeferredRestart(
        scope: CoroutineScope,
        awaitReady: suspend () -> Unit,
        isReady: () -> Boolean,
        restart: () -> Unit,
    ): Job = scope.launch(Dispatchers.IO) {
        runCatching { awaitReady() }
        if (isReady()) restart()
    }

    private fun doRestartRime(fullCheck: Boolean): Unit = lifecycleLock.withLock {
        realRime.finalize()
        realRime.startup()
    }
}
