// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F12 助手面板状态机：页签／模式／输入／翻译选项／运行／确认上屏守卫。 */
class AssistantPanelStateTest {

    @Test
    fun `initial state carries input and token`() {
        val state = AssistantPanelStateMachine.initial(
            tab = AssistantTab.HELP_WRITE, input = "你好", focusToken = 7L,
        )
        assertEquals(AssistantTab.HELP_WRITE, state.tab)
        assertEquals("你好", state.input)
        assertEquals(7L, state.focusToken)
        assertEquals(AssistantPhase.IDLE, state.phase)
        assertEquals("polish", state.writeModeId)
    }

    // ---- VA-N1：记住上次模式 ----

    @Test
    fun `initial starts from last modes when valid`() {
        val state = AssistantPanelStateMachine.initial(
            tab = AssistantTab.HELP_WRITE, input = "hi",
            writeModeId = "proofread", askModeId = "chat",
        )
        assertEquals("proofread", state.writeModeId)
        assertEquals("chat", state.askModeId)
    }

    @Test
    fun `initial falls back to constants when no history`() {
        val state = AssistantPanelStateMachine.initial(tab = AssistantTab.ASK_AI, input = "hi")
        assertEquals("polish", state.writeModeId)
        assertEquals("default", state.askModeId)
    }

    @Test
    fun `initial rejects unknown and wrong-kind last modes`() {
        val unknown = AssistantPanelStateMachine.initial(
            tab = AssistantTab.HELP_WRITE, input = "hi",
            writeModeId = "nope", askModeId = "nope",
        )
        assertEquals("polish", unknown.writeModeId)
        assertEquals("default", unknown.askModeId)
        // 问 AI 的 id 传给帮写（及反向）同样回落，不建坏状态。
        val crossed = AssistantPanelStateMachine.initial(
            tab = AssistantTab.HELP_WRITE, input = "hi",
            writeModeId = "chat", askModeId = "polish",
        )
        assertEquals("polish", crossed.writeModeId)
        assertEquals("default", crossed.askModeId)
    }

    @Test
    fun `initial input is capped at max`() {
        val state = AssistantPanelStateMachine.initial(
            tab = AssistantTab.ASK_AI, input = "a".repeat(5000),
        )
        assertEquals(AssistantPanelStateMachine.MAX_INPUT, state.input.length)
    }

    @Test
    fun `switching tab drops preview result`() {
        val state = AssistantPanelStateMachine.initial(tab = AssistantTab.HELP_WRITE, input = "hi")
            .let { AssistantPanelStateMachine.applyResult(it, "result") }
        assertEquals(AssistantPhase.PREVIEW, state.phase)
        val switched = AssistantPanelStateMachine.selectTab(state, AssistantTab.TRANSLATE)
        assertEquals(AssistantPhase.IDLE, switched.phase)
        assertEquals("", switched.result)
    }

    @Test
    fun `write mode selection rejects ask and unknown modes`() {
        val state = AssistantPanelStateMachine.initial(tab = AssistantTab.HELP_WRITE, input = "hi")
        val polished = AssistantPanelStateMachine.selectWriteMode(state, "proofread")
        assertEquals("proofread", polished.writeModeId)
        assertEquals(state, AssistantPanelStateMachine.selectWriteMode(state, "chat"))
        assertEquals(state, AssistantPanelStateMachine.selectWriteMode(state, "nope"))
    }

    @Test
    fun `ask mode selection rejects write modes`() {
        val state = AssistantPanelStateMachine.initial(tab = AssistantTab.ASK_AI, input = "hi")
        val asked = AssistantPanelStateMachine.selectAskMode(state, "ask")
        assertEquals("ask", asked.askModeId)
        assertEquals(state, AssistantPanelStateMachine.selectAskMode(state, "polish"))
    }

    @Test
    fun `set input caps and resets phase`() {
        val state = AssistantPanelStateMachine.initial(tab = AssistantTab.HELP_WRITE, input = "hi")
            .let { AssistantPanelStateMachine.applyResult(it, "result") }
        val changed = AssistantPanelStateMachine.setInput(state, "bye")
        assertEquals("bye", changed.input)
        assertEquals(AssistantPhase.IDLE, changed.phase)
        assertEquals("", changed.result)
    }

    @Test
    fun `vendor selection rejects unknown ids`() {
        val state = AssistantPanelStateMachine.initial(tab = AssistantTab.TRANSLATE, input = "hi")
        val picked = AssistantPanelStateMachine.selectVendor(state, "google")
        assertEquals("google", picked.vendorId)
        assertEquals(state, AssistantPanelStateMachine.selectVendor(state, "nope"))
    }

    @Test
    fun `initial vendor falls back when stored id is gone`() {
        // 离线翻译已删：存量偏好里的 offline 不能建出无路由的状态。
        val state = AssistantPanelStateMachine.initial(
            tab = AssistantTab.TRANSLATE, input = "hi", vendorId = "offline",
        )
        assertEquals(TranslationVendor.MICROSOFT.id, state.vendorId)
        val kept = AssistantPanelStateMachine.initial(
            tab = AssistantTab.TRANSLATE, input = "hi", vendorId = "ai",
        )
        assertEquals("ai", kept.vendorId)
    }

    @Test
    fun `language selection rejects unknown codes`() {
        val state = AssistantPanelStateMachine.initial(tab = AssistantTab.TRANSLATE, input = "hi")
        val picked = AssistantPanelStateMachine.selectLanguages(state, "en", "ja")
        assertEquals("en", picked.sourceLang)
        assertEquals("ja", picked.targetLang)
        assertEquals(state, AssistantPanelStateMachine.selectLanguages(state, "xx", "ja"))
    }

    @Test
    fun `validate blank input and bad translate config`() {
        val blank = AssistantPanelStateMachine.initial(tab = AssistantTab.HELP_WRITE, input = "  ")
        assertEquals("empty_input", AssistantPanelStateMachine.validate(blank))
        val badTarget = AssistantPanelStateMachine.initial(tab = AssistantTab.TRANSLATE, input = "hi")
            .copy(targetLang = "auto")
        assertEquals("invalid_input", AssistantPanelStateMachine.validate(badTarget))
        val ok = AssistantPanelStateMachine.initial(tab = AssistantTab.TRANSLATE, input = "hi")
        assertNull(AssistantPanelStateMachine.validate(ok))
    }

    @Test
    fun `begin run clears result and error`() {
        val state = AssistantPanelStateMachine.initial(tab = AssistantTab.HELP_WRITE, input = "hi")
            .let { AssistantPanelStateMachine.applyError(it, "network", "boom") }
        val running = AssistantPanelStateMachine.beginRun(state)
        assertEquals(AssistantPhase.WORKING, running.phase)
        assertNull(running.errorCode)
    }

    @Test
    fun `apply blank result is empty_result error`() {
        val state = AssistantPanelStateMachine.initial(tab = AssistantTab.HELP_WRITE, input = "hi")
            .let { AssistantPanelStateMachine.beginRun(it) }
        val errored = AssistantPanelStateMachine.applyResult(state, "   ")
        assertEquals(AssistantPhase.ERROR, errored.phase)
        assertEquals("empty_result", errored.errorCode)
    }

    @Test
    fun `confirm insert requires preview and matching token`() {
        val state = AssistantPanelStateMachine.initial(tab = AssistantTab.HELP_WRITE, input = "hi", focusToken = 7L)
            .let { AssistantPanelStateMachine.applyResult(it, "result") }
        assertEquals("result", AssistantPanelStateMachine.confirmInsert(state, 7L))
        assertNull(AssistantPanelStateMachine.confirmInsert(state, 8L))
        val idle = AssistantPanelStateMachine.initial(tab = AssistantTab.HELP_WRITE, input = "hi", focusToken = 7L)
        assertNull(AssistantPanelStateMachine.confirmInsert(idle, 7L))
    }

    @Test
    fun `current mode follows tab`() {
        val write = AssistantPanelStateMachine.initial(tab = AssistantTab.HELP_WRITE, input = "hi")
        assertEquals("polish", write.currentMode()?.id)
        val ask = AssistantPanelStateMachine.initial(tab = AssistantTab.ASK_AI, input = "hi")
        assertEquals("default", ask.currentMode()?.id)
        val tr = AssistantPanelStateMachine.initial(tab = AssistantTab.TRANSLATE, input = "hi")
        assertNull(tr.currentMode())
    }
}
