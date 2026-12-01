// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 润色预设偏好编解码单测（D06）：纯函数，不碰 SharedPreferences。 */
class AiEditPrefsCodecTest {

    @Test
    fun encodeDecodeRoundTrip() {
        val presets = listOf(
            AiEditPromptPreset("custom.1", "我的", "改写：{{input}}"),
            AiEditPromptPreset("custom.2", "翻译", "翻译成英文：{{input}}"),
        )
        val decoded = AiEditPrefs.decodeCustomPresets(AiEditPrefs.encodeCustomPresets(presets))
        assertEquals(presets, decoded)
    }

    @Test
    fun decodeCorruptJsonReturnsEmpty() {
        assertEquals(emptyList<AiEditPromptPreset>(), AiEditPrefs.decodeCustomPresets("{不是 json"))
        assertEquals(emptyList<AiEditPromptPreset>(), AiEditPrefs.decodeCustomPresets(null))
        assertEquals(emptyList<AiEditPromptPreset>(), AiEditPrefs.decodeCustomPresets("  "))
    }

    @Test
    fun decodeFiltersBuiltinAndBlank() {
        val raw = AiEditPrefs.encodeCustomPresets(
            listOf(
                AiEditPromptPreset(DEFAULT_POLISH_PRESET_ID, "校对润色", "x", builtin = true),
                AiEditPromptPreset("", "无 id", "x"),
                AiEditPromptPreset("custom.9", "有效", "改写：{{input}}"),
            ),
        )
        val decoded = AiEditPrefs.decodeCustomPresets(raw)
        assertEquals(listOf("custom.9"), decoded.map { it.id })
    }
}
