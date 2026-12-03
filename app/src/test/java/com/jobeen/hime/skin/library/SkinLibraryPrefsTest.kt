// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.library

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * SkinLibraryPrefs 单测（S14 setter 去重）：内存版 SharedPreferences
 *（JUnit-only，无 Robolectric，与 JobCGroup1PrefsTest 同款 Fake），
 *edit() 调用计数即写盘次数。
 */
class SkinLibraryPrefsTest {

    private class FakePrefs : SharedPreferences {
        val values = mutableMapOf<String, Any?>()
        var editCalls = 0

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
        override fun edit(): SharedPreferences.Editor {
            editCalls++
            return FakeEditor()
        }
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
            override fun clear() = apply { pending.clear() }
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

    @Test fun setActivePackFamilyDedupsIdenticalValue() {
        val prefs = FakePrefs()
        val ctx = FakeContext(prefs)
        assertNull(SkinLibraryPrefs.getActivePackFamily(ctx))
        SkinLibraryPrefs.setActivePackFamily(ctx, "fam-a")
        assertEquals("fam-a", SkinLibraryPrefs.getActivePackFamily(ctx))
        assertEquals(1, prefs.editCalls)
        // 同值再设：不写盘。
        SkinLibraryPrefs.setActivePackFamily(ctx, "fam-a")
        assertEquals(1, prefs.editCalls)
        // 换值写一次；清掉写一次；再清不写。
        SkinLibraryPrefs.setActivePackFamily(ctx, "fam-b")
        assertEquals("fam-b", SkinLibraryPrefs.getActivePackFamily(ctx))
        assertEquals(2, prefs.editCalls)
        SkinLibraryPrefs.setActivePackFamily(ctx, null)
        assertNull(SkinLibraryPrefs.getActivePackFamily(ctx))
        assertEquals(3, prefs.editCalls)
        SkinLibraryPrefs.setActivePackFamily(ctx, null)
        SkinLibraryPrefs.setActivePackFamily(ctx, "")
        SkinLibraryPrefs.setActivePackFamily(ctx, "   ")
        assertEquals(3, prefs.editCalls)
    }
}
