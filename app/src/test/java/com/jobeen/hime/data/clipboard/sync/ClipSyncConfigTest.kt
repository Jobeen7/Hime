// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F13 同步配置纯函数：后端识别、类型推断、过滤规则默认值。 */
class ClipSyncConfigTest {

    /** P1-1：偏好读写走 FakePrefs，不碰真 Context；只断言落盘形态。 */
    private class FakePrefs : SharedPreferences {
        val values = mutableMapOf<String, Any?>()

        override fun getAll(): Map<String, *> = values.toMap()
        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
            @Suppress("UNCHECKED_CAST") (values[key] as? Set<String> ?: defValues)
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long =
            values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float =
            values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = key in values
        override fun edit(): SharedPreferences.Editor = FakeEditor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = Unit

        private inner class FakeEditor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: Set<String>?) = apply { pending[k] = v }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { pending.clear(); values.clear() }
            override fun commit(): Boolean {
                for ((k, v) in pending) {
                    if (v == null) values.remove(k) else values[k] = v
                }
                return true
            }
            override fun apply() {
                commit()
            }
        }
    }

    @Test
    fun saveConfig_neverWritesPlaintextPassword() {
        // P1-1 复现：旧写法把口令明文 putString；新写法在主机上 Keystore
        // 不可用时宁可不写，也绝不把明文落盘。
        val prefs = FakePrefs()
        ClipSyncPrefs.saveConfig(
            prefs,
            ClipSyncServerConfig(serverAddress = "example.com", password = "s3cret"),
        )
        val stored = prefs.getString("password", null)
        assertTrue(stored == null || stored.startsWith("enc:v1:"))
        assertEquals("example.com", prefs.getString("server_address", null))
    }

    @Test
    fun loadConfig_corruptCiphertext_isEmpty_notCiphertext() {
        // 密文解不开时返回空，绝不把密文当口令发出去。
        val prefs = FakePrefs()
        prefs.values["password"] = "enc:v1:AAAA"
        assertEquals("", ClipSyncPrefs.loadConfig(prefs).password)
    }

    @Test
    fun loadConfig_legacyPlaintext_passesThrough() {
        // 存量明文不断配置：读侧原样返回，下次保存时才加密回写。
        val prefs = FakePrefs()
        prefs.values["password"] = "old-plain-password"
        assertEquals("old-plain-password", ClipSyncPrefs.loadConfig(prefs).password)
    }

    @Test
    fun saveConfig_emptyPassword_removesKey() {
        val prefs = FakePrefs()
        prefs.values["password"] = "old-plain-password"
        ClipSyncPrefs.saveConfig(prefs, ClipSyncServerConfig(serverAddress = "example.com", password = ""))
        assertFalse(prefs.contains("password"))
    }

    @Test
    fun saveConfig_keystoreUnavailable_keepsStoredPassword() {
        // 主机上加密返回 null：已存值原样保留，不写明文、也不丢配置。
        val prefs = FakePrefs()
        prefs.values["password"] = "old-plain-password"
        ClipSyncPrefs.saveConfig(
            prefs,
            ClipSyncServerConfig(serverAddress = "example.com", password = "new-password"),
        )
        assertEquals("old-plain-password", prefs.getString("password", null))
    }


    @Test
    fun backendFromProfileType() {
        assertEquals(ClipSyncBackend.ONE_CLIP, ClipSyncBackend.fromProfileType("oneclip"))
        assertEquals(ClipSyncBackend.ONE_CLIP, ClipSyncBackend.fromProfileType("OneClip"))
        assertEquals(ClipSyncBackend.CLIP_CASCADE, ClipSyncBackend.fromProfileType("clipcascade"))
        assertEquals(ClipSyncBackend.SYNC_CLIPBOARD, ClipSyncBackend.fromProfileType(null))
        assertEquals(ClipSyncBackend.SYNC_CLIPBOARD, ClipSyncBackend.fromProfileType("unknown"))
    }

    @Test
    fun kindOf_linkDetection() {
        assertEquals(ClipKind.LINK, ClipSyncPrefs.kindOf("https://example.com/a"))
        assertEquals(ClipKind.TEXT, ClipSyncPrefs.kindOf("https://example.com/a b"))
        assertEquals(ClipKind.TEXT, ClipSyncPrefs.kindOf("hello world"))
        assertEquals(ClipKind.TEXT, ClipSyncPrefs.kindOf("https://example.com/a\nsecond line"))
        assertEquals(ClipKind.IMAGE, ClipSyncPrefs.kindOf("anything", ClipKind.IMAGE))
    }

    @Test
    fun filterRules_defaults() {
        val rules = ClipSyncFilterRules()
        assertTrue(rules.hasActiveRule)
        assertEquals(8L * 1024 * 1024, rules.maxFileSizeBytes)
        assertEquals(100_000, rules.maxTextChars)
        assertEquals(null, rules.minTextChars)
        assertTrue(rules.excludedGroupIds.isEmpty())
        assertTrue(rules.blockedExtensions.contains("apk"))
    }

    @Test
    fun filterRules_emptyRules_inactive() {
        val rules = ClipSyncFilterRules(
            blockedExtensions = emptySet(),
            maxFileSizeBytes = null,
            maxTextChars = null,
        )
        assertFalse(rules.hasActiveRule)
        assertTrue(rules.copy(excludedGroupIds = setOf(1L)).hasActiveRule)
    }

    @Test
    fun serverConfig_isConfigured() {
        assertFalse(ClipSyncServerConfig().isConfigured)
        assertFalse(ClipSyncServerConfig(serverAddress = "   ").isConfigured)
        assertTrue(ClipSyncServerConfig(serverAddress = "example.com").isConfigured)
    }

    @Test
    fun serverConfig_allowPlaintext_defaultsOff() {
        assertFalse(ClipSyncServerConfig().allowPlaintext)
        assertFalse(ClipSyncServerConfig(serverAddress = "http://example.com").allowPlaintext)
        val optedIn = ClipSyncServerConfig(
            serverAddress = "http://example.com",
            allowPlaintext = true,
        )
        assertTrue(optedIn.allowPlaintext)
        assertTrue(optedIn.isConfigured)
    }
}
