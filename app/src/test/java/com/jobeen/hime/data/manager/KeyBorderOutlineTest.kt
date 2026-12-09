// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.manager

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Color
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.editor.EditorTestFixtures
import com.jobeen.hime.skin.editor.KeyFacePainter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C6 边框描边第二开关（与“绘制按键边框”并列）：
 * 描边开关默认开，既有视觉不变；生效描边 = 边框开关 && 描边开关，
 * 任一关 → 键面描边色取透明（只画填充不画描边），开 → 画主题描边色。
 * FakePrefs/FakeContext 沿用 InputFeedbacksClearCacheTest 的已证模式
 * （主机单测只有 JUnit，无 Robolectric/Mockito，不加依赖）。
 */
class KeyBorderOutlineTest {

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
        override fun getSystemService(name: String): Any? = null
    }

    private fun ctx(prefs: FakePrefs = FakePrefs()) = FakeContext(prefs)

    private fun textDef() = KeyDef(
        appearance = KeyDef.Appearance.Text(
            displayText = "q", textSize = 22f, percentWidth = 0.1f,
            variant = KeyDef.Appearance.Variant.Normal,
        ),
        behaviors = emptySet(),
    )

    @Test
    fun outlineDefaultsToEnabled() {
        assertTrue(KeyboardManager.Keyboard.KeyBorderOutline.isEnabled(ctx()))
    }

    @Test
    fun outlineKeyIsDistinctFromBorderKey() {
        assertEquals(
            "keyboard.key_border_outline",
            KeyboardManager.Keyboard.KeyBorderOutline.KEY,
        )
        assertNotEquals(
            KeyboardManager.Keyboard.KeyBorderStroke.KEY,
            KeyboardManager.Keyboard.KeyBorderOutline.KEY,
        )
    }

    @Test
    fun outlineSetEnabledRoundTrip() {
        val context = ctx()
        KeyboardManager.Keyboard.KeyBorderOutline.setEnabled(context, false)
        assertFalse(KeyboardManager.Keyboard.KeyBorderOutline.isEnabled(context))
        KeyboardManager.Keyboard.KeyBorderOutline.setEnabled(context, true)
        assertTrue(KeyboardManager.Keyboard.KeyBorderOutline.isEnabled(context))
    }

    @Test
    fun strokeDrawnRequiresBothSwitches() {
        val bothOn = ctx()
        assertTrue(KeyboardManager.Keyboard.KeyBorderStroke.isStrokeDrawn(bothOn))

        val outlineOff = ctx()
        KeyboardManager.Keyboard.KeyBorderOutline.setEnabled(outlineOff, false)
        assertFalse(KeyboardManager.Keyboard.KeyBorderStroke.isStrokeDrawn(outlineOff))

        val borderOff = ctx()
        KeyboardManager.Keyboard.KeyBorderStroke.setEnabled(borderOff, false)
        assertFalse(KeyboardManager.Keyboard.KeyBorderStroke.isStrokeDrawn(borderOff))

        val bothOff = ctx()
        KeyboardManager.Keyboard.KeyBorderStroke.setEnabled(bothOff, false)
        KeyboardManager.Keyboard.KeyBorderOutline.setEnabled(bothOff, false)
        assertFalse(KeyboardManager.Keyboard.KeyBorderStroke.isStrokeDrawn(bothOff))
    }

    @Test
    fun faceStrokeVisibleWhenBothSwitchesOn() {
        val scheme = EditorTestFixtures.testScheme()
        val face = KeyFacePainter.resolveFace(
            scheme, textDef(),
            borderStroke = KeyboardManager.Keyboard.KeyBorderStroke.isStrokeDrawn(ctx()),
        )
        assertEquals(scheme.keyBorderStroke, face.strokeColor)
        assertEquals(scheme.keyBorderStroke, face.pressedStrokeColor)
    }

    @Test
    fun faceStrokeTransparentWhenOutlineOff() {
        val context = ctx()
        KeyboardManager.Keyboard.KeyBorderOutline.setEnabled(context, false)
        val scheme = EditorTestFixtures.testScheme()
        val face = KeyFacePainter.resolveFace(
            scheme, textDef(),
            borderStroke = KeyboardManager.Keyboard.KeyBorderStroke.isStrokeDrawn(context),
        )
        assertEquals(Color.TRANSPARENT, face.strokeColor)
        assertEquals(Color.TRANSPARENT, face.pressedStrokeColor)
    }

    @Test
    fun faceStrokeTransparentWhenBorderOff() {
        val context = ctx()
        KeyboardManager.Keyboard.KeyBorderStroke.setEnabled(context, false)
        val scheme = EditorTestFixtures.testScheme()
        val face = KeyFacePainter.resolveFace(
            scheme, textDef(),
            borderStroke = KeyboardManager.Keyboard.KeyBorderStroke.isStrokeDrawn(context),
        )
        assertEquals(Color.TRANSPARENT, face.strokeColor)
        assertEquals(Color.TRANSPARENT, face.pressedStrokeColor)
    }
}
