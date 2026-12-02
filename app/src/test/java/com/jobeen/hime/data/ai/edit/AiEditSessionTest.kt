// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI 编辑会话状态机与目标解析单测（D06）：纯逻辑。 */
class AiEditSessionTest {

    @Test
    fun forRecognizedStartsEditing() {
        val session = AiEditSession.forRecognized("你好")
        assertEquals("你好", session.originalText)
        assertEquals("你好", session.recognizedText)
        assertEquals(AiEditPhase.Editing, session.phase)
    }

    @Test
    fun forVoiceInstructionStartsListening() {
        val session = AiEditSession.forVoiceInstruction("待改文本")
        assertEquals(AiEditPhase.Listening, session.phase)
        assertEquals("待改文本", session.originalText)
    }

    @Test
    fun polishFlowTransitions() {
        val session = AiEditSession.forRecognized("原文")
            .selectPreset(DEFAULT_POLISH_PRESET_ID)
            .startPolishing()
        assertEquals(AiEditPhase.Polishing, session.phase)
        val polished = session.onPolished("润色后")
        assertEquals("润色后", polished.polishedText)
        assertEquals(AiEditPhase.Polishing, polished.phase)
        assertEquals("润色后", polished.textToCommit())
        val done = polished.applied()
        assertEquals(AiEditPhase.Done, done.phase)
    }

    @Test
    fun startPolishingOnlyFromEditing() {
        val idle = AiEditSession("原文")
        assertEquals(AiEditPhase.Idle, idle.startPolishing().phase)
        val listening = AiEditSession.forVoiceInstruction("原文")
        assertEquals(AiEditPhase.Listening, listening.startPolishing().phase)
    }

    @Test
    fun polishFailureKeepsOriginal() {
        val session = AiEditSession.forRecognized("原文")
            .startPolishing()
            .onPolishFailed("http")
        assertEquals(AiEditPhase.Failed, session.phase)
        assertEquals("http", session.errorCode)
        assertEquals("原文", session.textToCommit())
    }

    @Test
    fun skipPolishCommitsOriginal() {
        val session = AiEditSession.forRecognized("原文")
            .selectPreset(SKIP_POLISH_ID)
        assertEquals("原文", session.textToCommit())
    }

    @Test
    fun dismissedReturnsToIdle() {
        val session = AiEditSession.forRecognized("原文")
            .startPolishing()
            .onPolishFailed("http")
            .dismissed()
        assertEquals(AiEditPhase.Idle, session.phase)
        assertEquals(null, session.errorCode)
        assertEquals(null, session.polishedText)
    }

    @Test
    fun resolveTargetSelectionWins() {
        assertEquals(
            EditTarget.Selection("选区"),
            resolveEditTarget("选区", "上次语音", "全文"),
        )
    }

    @Test
    fun resolveTargetLastAsrByDefault() {
        assertEquals(
            EditTarget.LastAsr("上次语音"),
            resolveEditTarget(null, "上次语音", "全文"),
        )
        assertEquals(
            EditTarget.FullText("全文"),
            resolveEditTarget(null, "上次语音", "全文", defaultToLastAsr = false),
        )
    }

    @Test
    fun resolveTargetNoneWhenAllEmpty() {
        assertEquals(EditTarget.None, resolveEditTarget(null, null, "  "))
        assertEquals(EditTarget.None, resolveEditTarget("", "", ""))
    }
}
