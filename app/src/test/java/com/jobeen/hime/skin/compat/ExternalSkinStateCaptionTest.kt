// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.runtime.InputStateSnapshot
import com.jobeen.hime.skin.runtime.KeyboardSkinRuntime
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ExternalSkinStateCaptionTest {
    private fun snapshot(clear: Boolean): SkinSnapshot {
        val doc = ExternalSkinYaml.parseTree("""
            key:
              foregroundStyle:
                - conditionKey: 'rime${'$'}ascii_mode'
                  conditionValue: false
                  styleName: chinese
                - conditionKey: 'rime${'$'}ascii_mode'
                  conditionValue: true
                  styleName: ${if (clear) "~" else "english"}
            chinese: {buttonStyleType: text, text: 中, normalColor: '#223344', fontSize: 20}
            english: {buttonStyleType: text, text: En, normalColor: '#445566', fontSize: 22}
        """.trimIndent()) as LayoutImport.MapNode
        val model = LayoutModel("fixture", "Fixture", listOf(listOf(LayoutKeyModel(
            stableId = "key", label = "stale", widthWeight = 1.0, rowSpan = 1,
            alignSpanEnd = false, tap = SkinAction.Text("q"), swipeUp = null,
            swipeDown = null, longPress = null, secondaryLabel = "old", styleRef = "key",
        ))))
        val page = ExternalKeyboardSkinBuilder({ null }, {}).page(model, doc.entries.toMap(), null)
        return SkinSnapshot(
            "fixture", "Fixture", SkinSource.APPEARANCE_JSON, "hash", 1, model,
            page.lightStyle, assetDir = File("."),
        )
    }

    @Test fun conditionChangesCaptionAndKeepsActionAndSourceImmutable() {
        val source = snapshot(false)
        val cn = KeyboardSkinRuntime.rowsFor(source).single().single()
        val en = KeyboardSkinRuntime.rowsFor(source, InputStateSnapshot(asciiMode = true)).single().single()
        assertEquals("中", (cn.appearance as KeyDef.Appearance.Text).displayText)
        assertEquals("En", (en.appearance as KeyDef.Appearance.Text).displayText)
        assertEquals(
            cn.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single().action,
            en.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single().action,
        )
        assertEquals("stale", source.layout.rows.single().single().label)
        assertEquals(22f, en.appearance.skinTextSize)
    }

    @Test fun explicitNullClearsCaptionAndPreviousForegroundStyle() {
        val source = snapshot(true)
        val empty = KeyboardSkinRuntime.rowsFor(source, InputStateSnapshot(asciiMode = true)).single().single().appearance
        assertEquals("", (empty as KeyDef.Appearance.Text).displayText)
        assertTrue(empty.skinHidePrimaryText)
        assertNull(empty.skinTextColor)
        assertNull(empty.skinTextSize)
        assertEquals("中", (KeyboardSkinRuntime.rowsFor(source).single().single().appearance as KeyDef.Appearance.Text).displayText)
    }
}
