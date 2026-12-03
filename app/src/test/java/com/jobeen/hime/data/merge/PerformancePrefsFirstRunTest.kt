// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.PackageManager
import com.jobeen.hime.base.speech.SpeechIdlePrefs
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.data.manager.KeyboardManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S15：性能页首次打开只记录建议档位、不写真实设置。
 * 自动默认值只在全新安装且偏好全空时写一次，老用户永不触发。
 * JVM 单测（无 Robolectric）：按名分文件的内存偏好＋可定安装
 * 时间的包管理器替身。
 */
class PerformancePrefsFirstRunTest {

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
            private var cleared = false
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: Set<String>?) = apply { pending[k] = v }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { cleared = true; pending.clear() }
            override fun commit(): Boolean {
                if (cleared) values.clear()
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

    private class FakeContext : ContextWrapper(null) {
        val files = mutableMapOf<String, FakePrefs>()

        override fun getPackageName(): String = "com.jobeen.hime"
        // 单测无 PackageManager：生产入口读不到装机时间时按非全新算；
        // 全新安装路径走 internal 入口直接给时间（不碰包管理器）。
        override fun getPackageManager(): PackageManager =
            throw UnsupportedOperationException("no PackageManager in unit tests")
        override fun getSystemService(name: String): Any? = null
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            files.getOrPut(name) { FakePrefs() }

        fun snapshot(name: String): Map<String, *> =
            files[name]?.values?.toMap().orEmpty()
    }

    /** 测试环境无 ActivityManager（内存读不到）时定档为低配。 */
    private fun detectedTierName(): String = PerformanceTier.LOW.name

    @Test
    fun freshInstall_emptyPrefs_appliesAutoOnce() {
        val context = FakeContext()
        val settings = PerformancePrefs.ensureFirstRun(context, 1000L to 1000L)

        assertTrue(PerformancePrefs.isAutoChosen(context))
        assertEquals(PerformanceTier.LOW, PerformancePrefs.autoTier(context))
        // 低配预设被写进真实偏好键（只在全新安装写一次）。
        assertEquals(false, settings.decoration)
        assertEquals(1, settings.speechIdleMinutes)
        assertTrue(context.snapshot("keyboard_settings").containsKey("keyboard.decoration_enabled"))
        assertTrue(context.snapshot("speech_idle").containsKey("idle_minutes"))
        // 第二次打开不再重写（已有自动记录即返回现值）。
        val before = context.snapshot("performance_settings")
        PerformancePrefs.ensureFirstRun(context, 1000L to 1000L)
        assertEquals(before, context.snapshot("performance_settings"))
    }

    @Test
    fun upgradedUser_withAutoRecord_isNoop() {
        val context = FakeContext()
        context.getSharedPreferences("performance_settings", Context.MODE_PRIVATE).edit()
            .putBoolean(PerformanceProfile.KEY_AUTO, true)
            .putString(PerformanceProfile.KEY_AUTO_TIER, PerformanceTier.HIGH.name)
            .apply()
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KeyboardManager.Keyboard.Decoration.KEY, true)
            .apply()
        val beforePerf = context.snapshot("performance_settings")
        val beforeKeyboard = context.snapshot(KeyboardManager.PREFS_NAME)

        val settings = PerformancePrefs.ensureFirstRun(context)

        assertEquals(true, settings.decoration)
        assertEquals(beforePerf, context.snapshot("performance_settings"))
        assertEquals(beforeKeyboard, context.snapshot(KeyboardManager.PREFS_NAME))
    }

    @Test
    fun upgradedUser_withoutAutoRecord_recordsSuggestionOnly() {
        val context = FakeContext()
        // 老用户改过真实设置（装饰开着），但从未打开过性能页。
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KeyboardManager.Keyboard.Decoration.KEY, true)
            .apply()
        val beforeKeyboard = context.snapshot(KeyboardManager.PREFS_NAME)
        val beforeSpeech = context.snapshot("speech_idle")

        val settings = PerformancePrefs.ensureFirstRun(context, 1000L to 2000L)

        // 不记自动、不写任何真实设置，只记建议档。
        assertFalse(PerformancePrefs.isAutoChosen(context))
        assertEquals(true, settings.decoration)
        assertEquals(3, settings.speechIdleMinutes)
        assertEquals(beforeKeyboard, context.snapshot(KeyboardManager.PREFS_NAME))
        assertEquals(beforeSpeech, context.snapshot("speech_idle"))
        assertEquals(
            detectedTierName(),
            context.snapshot("performance_settings")[PerformanceProfile.KEY_AUTO_TIER],
        )
    }

    @Test
    fun upgradedUser_noRealKeysWritten_stillNoWrite() {
        // 老用户升级：8 项真实键一个都没写过，但安装时间≠更新时间，
        // 仍按老用户处理（只记建议档，不写真实设置）。
        val context = FakeContext()

        PerformancePrefs.ensureFirstRun(context, 1000L to 2000L)

        assertFalse(PerformancePrefs.isAutoChosen(context))
        assertTrue(context.snapshot(KeyboardManager.PREFS_NAME).isEmpty())
        assertTrue(context.snapshot(CandidateManager.PREFS_NAME).isEmpty())
        assertTrue(context.snapshot("speech_idle").isEmpty())
        assertEquals(
            detectedTierName(),
            context.snapshot("performance_settings")[PerformanceProfile.KEY_AUTO_TIER],
        )
    }

    @Test
    fun freshInstall_butRealSettingWritten_noWrite() {
        // 全新安装，但用户先改过真实设置（偏好非空），也不写自动默认值。
        val context = FakeContext()
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KeyboardManager.Keyboard.Feedback.KEY_SOUND, false)
            .apply()

        val settings = PerformancePrefs.ensureFirstRun(context, 1000L to 1000L)

        assertFalse(PerformancePrefs.isAutoChosen(context))
        assertEquals(false, settings.sound)
        assertEquals(3, settings.speechIdleMinutes)
        assertFalse(context.snapshot("speech_idle").containsKey("idle_minutes"))
    }

    @Test
    fun publicEntry_packageManagerUnavailable_treatedAsUpgraded() {
        // 公共入口读不到装机时间（单测无 PackageManager）时按老用户处理：
        // 只记建议档，不写真实设置（宁可不写，不可误写）。
        val context = FakeContext()

        PerformancePrefs.ensureFirstRun(context)

        assertFalse(PerformancePrefs.isAutoChosen(context))
        assertTrue(context.snapshot("speech_idle").isEmpty())
        assertEquals(
            detectedTierName(),
            context.snapshot("performance_settings")[PerformanceProfile.KEY_AUTO_TIER],
        )
    }

    // ---- D14：语音常驻关时恢复上一个非 0 值 ----

    @Test
    fun idleMinutes_remembersLastNonZero_forResidentToggleRestore() {
        val context = FakeContext()
        SpeechIdlePrefs.setIdleMinutes(context, 10)
        SpeechIdlePrefs.setIdleMinutes(context, 0)
        assertEquals(0, SpeechIdlePrefs.idleMinutes(context))
        assertEquals(10, SpeechIdlePrefs.lastNonZeroMinutes(context))
        // 设 0（常驻）不覆盖上一个非 0 值；再设新值才更新。
        SpeechIdlePrefs.setIdleMinutes(context, 5)
        assertEquals(5, SpeechIdlePrefs.lastNonZeroMinutes(context))
    }

    @Test
    fun lastNonZeroMinutes_defaultsToThreeWhenNeverSet() {
        val context = FakeContext()
        assertEquals(3, SpeechIdlePrefs.lastNonZeroMinutes(context))
    }
}
