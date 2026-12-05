/* SPDX-License-Identifier: LGPL-2.1-or-later */
package com.jobeen.hime.data.ai.assistant

import org.junit.Assert.*
import org.junit.Test

/** 对话历史：三路常驻模式（ask／write／translate）各一份，分开存、分开清。 */
class AssistantHistoryTest {

    private class MemoryKvStore : AssistantKvStore {
        val values = mutableMapOf<String, String?>()
        override fun string(key: String): String? = values[key]
        override fun putString(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
        override fun secret(): String? = null
        override fun putSecret(value: String?): Boolean = false
        override fun hasSecret(): Boolean = false
    }

    private fun history(kind: String, store: AssistantKvStore = MemoryKvStore()) =
        AssistantHistory(store, kind)

    @Test fun historiesPersistSeparatelyAcrossInstancesAndClearingOneKeepsTheOther() {
        val shared = MemoryKvStore()
        AssistantHistory(shared, "ask").append("ask request", "ask explanation")
        AssistantHistory(shared, "write").append("write request", "write explanation")
        AssistantHistory(shared, "translate").append("translate request", "translate explanation")
        val ask = AssistantHistory(shared, "ask")
        val write = AssistantHistory(shared, "write")
        val translate = AssistantHistory(shared, "translate")
        assertEquals(listOf("ask request", "ask explanation"), ask.read().map { it.text })
        assertEquals(listOf("write request", "write explanation"), write.read().map { it.text })
        assertEquals(listOf("translate request", "translate explanation"), translate.read().map { it.text })
        assertEquals(setOf("history:ask", "history:write", "history:translate"), shared.values.keys)
        ask.clear()
        assertTrue(AssistantHistory(shared, "ask").read().isEmpty())
        assertEquals(listOf("write request", "write explanation"), AssistantHistory(shared, "write").read().map { it.text })
        repeat(40) { translate.append("user ".repeat(2000), "reply ".repeat(2000)) }
        val restored = AssistantHistory(shared, "translate").read()
        assertTrue(restored.size <= AssistantHistoryCodec.MAX_MESSAGES)
        assertTrue(restored.sumOf { it.text.length } <= AssistantHistoryCodec.MAX_CHARS)
    }

    @Test fun invalidKindsAreRejected() {
        for (bad in listOf("", "Ask", "a/b", "a".repeat(33), "a b")) {
            assertTrue(bad, runCatching { history(bad) }.isFailure)
        }
    }

    @Test fun codecBoundsAndRejectsSystemMessages() {
        val encoded = AssistantHistoryCodec.encode(
            (0..50).map { AssistantMessage(if (it % 2 == 0) "user" else "assistant", "x".repeat(20000)) } +
                AssistantMessage("system", "secret system context"),
        )
        val decoded = AssistantHistoryCodec.decode(encoded)
        assertTrue(decoded.size <= AssistantHistoryCodec.MAX_MESSAGES)
        assertTrue(decoded.sumOf { it.text.length } <= AssistantHistoryCodec.MAX_CHARS)
        assertFalse(encoded.contains("secret system context"))
        assertTrue(AssistantHistoryCodec.decode("[{\"role\":\"assistant\",\"text\":\"old\",\"operations\":[{}]}]").isEmpty())
        assertTrue(AssistantHistoryCodec.decode("[{\"role\":\"system\",\"text\":\"context\"}]").isEmpty())
        assertTrue(AssistantHistoryCodec.decode(null).isEmpty())
        assertTrue(AssistantHistoryCodec.decode("{broken").isEmpty())
    }
}
