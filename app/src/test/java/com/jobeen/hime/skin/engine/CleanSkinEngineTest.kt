// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.engine

import com.jobeen.hime.skin.compat.cskin.CskinConfigParser
import com.jobeen.hime.skin.runtime.CskinInputState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanSkinEngineTest {

    private val yaml = """
        keyboardHeight: 216
        toolbarHeight: 45
        base: &base
          backgroundStyle: keyBg
          size: {width: {percentage: 0.5}}
        qButton:
          <<: *base
          action: {character: q}
          foregroundStyle: [qFg]
        wButton:
          <<: *base
          action: {character: w}
          foregroundStyle: [wFg]
        keyBg:
          buttonStyleType: geometry
          normalColor: '#FFFFFF80'
          cornerRadius: 6
          insets: {top: 4, left: 3, bottom: 4, right: 3}
        qFg: {buttonStyleType: text, text: q, fontSize: 22}
        wFg: {buttonStyleType: text, text: '${'$'}rimeSchemaName', fontSize: 14}
        keyboardLayout:
          - HStack:
              subviews: [{Cell: qButton}, {Cell: wButton}]
    """.trimIndent()

    @Test fun anchorsMergeKeysAndAlphaColorParse() {
        val doc = CskinConfigParser.parseLayoutDocument(yaml, 2)
        assertEquals(216f, doc.keyboardHeight, 0.01f)
        assertEquals(0x80FFFFFF.toInt(), doc.styles["keyBg"]?.normalColor)
        assertTrue(doc.buttons.containsKey("qButton"))
    }

    @Test fun recursiveSolveSeparatesVisualAndHit() {
        val doc = CskinConfigParser.parseLayoutDocument(yaml, 2)
        val placed = CleanSkinEngine.solve(doc.keyboardLayout, doc, 390f, 216f)
        assertEquals(2, placed.size)
        assertEquals(195f, placed[0].hit.width, 0.5f)
        assertTrue(placed[0].visual.width < placed[0].hit.width)
        assertEquals(195f, placed[1].hit.x, 0.5f)
    }

    @Test fun actionsHttpsOnlyAndNamedCommands() {
        assertEquals(
            CleanSkinEngine.SkinCommand.RimeSwitcher,
            CleanSkinEngine.classifyAction("#RimeSwitcher"),
        )
        assertEquals(
            CleanSkinEngine.SkinCommand.DismissKeyboard,
            CleanSkinEngine.classifyAction("dismissKeyboard"),
        )
        assertEquals(
            CleanSkinEngine.SkinCommand.FloatKeyboard,
            CleanSkinEngine.classifyAction("floatKeyboardType"),
        )
        assertTrue(
            CleanSkinEngine.classifyAction(mapOf("openURL" to "https://example.com"))
                is CleanSkinEngine.SkinCommand.OpenUrl,
        )
        assertEquals(
            CleanSkinEngine.SkinCommand.Rejected,
            CleanSkinEngine.classifyAction(mapOf("openURL" to "http://example.com")),
        )
    }

    @Test fun toolbarCandidateAndPanelRules() {
        val doc = CskinConfigParser.parseLayoutDocument(yaml, 2)
        assertEquals(7, CleanSkinEngine.toolbarIconSlots((1..9).map { "i$it" }).size)
        assertFalse(CleanSkinEngine.showToolbar(hasCandidates = true))
        assertEquals(45f, CleanSkinEngine.candidateBarHeightDp(doc, 390f), 0.01f)
        val (panel, cells) = CleanSkinEngine.panelGrid(390f, 600f)
        assertEquals(8, cells.size)
        assertTrue(panel.x > 0f && panel.right < 390f)
        assertTrue(cells.all { it.width > 0f && it.height > 0f })
    }

    @Test fun dynamicTextAndMinimalDefault() {
        val state = CskinInputState(rimeSchema = "万象", returnKeyLabel = "发送")
        assertEquals(
            "万象/发送",
            CleanSkinEngine.resolveDynamicText("\$rimeSchemaName/\$returnKeyType", state),
        )
        val layout = CleanSkinEngine.minimalDefaultLayout()
        assertEquals(4, layout.rows.size)
        assertTrue(layout.keyCount >= 30)
    }

    @Test fun layoutModelDirectRead() {
        val doc = CskinConfigParser.parseLayoutDocument(yaml, 2)
        val model = CleanSkinEngine.layoutModel(doc, "test", "Test")
        assertEquals(1, model.rows.size)
        assertEquals(2, model.keyCount)
        assertEquals("q", model.rows[0][0].label)
    }
}
