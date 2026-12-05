// SPDX-License-Identifier: LGPL-2.1-or-later

package com.jobeen.hime.data.ai.assistant

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 多轮对话状态机测试（Hime 原创：来源面板是 View＋Robolectric，
 * Hime 状态机是纯 JVM 持有者，故用内存后端＋拦截器假服务端测）。
 *
 * 覆盖：发送成功（回填＋历史分开存）、空输入、取消、
 * 崩溃后提案恢复＋应用、清空历史。
 */
class AssistantConversationStateTest {
    private class FakeKvStore : AssistantKvStore {
        val values = mutableMapOf<String, String?>()
        override fun string(key: String): String? = values[key]
        override fun putString(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
        override fun secret(): String? = values[SECRET]
        override fun putSecret(value: String?): Boolean {
            if (value == null) values.remove(SECRET) else values[SECRET] = value
            return true
        }
        override fun hasSecret(): Boolean = secret()?.isNotBlank() == true

        companion object {
            const val SECRET = "secret"
        }
    }

    private class FakeWorkspace(
        override val kind: String = "ask",
        var proposal: AssistantProposal? = null,
        var applied: Int = 0,
    ) : AssistantWorkspace {
        override suspend fun capture() = AssistantSnapshot("t", "fp", buildJsonObject {})
        override suspend fun isCurrent(snapshot: AssistantSnapshot) = true
        override suspend fun systemPrompt() = "sys"
        override suspend fun read(requests: JsonArray, snapshot: AssistantSnapshot) = buildJsonObject {}
        override suspend fun propose(response: JsonObject, snapshot: AssistantSnapshot) = proposal
    }

    private class FakeServer(vararg bodies: Triple<Int, String, String>, var delayMs: Long = 0) {
        private val queue = ArrayDeque(bodies.toList())
        var calls = 0
        val client: OkHttpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                calls++
                if (delayMs > 0) Thread.sleep(delayMs)
                val (code, contentType, body) = queue.removeFirst()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .header("Content-Type", contentType)
                    .body(body.toResponseBody(contentType.toMediaType()))
                    .build()
            }
            .build()
    }

    private fun sseMessage(text: String): String {
        val event = buildJsonObject {
            put("choices", buildJsonArray {
                add(buildJsonObject { put("delta", buildJsonObject { put("content", text) }) })
            })
        }
        return "data: $event\n\ndata: [DONE]\n\n"
    }

    private fun connection() = AssistantConnection("https://example.invalid/v1", "m", "chat")

    private fun holder(
        kv: FakeKvStore = FakeKvStore(),
        workspace: FakeWorkspace = FakeWorkspace(),
        server: FakeServer = FakeServer(Triple(200, "text/event-stream", sseMessage("""{"message": "你好"}"""))),
        pendingDir: File = Files.createTempDirectory("pending").toFile(),
        scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined + Job()),
        saveConfig: Boolean = true,
    ): AssistantConversationState {
        val configStore = AssistantConfigStore(kv)
        if (saveConfig) {
            configStore.save(connection(), "k")
            // 未批准的连接会在 send() 里挂起等主机授权：单测直接批准。
            configStore.approve(configStore.load())
        }
        val client = AssistantClient(server.client, secret = { "k" }, authorized = { true })
        val holder = AssistantConversationState(
            scope = scope,
            workspace = workspace,
            configStore = configStore,
            client = client,
            history = AssistantHistory(kv, workspace.kind),
            pendingStore = AssistantPendingStore(File(pendingDir, "ask.json"), workspace.kind),
            uiDispatcher = Dispatchers.Unconfined,
        )
        // init 的恢复任务短暂占 busy：等它落定再返回，避免与 send() 竞争。
        val deadline = System.currentTimeMillis() + 5_000
        while (holder.state.value.busy && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        return holder
    }

    private fun awaitIdle(state: AssistantConversationState, timeoutMs: Long = 5_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (state.state.value.busy && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        assertTrue("holder did not go idle", !state.state.value.busy)
    }

    @Test fun sendAppendsReplyAndHistory() {
        val kv = FakeKvStore()
        val state = holder(kv = kv)
        state.setInput("你好")
        state.send()
        awaitIdle(state)
        assertEquals(
            listOf(AssistantMessage("user", "你好"), AssistantMessage("assistant", "你好")),
            state.state.value.messages,
        )
        assertEquals(ConversationStatus.Finished, state.state.value.status)
        assertEquals("", state.state.value.liveText)
        assertEquals(
            listOf(AssistantMessage("user", "你好"), AssistantMessage("assistant", "你好")),
            AssistantHistory(kv, "ask").read(),
        )
    }

    @Test fun sendEmptyIsRequestEmpty() {
        val server = FakeServer(Triple(200, "text/event-stream", sseMessage("""{"message": "x"}""")))
        val state = holder(server = server)
        state.setInput("   ")
        state.send()
        assertEquals(ConversationStatus.RequestEmpty, state.state.value.status)
        assertEquals(0, server.calls)
        assertTrue(state.state.value.messages.isEmpty())
    }

    @Test fun cancelStopsStream() {
        val server = FakeServer(
            Triple(200, "text/event-stream", sseMessage("""{"message": "x"}""")),
            delayMs = 2_000,
        )
        val state = holder(server = server)
        state.setInput("你好")
        state.send()
        Thread.sleep(200)
        assertTrue(state.state.value.busy)
        state.cancel()
        awaitIdle(state)
        assertEquals(ConversationStatus.Cancelled, state.state.value.status)
        // 用户消息在发送前已记入历史；取消只拦住助手回复。
        assertEquals(
            listOf(AssistantMessage("user", "你好")),
            state.state.value.messages,
        )
    }

    @Test fun restorePendingProposalThenApply() = runBlocking {
        val kv = FakeKvStore()
        val workspace = FakeWorkspace(
            proposal = AssistantProposal(
                summary = "摘要",
                diff = "",
                apply = { workspaceApplied() },
            ),
        )
        // 崩溃前留下的待处理提案（与 FakeWorkspace 的快照一致）。
        val dir = Files.createTempDirectory("pending-restore").toFile()
        val pendingStore = AssistantPendingStore(File(dir, "ask.json"), "ask")
        val configStore = AssistantConfigStore(kv)
        configStore.save(connection(), "k")
        // 恢复要求记录的连接仍被授权：取保存后的连接（含新 revision）并批准；
        // 持有者不再重存（重存会换 revision 使记录过期）。
        val currentConnection = configStore.load()
        configStore.approve(currentConnection)
        val token = pendingStore.begin()
        pendingStore.save(
            token,
            AssistantPendingRecord(
                target = "t",
                fingerprint = "fp",
                connection = currentConnection,
                response = buildJsonObject { put("message", "提案正文") },
                readBatches = emptyList(),
                summary = "摘要",
                diff = "",
            ),
        )
        val state = holder(kv = kv, workspace = workspace, pendingDir = dir, saveConfig = false)
        val deadline = System.currentTimeMillis() + 5_000
        while (state.state.value.status != ConversationStatus.Restored &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(10)
        }
        assertEquals(ConversationStatus.Restored, state.state.value.status)
        assertEquals("摘要", state.state.value.proposalSummary)
        state.applyPending()
        awaitIdle(state)
        assertEquals(1, appliedCount)
        assertTrue(state.state.value.status is ConversationStatus.Message)
    }

    @Test fun clearHistoryEmptiesMessagesAndStore() {
        val kv = FakeKvStore()
        val state = holder(kv = kv)
        state.setInput("你好")
        state.send()
        awaitIdle(state)
        assertEquals(2, state.state.value.messages.size)
        state.clearHistory()
        // 清空走异步任务（重建待处理信封）：等它落定再断言状态。
        awaitIdle(state)
        assertTrue(state.state.value.messages.isEmpty())
        assertTrue(AssistantHistory(kv, "ask").read().isEmpty())
        assertEquals(ConversationStatus.HistoryCleared, state.state.value.status)
    }

    companion object {
        var appliedCount = 0
        private fun workspaceApplied(): String {
            appliedCount++
            return "已应用"
        }
    }
}
