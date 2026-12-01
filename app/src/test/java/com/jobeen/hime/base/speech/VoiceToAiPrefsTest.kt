// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** E10 语音发 AI 偏好默认值（方案卡口径）：三档默认仅已进模式，太短默认 2 字，太长默认 500 字，超时默认 20 秒。 */
class VoiceToAiPrefsTest {

    @Test
    fun defaults_matchSpec() {
        val defaults = VoiceToAiPrefs.DEFAULTS
        assertEquals(VoiceToAiPrefs.SEND_WHEN_ARMED, defaults.sendMode)
        assertTrue(defaults.commitSource)
        assertTrue(defaults.stackFixPrompt)
        assertTrue(defaults.fixPrompt.isNotBlank())
        assertEquals(VoiceToAiPrefs.DEFAULT_FIX_PROMPT, defaults.fixPrompt)
        assertTrue(defaults.commitOnFail)
        assertEquals(20, defaults.timeoutSec)
        assertEquals(2, defaults.minChars)
        assertEquals(500, defaults.maxChars)
        assertTrue(defaults.showStatus)
    }

    @Test
    fun sendModeConstants_areDistinct() {
        assertEquals(0, VoiceToAiPrefs.SEND_WHEN_ARMED)
        assertEquals(1, VoiceToAiPrefs.SEND_ALWAYS)
        assertEquals(2, VoiceToAiPrefs.SEND_NEVER)
    }

    @Test
    fun enabled_onlyFalseWhenNever() {
        assertTrue(VoiceToAiSettings(sendMode = VoiceToAiPrefs.SEND_WHEN_ARMED).enabled)
        assertTrue(VoiceToAiSettings(sendMode = VoiceToAiPrefs.SEND_ALWAYS).enabled)
        assertFalse(VoiceToAiSettings(sendMode = VoiceToAiPrefs.SEND_NEVER).enabled)
    }

    @Test
    fun alwaysSend_onlyWhenAlways() {
        assertFalse(VoiceToAiSettings(sendMode = VoiceToAiPrefs.SEND_WHEN_ARMED).alwaysSend)
        assertTrue(VoiceToAiSettings(sendMode = VoiceToAiPrefs.SEND_ALWAYS).alwaysSend)
        assertFalse(VoiceToAiSettings(sendMode = VoiceToAiPrefs.SEND_NEVER).alwaysSend)
    }

    @Test
    fun defaultFixPrompt_mentionsVoiceErrors() {
        // 默认纠错提示词须点明「语音识别可能有错、先纠错再执行要求」。
        val prompt = VoiceToAiPrefs.DEFAULT_FIX_PROMPT
        assertTrue(prompt.contains("语音识别"))
        assertTrue(prompt.contains("纠正"))
    }
}
