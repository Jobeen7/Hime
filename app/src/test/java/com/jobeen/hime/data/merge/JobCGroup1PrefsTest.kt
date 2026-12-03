// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.jobeen.hime.input.keyboard.window.OneHandMode
import com.jobeen.hime.skin.layout.ShuangpinHintPreset
import com.jobeen.hime.skin.layout.ShuangpinHintPresets
import com.jobeen.hime.skin.layout.ShuangpinHintProblem
import com.jobeen.hime.skin.layout.ShuangpinHintSnapshot
import com.jobeen.hime.skin.layout.ShuangpinHints
import com.jobeen.hime.skin.layout.SplitConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Job C 第一组（G01/G05/G09/G10）偏好读写单测：内存版
 * SharedPreferences（JUnit-only，无 Robolectric/Mockito，
 * 与 DataAuditFixesTest 同款 Fake）。
 */
class JobCGroup1PrefsTest {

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

    private class FakeContext(private val prefs: SharedPreferences) : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs
    }

    private fun context(): Context = FakeContext(FakePrefs())

    // ---- G10 空格滑行移光标 ----

    @Test
    fun spaceCursorDrag_defaultsOn() {
        assertTrue(MergeWiring.isSpaceCursorDragEnabled(context()))
        assertEquals("true", MergePrefs.defaultFor(MergePrefs.KEY_SPACE_CURSOR_DRAG))
    }

    @Test
    fun spaceCursorDrag_roundTrips() {
        val ctx = context()
        MergeWiring.setSpaceCursorDragEnabled(ctx, false)
        assertFalse(MergeWiring.isSpaceCursorDragEnabled(ctx))
        MergeWiring.setSpaceCursorDragEnabled(ctx, true)
        assertTrue(MergeWiring.isSpaceCursorDragEnabled(ctx))
    }

    // ---- G09 上屏回退 ----

    @Test
    fun commitRollback_defaultsOnAnd500() {
        assertTrue(MergeWiring.isCommitRollbackEnabled(context()))
        assertEquals(500, MergeWiring.commitRollbackMaxCodePoints(context()))
        assertEquals("true", MergePrefs.defaultFor(MergePrefs.KEY_COMMIT_ROLLBACK))
        assertEquals("500", MergePrefs.defaultFor(MergePrefs.KEY_COMMIT_ROLLBACK_MAX))
    }

    @Test
    fun commitRollback_roundTrips() {
        val ctx = context()
        MergeWiring.setCommitRollbackEnabled(ctx, false)
        assertFalse(MergeWiring.isCommitRollbackEnabled(ctx))
        MergeWiring.setCommitRollbackEnabled(ctx, true)
        assertTrue(MergeWiring.isCommitRollbackEnabled(ctx))
        MergeWiring.setCommitRollbackMaxCodePoints(ctx, 750)
        assertEquals(750, MergeWiring.commitRollbackMaxCodePoints(ctx))
    }

    @Test
    fun commitRollback_maxIsClampedTo50To1000() {
        val ctx = context()
        MergeWiring.setCommitRollbackMaxCodePoints(ctx, 49)
        assertEquals(50, MergeWiring.commitRollbackMaxCodePoints(ctx))
        MergeWiring.setCommitRollbackMaxCodePoints(ctx, 1001)
        assertEquals(1000, MergeWiring.commitRollbackMaxCodePoints(ctx))
        MergeWiring.setCommitRollbackMaxCodePoints(ctx, 50)
        assertEquals(50, MergeWiring.commitRollbackMaxCodePoints(ctx))
        MergeWiring.setCommitRollbackMaxCodePoints(ctx, 1000)
        assertEquals(1000, MergeWiring.commitRollbackMaxCodePoints(ctx))
    }

    // ---- G05 分体/单手/横屏（读写口已在 F07 就绪，此处锁定往返） ----

    @Test
    fun splitActivation_defaultsAutomaticAndRoundTrips() {
        val ctx = context()
        assertEquals(
            SplitConfiguration.Activation.AUTOMATIC,
            MergeWiring.splitConfiguration(ctx).activation,
        )
        assertEquals("automatic", MergePrefs.defaultFor(MergePrefs.KEY_SPLIT_ACTIVATION))
        MergeWiring.setSplitActivation(ctx, SplitConfiguration.Activation.ALWAYS)
        assertEquals(
            SplitConfiguration.Activation.ALWAYS,
            MergeWiring.splitConfiguration(ctx).activation,
        )
        MergeWiring.setSplitActivation(ctx, SplitConfiguration.Activation.OFF)
        assertEquals(
            SplitConfiguration.Activation.OFF,
            MergeWiring.splitConfiguration(ctx).activation,
        )
    }

    @Test
    fun oneHandMode_defaultsOffAndRoundTrips() {
        val ctx = context()
        assertEquals(OneHandMode.OFF, MergeWiring.oneHandMode(ctx))
        assertEquals("0", MergePrefs.defaultFor(MergePrefs.KEY_ONE_HAND_MODE))
        MergeWiring.setOneHandMode(ctx, OneHandMode.LEFT)
        assertEquals(OneHandMode.LEFT, MergeWiring.oneHandMode(ctx))
        MergeWiring.setOneHandMode(ctx, OneHandMode.RIGHT)
        assertEquals(OneHandMode.RIGHT, MergeWiring.oneHandMode(ctx))
    }

    @Test
    fun landscapeCentered_defaultsOffAndRoundTrips() {
        val ctx = context()
        assertFalse(MergeWiring.isLandscapeCentered(ctx))
        assertEquals("false", MergePrefs.defaultFor(MergePrefs.KEY_LANDSCAPE_CENTER))
        MergeWiring.setLandscapeCentered(ctx, true)
        assertTrue(MergeWiring.isLandscapeCentered(ctx))
    }

    // ---- G01 双拼提示快照（读写口供独立设置页用） ----

    @Test
    fun shuangpinSnapshot_defaultsToBuiltinEnabled() {
        val snapshot = MergeWiring.shuangpinSnapshot(context())
        assertTrue(snapshot.enabled)
        assertEquals("xiaohe-26", snapshot.selectedPresetId)
        assertEquals("小鹤双拼提示", snapshot.activePreset?.name)
        assertEquals(null, MergeWiring.shuangpinDocumentError(context()))
    }

    @Test
    fun shuangpinSnapshot_roundTrips() {
        val ctx = context()
        val diy = ShuangpinHintPreset(
            id = "my-diy",
            name = "我的提示",
            hints = mapOf('q' to "iu", 'w' to "ei"),
        )
        val saved = ShuangpinHintSnapshot(
            enabled = false,
            selectedPresetId = diy.id,
            presets = listOf(ShuangpinHintPresets.builtinXiaohe, diy),
        )
        MergeWiring.setShuangpinHintDocument(ctx, saved.encoded())
        val back = MergeWiring.shuangpinSnapshot(ctx)
        assertEquals(saved, back)
        assertEquals(null, MergeWiring.shuangpinDocumentError(ctx))
    }

    @Test
    fun shuangpinSnapshot_corruptDocumentFallsBackToDefaultAndReports() {
        val ctx = context()
        MergeWiring.setShuangpinHintDocument(ctx, "{bad json")
        val snapshot = MergeWiring.shuangpinSnapshot(ctx)
        assertEquals(ShuangpinHints.defaultSnapshot, snapshot)
        val error = MergeWiring.shuangpinDocumentError(ctx)
        assertEquals(ShuangpinHintProblem.MALFORMED, error?.problem)
    }

    @Test
    fun shuangpinSnapshot_clearReturnsToDefault() {
        val ctx = context()
        MergeWiring.setShuangpinHintDocument(ctx, "{bad json")
        MergeWiring.setShuangpinHintDocument(ctx, null)
        assertEquals(ShuangpinHints.defaultSnapshot, MergeWiring.shuangpinSnapshot(ctx))
        assertEquals(null, MergeWiring.shuangpinDocumentError(ctx))
    }
}
