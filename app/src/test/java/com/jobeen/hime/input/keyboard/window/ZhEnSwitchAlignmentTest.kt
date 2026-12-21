// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.window

import com.jobeen.hime.skin.model.KeyboardTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 中英切换整链对齐（Lee 2026-12-20 真机录屏：点中/英后一直
 * 26 键英文面、字母直接上屏；诊断包：方案 wanxiang_t9 而键盘
 * Qwerty / alphabetic，方案与键盘面不一致）。
 *
 * 断环两处：
 * 1. 中/英键（toggle ascii）只翻偏好、不切键盘类型，面停在
 *    alphabetic；皮肤中/英键（keyboardType）只切类型、不翻
 *    偏好，引擎模式停在旧值。两条入口必须互相同步。
 * 2. 显式切方案（rotate/select）时全局类型层把方案布局否决：
 *    t9 方案 + alphabetic 全局类型 + 英文偏好 → 仍解析 Qwerty。
 *    来源仓切方案直接 switchTo(方案布局)，无此否决层。
 */
class ZhEnSwitchAlignmentTest {

    @Test
    fun chineseModeMapsToPinyinType() {
        assertEquals(KeyboardTypes.PINYIN, mainTypeForChineseMode(true))
        assertEquals(KeyboardTypes.ALPHABETIC, mainTypeForChineseMode(false))
    }

    @Test
    fun mainTypeMapsBackToChineseMode() {
        assertEquals(true, chineseModeForMainType(KeyboardTypes.PINYIN))
        assertEquals(false, chineseModeForMainType(KeyboardTypes.ALPHABETIC))
        assertNull(chineseModeForMainType(KeyboardTypes.SYMBOLIC))
        assertNull(chineseModeForMainType(null))
    }

    @Test
    fun explicitSchemeSwitch_t9LayoutNotVetoedByGlobalAlphabetic() {
        assertEquals(
            "T9",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = null,
                rememberedUsable = false,
                globalType = KeyboardTypes.ALPHABETIC,
                asciiMode = true,
                memoryEnabled = true,
                explicitSchemeSwitch = true,
            ),
        )
    }

    @Test
    fun explicitSchemeSwitch_qwertyLayoutNotVetoedByGlobalPinyin() {
        assertEquals(
            "Qwerty",
            resolveSchemeKeyboardTarget(
                schemeLayout = "Qwerty",
                explicitKeyboardId = null,
                rememberedKeyboardId = null,
                rememberedUsable = false,
                globalType = KeyboardTypes.PINYIN,
                asciiMode = false,
                memoryEnabled = true,
                explicitSchemeSwitch = true,
            ),
        )
    }

    @Test
    fun explicitSchemeSwitch_notVetoedByRememberedOrExplicitLayout() {
        // 先红（复测 B）：显式切回 t9 方案时，按方案记忆的 Qwerty
        // 与显式自创布局都不得否决方案面。
        assertEquals(
            "T9",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = "custom:mine",
                rememberedKeyboardId = "Qwerty",
                rememberedUsable = true,
                globalType = KeyboardTypes.ALPHABETIC,
                asciiMode = true,
                memoryEnabled = true,
                explicitSchemeSwitch = true,
            ),
        )
    }

    @Test
    fun resume_rememberedLayoutStillWins() {
        assertEquals(
            "Qwerty",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = "Qwerty",
                rememberedUsable = true,
                globalType = null,
                asciiMode = false,
                memoryEnabled = true,
                explicitSchemeSwitch = false,
            ),
        )
    }

    @Test
    fun resume_globalAlphabeticStillWinsInAsciiMode() {
        // 非显式切方案（重开/恢复）保持既有口径：主动英文保留。
        assertEquals(
            "Qwerty",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = null,
                rememberedUsable = false,
                globalType = KeyboardTypes.ALPHABETIC,
                asciiMode = true,
                memoryEnabled = true,
                explicitSchemeSwitch = false,
            ),
        )
    }

    @Test
    fun toggleAsciiActionSyncsTypeAndKeyboardTypeActionSyncsMode() {
        // 接线守门：两条中英入口都必须同时动偏好与类型。
        val handler = java.io.File(
            "src/main/java/com/jobeen/hime/input/KeyActionHandler.kt",
        ).takeIf { it.isFile } ?: java.io.File(
            "app/src/main/java/com/jobeen/hime/input/KeyActionHandler.kt",
        )
        assertTrue("KeyActionHandler.kt not found", handler.isFile)
        val text = handler.readText()
        val toggleBlock = text.substringAfter("ToggleAsciiModeAction")
            .substringBefore("SwitchKeyboardTypeAction")
        assertTrue(toggleBlock.contains("setAsciiModeEnabled"))
        assertTrue(toggleBlock.contains("switchKeyboardType"))
        val typeBlock = text.substringAfter("SwitchKeyboardTypeAction")
            .take(600)
        assertTrue(typeBlock.contains("chineseModeForMainType"))
        assertFalse(typeBlock.contains("TODO"))
    }
}
