// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.layout

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** LayoutModel → KeyDef：宽度归一、动作映射、副标外观、行列 stableId。 */
class LayoutKeyDefBuilderTest {

    private fun model() = LayoutModel(
        layoutId = "demo",
        name = "Demo",
        rows = listOf(
            listOf(
                LayoutKeyModel(
                    stableId = "r0c0", label = "q", widthWeight = 1.0,
                    rowSpan = 1, alignSpanEnd = false,
                    tap = SkinAction.Text("q"),
                    swipeUp = SkinAction.Text("Q"),
                    swipeDown = null,
                    longPress = listOf(SkinAction.Text("1")),
                    secondaryLabel = "1",
                ),
                LayoutKeyModel(
                    stableId = "r0c1", label = "退格", widthWeight = 3.0,
                    rowSpan = 1, alignSpanEnd = false,
                    tap = SkinAction.Command(WhitelistAction.DELETE),
                    swipeUp = null, swipeDown = null, longPress = null,
                ),
            ),
            listOf(
                LayoutKeyModel(
                    stableId = "r1c0", label = "空格", widthWeight = 4.0,
                    rowSpan = 1, alignSpanEnd = false,
                    tap = SkinAction.Command(WhitelistAction.SPACE),
                    swipeUp = null, swipeDown = null, longPress = null,
                    repeat = SkinAction.Command(WhitelistAction.SPACE),
                ),
            ),
        ),
    )

    @Test fun widthsNormalizedPerRow() {
        val defs = LayoutKeyDefBuilder.toKeyDefs(model())
        assertEquals(2, defs.size)
        // 行 1：1.0/4.0 → 0.25 / 0.75；行 2：单键 4.0/4.0 → 1.0（封顶 0.95）。
        assertEquals(0.25f, (defs[0][0].appearance as KeyDef.Appearance.Text).percentWidth, 0.001f)
        assertEquals(0.75f, (defs[0][1].appearance as KeyDef.Appearance.Text).percentWidth, 0.001f)
        assertEquals(0.95f, (defs[1][0].appearance as KeyDef.Appearance.Text).percentWidth, 0.001f)
    }

    @Test fun actionsMapped() {
        val defs = LayoutKeyDefBuilder.toKeyDefs(model())
        val q = defs[0][0]
        assertEquals("demo:K-r0c0", q.id)
        assertTrue(q.appearance is KeyDef.Appearance.AltText)
        assertEquals("1", (q.appearance as KeyDef.Appearance.AltText).altText)
        val press = q.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.KeySequenceAction("q"), press.action)
        val swipe = q.behaviors.filterIsInstance<KeyDef.Behavior.Swipe>().single()
        assertEquals(KeyboardAction.KeySequenceAction("Q"), swipe.upAction)
        val longPress = q.behaviors.filterIsInstance<KeyDef.Behavior.LongPress>().single()
        assertEquals(KeyboardAction.KeySequenceAction("1"), longPress.action)

        val backspace = defs[0][1]
        val bsPress = backspace.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.BackspaceAction, bsPress.action)
        assertEquals(KeyDef.Appearance.Variant.Alternative, backspace.appearance.variant)

        val space = defs[1][0]
        val spPress = space.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.SpaceAction, spPress.action)
        assertTrue(space.behaviors.any { it is KeyDef.Behavior.Repeat })
    }

    @Test fun emptyRowsDropped() {
        val empty = LayoutModel(layoutId = "e", name = "E", rows = listOf(emptyList(), listOf(
            LayoutKeyModel(
                stableId = "r1c0", label = "a", widthWeight = 1.0,
                rowSpan = 1, alignSpanEnd = false,
                tap = SkinAction.Text("a"), swipeUp = null, swipeDown = null, longPress = null,
            ),
        )))
        assertEquals(1, LayoutKeyDefBuilder.toKeyDefs(empty).size)
    }
}
