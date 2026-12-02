// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 面板入口注册表单测（D06）：假宿主，不碰键盘 UI。 */
class AiEditPanelRegistryTest {

    private class FakeHost : AiAssistantPanelHost {
        var shown: AiEditSession? = null
        var hideCalls = 0

        override fun showAiEditPanel(session: AiEditSession) {
            shown = session
        }

        override fun hideAiEditPanel() {
            hideCalls++
        }
    }

    @After
    fun tearDown() {
        AiEditPanelRegistry.unregister()
    }

    @Test
    fun showWithoutHostReturnsFalse() {
        assertFalse(AiEditPanelRegistry.showForRecognized("你好"))
    }

    @Test
    fun registeredHostReceivesRecognizedSession() {
        val host = FakeHost()
        AiEditPanelRegistry.register(host)
        assertTrue(AiEditPanelRegistry.showForRecognized("你好"))
        val session = host.shown
        assertEquals("你好", session?.originalText)
        assertEquals(AiEditPhase.Editing, session?.phase)
    }

    @Test
    fun openVoiceEditStartsListening() {
        val host = FakeHost()
        AiEditPanelRegistry.register(host)
        assertTrue(AiEditPanelRegistry.openVoiceEdit("待改文本"))
        assertEquals(AiEditPhase.Listening, host.shown?.phase)
        assertEquals("待改文本", host.shown?.originalText)
    }

    @Test
    fun blankTextDoesNotShow() {
        val host = FakeHost()
        AiEditPanelRegistry.register(host)
        assertFalse(AiEditPanelRegistry.showForRecognized("  "))
        assertEquals(null, host.shown)
    }

    @Test
    fun unregisterStopsDelivery() {
        val host = FakeHost()
        AiEditPanelRegistry.register(host)
        AiEditPanelRegistry.unregister()
        assertFalse(AiEditPanelRegistry.showForRecognized("你好"))
        assertEquals(null, host.shown)
    }
}
