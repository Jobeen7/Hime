/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 助手对话历史：只存对话文字，不存待应用提案（提案另归
 * [AssistantPendingStore]）。一种常驻模式（ask／write／
 * translate）一份历史，[kind] 即命名空间——三路共用模型连接，
 * 历史分开存。
 */
class AssistantHistory(
    private val store: AssistantKvStore,
    kind: String,
) {
    private val key = AssistantHistoryCodec.key(kind)

    fun read(): List<AssistantMessage> =
        AssistantHistoryCodec.decode(store.string(key))

    fun append(user: String, assistant: String) = appendMessages(
        listOf(AssistantMessage("user", user), AssistantMessage("assistant", assistant)),
    )

    /** 先记用户这轮，再联网：取消也不会丢用户输入。 */
    fun appendUser(text: String) = appendMessages(listOf(AssistantMessage("user", text)))

    fun appendAssistant(text: String) = appendMessages(listOf(AssistantMessage("assistant", text)))

    private fun appendMessages(additions: List<AssistantMessage>) =
        synchronized(AssistantHistory::class.java) {
            store.putString(key, AssistantHistoryCodec.encode(read() + additions))
        }

    fun clear() {
        store.putString(key, null)
    }

    companion object {
        private const val PREFS_NAME = "assistant_history"

        /** 生产入口：历史放 `assistant_history`（与连接配置分开）。 */
        fun create(context: Context, kind: String): AssistantHistory =
            AssistantHistory(SharedPreferencesAssistantKvStore(context, PREFS_NAME), kind)
    }
}

internal object AssistantHistoryCodec {
    const val MAX_MESSAGES = 24
    const val MAX_CHARS = 64 * 1024
    private const val MAX_ITEM = 16 * 1024

    fun key(kind: String): String {
        require(Regex("[a-z][a-z0-9_-]{0,31}").matches(kind))
        return "history:" + kind
    }

    fun bounded(messages: List<AssistantMessage>): List<AssistantMessage> {
        val result = messages.filter { it.role in setOf("user", "assistant") }
            .takeLast(MAX_MESSAGES).map { it.copy(text = it.text.take(MAX_ITEM)) }.toMutableList()
        var chars = result.sumOf { it.text.length }
        while (chars > MAX_CHARS && result.isNotEmpty()) chars -= result.removeAt(0).text.length
        return result
    }

    fun encode(messages: List<AssistantMessage>): String = buildJsonArray {
        bounded(messages).forEach { item ->
            add(buildJsonObject {
                put("role", item.role); put("text", item.text)
            })
        }
    }.toString()

    fun decode(value: String?): List<AssistantMessage> {
        if (value == null || value.length > MAX_CHARS * 8) return emptyList()
        return runCatching {
            val array = Json.parseToJsonElement(value).jsonArray
            require(array.size <= MAX_MESSAGES)
            bounded(array.map { element ->
                val item = element.jsonObject
                require(item.keys == setOf("role", "text"))
                val role = item.getValue("role").jsonPrimitive
                val text = item.getValue("text").jsonPrimitive
                require(role.isString && text.isString && role.content in setOf("user", "assistant"))
                AssistantMessage(role.content, text.content)
            })
        }.getOrDefault(emptyList())
    }
}
