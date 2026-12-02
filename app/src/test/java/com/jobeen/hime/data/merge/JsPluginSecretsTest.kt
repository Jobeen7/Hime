// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.speech.cloud.PrefsStore
import com.jobeen.hime.base.speech.cloud.SecretStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F16：按插件密钥掩码存储——密钥与普通值分键、分存，掩码不含真值。 */
class JsPluginSecretsTest {

    private class FakeSecrets : SecretStore {
        val map = mutableMapOf<String, String>()
        var failPut = false
        override fun put(pluginId: String, field: String, value: String) {
            if (failPut) throw IllegalStateException("keystore down")
            map["$pluginId:$field"] = value
        }
        override fun get(pluginId: String, field: String): String? = map["$pluginId:$field"]
        override fun clear(pluginId: String, field: String) { map.remove("$pluginId:$field") }
        override fun deleteForPlugin(pluginId: String) {
            map.keys.filter { it.startsWith("$pluginId:") }.forEach { map.remove(it) }
        }
        override fun has(pluginId: String, field: String): Boolean = map.containsKey("$pluginId:$field")
    }

    private class FakePrefs : PrefsStore {
        val map = mutableMapOf<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun getBoolean(key: String, default: Boolean): Boolean = default
        override fun putBoolean(key: String, value: Boolean) = Unit
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }

    @Test
    fun secret_maskedDisplay_neverReturnsValue() {
        val store = FakeSecrets()
        assertEquals("", JsPluginSecrets.displayValue(store, "p1", "apiKey"))
        assertEquals(JsPluginSecrets.SecretState.MISSING, JsPluginSecrets.secretState(store, "p1", "apiKey"))
        assertTrue(JsPluginSecrets.setSecret(store, "p1", "apiKey", "sk-live-123"))
        assertEquals(JsPluginSecrets.MASK, JsPluginSecrets.displayValue(store, "p1", "apiKey"))
        assertEquals(JsPluginSecrets.SecretState.READY, JsPluginSecrets.secretState(store, "p1", "apiKey"))
        assertTrue(JsPluginSecrets.hasSecret(store, "p1", "apiKey"))
    }

    @Test
    fun secret_perPluginIsolation() {
        val store = FakeSecrets()
        JsPluginSecrets.setSecret(store, "p1", "apiKey", "one")
        JsPluginSecrets.setSecret(store, "p2", "apiKey", "two")
        assertEquals("one", store.get("p1", "apiKey"))
        assertEquals("two", store.get("p2", "apiKey"))
        JsPluginSecrets.deleteForPlugin(store, "p1")
        assertFalse(JsPluginSecrets.hasSecret(store, "p1", "apiKey"))
        assertTrue(JsPluginSecrets.hasSecret(store, "p2", "apiKey"))
    }

    @Test
    fun secret_putFailure_keepsOldSecret() {
        val store = FakeSecrets()
        JsPluginSecrets.setSecret(store, "p1", "apiKey", "old")
        store.failPut = true
        assertFalse(JsPluginSecrets.setSecret(store, "p1", "apiKey", "new"))
        assertEquals("old", store.get("p1", "apiKey"))
        assertEquals(JsPluginSecrets.MASK, JsPluginSecrets.displayValue(store, "p1", "apiKey"))
    }

    @Test
    fun secret_clearByBlank() {
        val store = FakeSecrets()
        JsPluginSecrets.setSecret(store, "p1", "apiKey", "old")
        assertTrue(JsPluginSecrets.setSecret(store, "p1", "apiKey", ""))
        assertFalse(JsPluginSecrets.hasSecret(store, "p1", "apiKey"))
    }

    @Test
    fun values_perPluginKeys() {
        val prefs = FakePrefs()
        JsPluginValues.setValue(prefs, "p1", "model", "a")
        JsPluginValues.setValue(prefs, "p2", "model", "b")
        assertEquals(mapOf("model" to "a"), JsPluginValues.values(prefs, "p1"))
        assertEquals(mapOf("model" to "b"), JsPluginValues.values(prefs, "p2"))
        JsPluginValues.setValue(prefs, "p1", "model", null)
        assertTrue(JsPluginValues.values(prefs, "p1").isEmpty())
    }
}
