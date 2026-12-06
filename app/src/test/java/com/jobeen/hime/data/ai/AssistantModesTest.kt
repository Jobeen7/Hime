// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import com.jobeen.hime.data.merge.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F12 助手模式表：11 种模式、触发码唯一、窄链意图映射、AI 翻译选模式。 */
class AssistantModesTest {

    @Test
    fun `11 modes with unique ids and codes`() {
        assertEquals(11, AssistantModes.ALL.size)
        assertEquals(11, AssistantModes.ALL.map { it.id }.toSet().size)
        assertEquals(11, AssistantModes.ALL.map { it.code }.toSet().size)
    }

    @Test
    fun `nine modes keep their codes`() {
        assertEquals("default", AssistantModes.byCode("ai;")?.id)
        assertEquals("eng", AssistantModes.byCode("eg;")?.id)
        assertEquals("jp", AssistantModes.byCode("jp;")?.id)
        assertEquals("polish", AssistantModes.byCode("rs;")?.id)
        assertEquals("zh", AssistantModes.byCode("fy;")?.id)
        assertEquals("proofread", AssistantModes.byCode("jd;")?.id)
        assertEquals("expand", AssistantModes.byCode("kx;")?.id)
        assertEquals("reply", AssistantModes.byCode("hf;")?.id)
        assertEquals("chat", AssistantModes.byCode("lt;")?.id)
    }

    @Test
    fun `two added modes are summarize and ask`() {
        assertEquals("summarize", AssistantModes.byCode("zj;")?.id)
        assertEquals("ask", AssistantModes.byCode("tw;")?.id)
        assertEquals("总结", AssistantModes.byId("summarize")?.displayName)
        assertEquals("提问", AssistantModes.byId("ask")?.displayName)
    }

    @Test
    fun `unknown id and code return null`() {
        assertNull(AssistantModes.byId("nope"))
        assertNull(AssistantModes.byCode("xx;"))
    }

    @Test
    fun `every mode has a non-blank system prompt`() {
        for (mode in AssistantModes.ALL) {
            assertTrue(mode.id, mode.systemPrompt.isNotBlank())
            assertTrue(mode.id, mode.displayName.isNotBlank())
        }
    }

    @Test
    fun `translate modes carry target langs`() {
        assertEquals("en", AssistantModes.byId("eng")?.targetLang)
        assertEquals("ja", AssistantModes.byId("jp")?.targetLang)
        assertEquals("zh-Hans", AssistantModes.byId("zh")?.targetLang)
        assertNull(AssistantModes.byId("polish")?.targetLang)
    }

    @Test
    fun `kinds partition the table`() {
        assertEquals(5, AssistantModes.ofKind(AssistantModes.Kind.WRITE).size)
        assertEquals(3, AssistantModes.ofKind(AssistantModes.Kind.ASK).size)
        assertEquals(3, AssistantModes.ofKind(AssistantModes.Kind.TRANSLATE).size)
    }

    @Test
    fun `narrow intent maps to a mode`() {
        assertEquals("summarize", AssistantModes.forNarrowIntent(Assistant.Intent.SUMMARIZE).id)
        assertEquals("zh", AssistantModes.forNarrowIntent(Assistant.Intent.TRANSLATE).id)
        assertEquals("polish", AssistantModes.forNarrowIntent(Assistant.Intent.REWRITE).id)
        assertEquals("default", AssistantModes.forNarrowIntent(Assistant.Intent.UNKNOWN).id)
    }

    @Test
    fun `ai translate mode by target lang`() {
        assertEquals("eng", AssistantModes.aiTranslateModeFor("en").id)
        assertEquals("jp", AssistantModes.aiTranslateModeFor("ja").id)
        assertEquals("zh", AssistantModes.aiTranslateModeFor("zh-Hans").id)
        assertEquals("default", AssistantModes.aiTranslateModeFor("fr").id)
        assertNotNull(AssistantModes.aiTranslateSystemPrompt("fr"))
        assertTrue(AssistantModes.aiTranslateSystemPrompt("fr").contains("法语"))
    }

    /** G4-P3-3：默认模式非空访问器——注册表恒含 "default"，取代调用方的 byId(...)!!。 */
    @Test
    fun `default mode accessor returns default`() {
        assertEquals("default", AssistantModes.defaultMode().id)
        assertEquals(AssistantModes.byId("default"), AssistantModes.defaultMode())
    }

    /** G4-P3-3：帮写默认模式非空访问器——注册表恒含 "polish"，取代调用方的 byId(...)!!。 */
    @Test
    fun `help write default mode accessor returns polish`() {
        assertEquals("polish", AssistantModes.helpWriteDefaultMode().id)
        assertEquals(AssistantModes.byId("polish"), AssistantModes.helpWriteDefaultMode())
    }
}
