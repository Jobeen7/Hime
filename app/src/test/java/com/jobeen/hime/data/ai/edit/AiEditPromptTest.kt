// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 润色提示词解析与消息拼装单测（D06）：纯函数，不碰网络与数据库。 */
class AiEditPromptTest {

    @Test
    fun resolveDefaultsToProofread() {
        val resolved = resolvePolishPreset(BUILTIN_POLISH_PRESETS, null)
        assertTrue(resolved is PolishPresetResolution.Preset)
        assertEquals(DEFAULT_POLISH_PRESET_ID, (resolved as PolishPresetResolution.Preset).preset.id)
    }

    @Test
    fun resolveUnknownIdFallsBackToDefault() {
        val resolved = resolvePolishPreset(BUILTIN_POLISH_PRESETS, "no-such-preset")
        assertEquals(DEFAULT_POLISH_PRESET_ID, (resolved as PolishPresetResolution.Preset).preset.id)
    }

    @Test
    fun resolveSkipPolish() {
        assertEquals(
            PolishPresetResolution.SkipPolish,
            resolvePolishPreset(BUILTIN_POLISH_PRESETS, SKIP_POLISH_ID),
        )
    }

    @Test
    fun resolveCustomPresetHit() {
        val custom = AiEditPromptPreset("custom.1", "我的", "改写：{{input}}")
        val resolved = resolvePolishPreset(BUILTIN_POLISH_PRESETS + custom, "custom.1")
        assertEquals("custom.1", (resolved as PolishPresetResolution.Preset).preset.id)
    }

    @Test
    fun buildMessagesReplacesPlaceholder() {
        val preset = BUILTIN_POLISH_PRESETS.first { it.id == DEFAULT_POLISH_PRESET_ID }
        val messages = buildPolishMessages(preset, "你好世界")
        assertEquals(2, messages.size)
        assertEquals("system", messages[0].role)
        assertEquals("user", messages[1].role)
        assertTrue(messages[1].content.contains("你好世界"))
        assertTrue(!messages[1].content.contains(POLISH_INPUT_PLACEHOLDER))
    }

    @Test
    fun buildMessagesEmptyPresetFallsBackToRawText() {
        val preset = AiEditPromptPreset("x", "空", "")
        val messages = buildPolishMessages(preset, "原文")
        assertEquals("原文", messages[1].content)
    }
}
