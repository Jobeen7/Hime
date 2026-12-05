/* SPDX-License-Identifier: LGPL-2.1-or-later */
package com.jobeen.hime.data.ai.assistant

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.Base64

/**
 * 连接配置存储测试（来源：配置助手移植 S1）。
 *
 * Hime 适配：来源用 Robolectric＋JsVoiceSettingsStore；Hime 单测
 * 无 Robolectric，故测同一逻辑时用内存 [AssistantKvStore]＋
 * 确定性假密文（只替加密算法，存储／命名空间／授权走生产代码）。
 * 生产后端是 SharedPreferences＋Keystore SecretStore。
 */
class AssistantConfigStoreTest {

    /** 确定性假密文：encrypt 失败可控，调用前可插钩子。 */
    private class FakeKvStore : AssistantKvStore {
        val values = mutableMapOf<String, String?>()
        var failEncryption = false
        var beforeEncrypt: (() -> Unit)? = null
        override fun string(key: String): String? = values[key]
        override fun putString(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
        override fun secret(): String? = values[SECRET]?.let { stored ->
            runCatching {
                require(stored.startsWith("fixture:"))
                String(Base64.getDecoder().decode(stored.removePrefix("fixture:")))
            }.getOrNull()
        }
        override fun putSecret(value: String?): Boolean {
            if (value == null) {
                values.remove(SECRET)
                return true
            }
            beforeEncrypt?.invoke()
            if (failEncryption) return false
            values[SECRET] = "fixture:" + Base64.getEncoder().encodeToString(value.toByteArray())
            return true
        }
        override fun hasSecret(): Boolean = secret()?.isNotBlank() == true

        companion object {
            const val SECRET = "api_key_encrypted"
        }
    }

    private lateinit var kv: FakeKvStore
    private lateinit var store: AssistantConfigStore

    private fun connection(model: String = "fixture-model") =
        AssistantConnection("https://model.example/v1", model)

    @Before fun reset() {
        kv = FakeKvStore()
        store = AssistantConfigStore(kv)
    }

    @Test fun emptyStoreLoadsBlankConnectionAndHasNoKey() {
        assertEquals("", store.load().endpoint)
        assertEquals("", store.load().model)
        assertEquals("chat", store.load().protocol)
        assertFalse(store.hasKey())
        assertNull(store.secret())
    }

    @Test fun savingANewModelChangesRevisionAndRequiresNewHostApprovalWhileKeepingTheKey() {
        assertTrue(store.save(connection(), "fixture-key"))
        val first = store.load()
        assertTrue(first.revision.isNotBlank())
        store.approve(first)
        assertTrue(store.authorized(first))
        assertTrue(store.save(first.copy(model = "other-model"), null))
        val second = store.load()
        assertNotEquals(first.revision, second.revision)
        assertFalse(store.authorized(first))
        assertFalse(store.authorized(second))
        assertEquals("fixture-key", store.secret())
        store.approve(second)
        assertTrue(store.authorized(second))
        assertTrue(runCatching { store.approve(first) }.isFailure)
    }

    @Test fun replacementRevokesOldApprovalBeforeEncryptionAndFailurePreservesTheOldKey() {
        assertTrue(store.save(connection(), "old-fixture-key"))
        val previous = store.load()
        store.approve(previous)
        var reachedEncryption = false
        kv.beforeEncrypt = {
            reachedEncryption = true
            assertFalse(
                "The new key must never be visible to an approved old connection",
                store.authorized(previous),
            )
        }
        kv.failEncryption = true
        assertFalse(store.save(previous.copy(endpoint = "https://new.example/v1"), "replacement-fixture-key"))
        assertTrue(reachedEncryption)
        assertEquals("old-fixture-key", store.secret())
        assertEquals(previous.endpoint, store.load().endpoint)
        assertNotEquals(previous.revision, store.load().revision)
        assertFalse(store.authorized(previous))
        assertFalse(store.authorized(store.load()))
    }

    @Test fun clearKeyRevokesBothOldAndCurrentApproval() {
        assertTrue(store.save(connection(), "native-fixture-key"))
        val previous = store.load()
        store.approve(previous)
        store.clearKey()
        val current = store.load()
        assertNotEquals(previous.revision, current.revision)
        assertFalse(store.hasKey())
        assertNull(store.secret())
        assertFalse(store.authorized(previous))
        assertFalse(store.authorized(current))
    }

    @Test fun storedKeyIsNeverPlaintext() {
        assertTrue(store.save(connection(), "native-fixture-key"))
        val stored = kv.values[FakeKvStore.SECRET]
        assertNotNull(stored)
        assertFalse(stored!!.contains("native-fixture-key"))
    }

    @Test fun invalidEndpointsAndModelsAreRejected() {
        for (bad in listOf(
            connection().copy(endpoint = "http://model.example/v1"),
            connection().copy(endpoint = "https://key@model.example/v1"),
            connection().copy(endpoint = "https://model.example/v1?key=x"),
            connection().copy(model = ""),
        )) {
            assertTrue(runCatching { store.save(bad, "key") }.isFailure)
        }
    }
}
