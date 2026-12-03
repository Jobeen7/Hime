// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.jobeen.hime.data.manager.ClipboardManager
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * D16：剪贴板建议超时单字段哨兵的偏好往返（内存 FakePrefs，复用
 * InputFeedbacksClearCacheTest 的已证模式）。
 *
 * 迁移口径：旧版“永不”开关写下的 −1 与旧有限值都在同一 int 字段
 * `clipboard_item_timeout` 里——读回原样，不丢值、不回默认 3 秒。
 * 新 UI 不再另设开关，关“永不”不再把有限值写回默认。
 */
class ClipboardSuggestionTimeoutPrefsTest {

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

    private class FakeContext(private val prefs: SharedPreferences) : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs
    }

    private fun contextWithStored(value: Int?): Context {
        val prefs = FakePrefs()
        if (value != null) prefs.values["clipboard_item_timeout"] = value
        return FakeContext(prefs)
    }

    @Test
    fun defaultIsThreeSecondsWhenUnset() {
        assertEquals(3, ClipboardManager.getSuggestionTimeoutSeconds(contextWithStored(null)))
    }

    @Test
    fun legacyNeverSwitchValueMinusOneReadsBackAsNever() {
        // 旧版开“永不”写下的 −1：迁移后仍是 −1，不回默认。
        val context = contextWithStored(-1)
        assertEquals(-1, ClipboardManager.getSuggestionTimeoutSeconds(context))
    }

    @Test
    fun legacyFiniteValueIsPreserved() {
        // 旧有限值（如 10 秒）原样保留。
        val context = contextWithStored(10)
        assertEquals(10, ClipboardManager.getSuggestionTimeoutSeconds(context))
    }

    @Test
    fun switchingBetweenNeverAndFiniteKeepsBothValues() {
        // D16 故障模式的回归：−1 与有限值来回写，互不丢、不回默认 3。
        val context = contextWithStored(10)
        ClipboardManager.setSuggestionTimeoutSeconds(context, -1)
        assertEquals(-1, ClipboardManager.getSuggestionTimeoutSeconds(context))
        ClipboardManager.setSuggestionTimeoutSeconds(context, 10)
        assertEquals(10, ClipboardManager.getSuggestionTimeoutSeconds(context))
        ClipboardManager.setSuggestionTimeoutSeconds(context, 0)
        assertEquals(0, ClipboardManager.getSuggestionTimeoutSeconds(context))
    }

    @Test
    fun outOfRangeValuesAreClampedNotReset() {
        val context = contextWithStored(-5)
        assertEquals(-1, ClipboardManager.getSuggestionTimeoutSeconds(context))
        ClipboardManager.setSuggestionTimeoutSeconds(context, 999)
        assertEquals(300, ClipboardManager.getSuggestionTimeoutSeconds(context))
    }
}
