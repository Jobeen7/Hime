package com.jobeen.hime.mieskin.host

import com.jobeen.hime.mieskin.hostcore.RimeApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Host session holder replacing the source daemon: one session backed
 * by HostEngineApi for the whole process.
 */
object RimeDaemon {
    val api: HostEngineApi = HostEngineApi()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val session = object : RimeSession {
        override fun <T> run(block: suspend RimeApi.() -> T): T =
            runBlocking { api.block() }
        override suspend fun <T> runOnReady(block: suspend RimeApi.() -> T): T =
            api.block()
        override fun runIfReady(block: suspend RimeApi.() -> Unit) {
            scope.launch { api.block() }
        }
        override val lifecycleScope: CoroutineScope = scope
    }

    fun getFirstSessionOrNull(): RimeSession = session
    fun createSession(name: String = ""): RimeSession = session
    fun destroySession(name: String) = Unit
    fun destroySession(session: RimeSession) = Unit
}
