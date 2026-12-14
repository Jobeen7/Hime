package com.jobeen.hime.skin.effects

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 顶部样式三选 / 键面光效分项 / 键缝动效：纯逻辑（数值照来源仓 C 最新版）。 */
class KeyEffectPrefsTest {

    @Test
    fun topStyleRoundedWinsAndSoftNeedsGlass() {
        assertEquals(KeyboardTopStyle.ROUNDED, KeyboardTopStyle.of(true, true, true))
        assertEquals(KeyboardTopStyle.SOFT, KeyboardTopStyle.of(false, true, true))
        assertEquals(KeyboardTopStyle.SQUARE, KeyboardTopStyle.of(false, true, false))
        assertEquals(KeyboardTopStyle.SQUARE, KeyboardTopStyle.of(false, false, true))
        assertTrue(KeyboardTopStyle.ROUNDED.roundedTop)
        assertFalse(KeyboardTopStyle.SOFT.roundedTop)
        assertTrue(KeyboardTopStyle.SOFT.softTopEdge)
    }

    @Test
    fun faceLightFromIndependentSwitches() {
        assertEquals(KeyFaceLight.OFF, KeyFaceLight.from(false, false))
        assertEquals(KeyFaceLight.HIGHLIGHT, KeyFaceLight.from(true, false))
        assertEquals(KeyFaceLight.GLOW, KeyFaceLight.from(false, true))
        assertEquals(KeyFaceLight.GLOW, KeyFaceLight.from(true, true))
    }

    @Test
    fun defaultsPreserveExistingBehaviour() {
        val state = KeyEffectState.fromMap(emptyMap<String, Any>())
        // 按压高亮与皮肤按键动画既有行为默认开；炫光、键缝默认关。
        assertTrue(state.highlight)
        assertFalse(state.glow)
        assertTrue(state.animation)
        assertFalse(state.gap.enabled)
        assertEquals(KeyGapLightStyle.TRACE, state.gap.style)
        assertEquals(1f, state.gap.speed, 0f)
        assertEquals(2f, state.gap.reach, 0f)
        assertEquals(2f, state.gap.widthDp, 0f)
        assertEquals(0.9f, state.gap.brightness, 0f)
        assertEquals(0.6f, state.gap.tail, 0f)
        assertEquals(2, state.gap.layers)
        KeyGapEvent.entries.forEach { assertTrue(state.gap.eventOn(it)) }
    }

    @Test
    fun gapConfigClampsToSourceRanges() {
        val state = KeyEffectState.fromMap(
            mapOf(
                KeyEffectPrefs.KEY_GAP_SPEED to 9f,
                KeyEffectPrefs.KEY_GAP_REACH to 0f,
                KeyEffectPrefs.KEY_GAP_WIDTH to 9f,
                KeyEffectPrefs.KEY_GAP_BRIGHTNESS to 0f,
                KeyEffectPrefs.KEY_GAP_TAIL to 9f,
                KeyEffectPrefs.KEY_GAP_LAYERS to 9,
                KeyEffectPrefs.KEY_GAP_STYLE to "diamond",
            ),
        )
        assertEquals(2f, state.gap.speed, 0f)
        assertEquals(1f, state.gap.reach, 0f)
        assertEquals(4f, state.gap.widthDp, 0f)
        assertEquals(0.3f, state.gap.brightness, 0f)
        assertEquals(1f, state.gap.tail, 0f)
        assertEquals(3, state.gap.layers)
        assertEquals(KeyGapLightStyle.DIAMOND, state.gap.style)
        assertEquals(
            KeyGapLightStyle.TRACE,
            KeyEffectState.fromMap(mapOf(KeyEffectPrefs.KEY_GAP_STYLE to "bogus")).gap.style,
        )
    }

    @Test
    fun gapEventNeedsMasterAndOwnSwitch() {
        val off = KeyGapLightConfig(enabled = false)
        KeyGapEvent.entries.forEach { assertFalse(off.eventEnabled(it)) }
        val on = KeyGapLightConfig(enabled = true, voice = false)
        assertTrue(on.eventEnabled(KeyGapEvent.TYPING))
        assertFalse(on.eventEnabled(KeyGapEvent.VOICE))
    }

    @Test
    fun copiedEffectConstants() {
        assertEquals(200L, KeyEffectPrefs.gapPulseDurationMs(1f))
        assertEquals(100L, KeyEffectPrefs.gapPulseDurationMs(2f))
        assertEquals(400L, KeyEffectPrefs.gapPulseDurationMs(0.5f))
        assertEquals(500, KeyEffectPrefs.GLOW_DURATION_MS)
        assertEquals(235, KeyEffectPrefs.CAP_DURATION_MS)
        assertEquals(0.4f, KeyEffectPrefs.GLOW_HOLD_ALPHA, 0f)
        assertEquals(180, KeyEffectPrefs.GLOW_RELEASE_MS)
        assertEquals(16f, KeyEffectPrefs.TOP_CORNER_RADIUS_DP, 0f)
        assertEquals(16f, KeyEffectPrefs.SOFT_TOP_FEATHER_DP, 0f)
        assertEquals(6, KeyEffectPrefs.SOFT_TOP_FEATHER_STEPS)
        assertEquals(1f / 7f, KeyEffectPrefs.featherAlpha(0), 0.0001f)
        assertEquals(6f / 7f, KeyEffectPrefs.featherAlpha(5), 0.0001f)
        assertEquals(0, KeyEffectPrefs.voiceLevel(0f))
        assertEquals(48, KeyEffectPrefs.voiceLevel(1f))
        assertEquals(48, KeyEffectPrefs.voiceLevel(2f))
        assertEquals(1f, KeyEffectPrefs.glowRemaining(0f), 0f)
        assertEquals(0f, KeyEffectPrefs.glowRemaining(1f), 0f)
        assertEquals(1f, KeyEffectPrefs.glowSquareSize(0f), 0f)
        assertEquals(0.3f, KeyEffectPrefs.glowSquareSize(1f), 0.0001f)
    }

    @Test
    fun themedGlowPaletteFollowsAccentHue() {
        // 近灰强调色无色相可跟，回落固定七彩。
        assertNull(KeyEffectPrefs.themedGlowPalette(0xFF808080.toInt()))
        val palette = KeyEffectPrefs.themedGlowPalette(0xFF1E88E5.toInt())
        assertEquals(5, palette?.size)
        assertEquals(7, KeyEffectPrefs.FALLBACK_GLOW_PALETTE.size)
    }
}
