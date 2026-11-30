// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutKeyDefBuilderTest {

    private fun key(
        stableId: String,
        label: String,
        width: Double,
        tap: SkinAction? = SkinAction.Text(label),
        swipeUp: SkinAction? = null,
        swipeDown: SkinAction? = null,
        longPress: List<SkinAction>? = null,
        swipeLeft: SkinAction? = null,
        swipeRight: SkinAction? = null,
        repeat: SkinAction? = null,
    ) = LayoutKeyModel(
        stableId = stableId,
        label = label,
        widthWeight = width,
        rowSpan = 1,
        alignSpanEnd = false,
        tap = tap,
        swipeUp = swipeUp,
        swipeDown = swipeDown,
        longPress = longPress,
        swipeLeft = swipeLeft,
        swipeRight = swipeRight,
        repeat = repeat,
    )

    @Test fun build_preservesFractionsWithoutRenormalizing() {
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(
                listOf(key("k1", "q", 0.1), key("k2", "w", 0.2)),
                listOf(key("k3", "a", 0.4)),
            ),
        )
        val result = LayoutKeyDefBuilder.build(model)
        assertTrue(result.issues.isEmpty())
        assertEquals(2, result.keyDefs.size)
        val row0 = result.keyDefs[0]
        assertEquals(0.1f, (row0[0].appearance as KeyDef.Appearance.Text).percentWidth, 0.001f)
        assertEquals(0.2f, (row0[1].appearance as KeyDef.Appearance.Text).percentWidth, 0.001f)
        // 行和 0.3 不重归一：所见即所得，行和 < 1.0 的行按键居中。
        assertEquals(0.4f, (result.keyDefs[1][0].appearance as KeyDef.Appearance.Text).percentWidth, 0.001f)
    }

    @Test fun build_logicalIds() {
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(listOf(key("k1", "q", 1.0))),
        )
        val def = LayoutKeyDefBuilder.build(model).keyDefs[0][0]
        assertEquals("layout-b:K-k1", def.id)
        assertEquals("q", (def.appearance as KeyDef.Appearance.Text).displayText)
    }

    @Test fun build_mapsTapSwipeLongPressRepeat() {
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(
                listOf(
                    key(
                        "k1", "q", 1.0,
                        tap = SkinAction.Command(WhitelistAction.DELETE),
                        swipeUp = SkinAction.Text("Q"),
                        swipeDown = SkinAction.Command(WhitelistAction.SPACE),
                        swipeLeft = SkinAction.Command(WhitelistAction.CURSOR_LEFT),
                        swipeRight = SkinAction.Command(WhitelistAction.CURSOR_RIGHT),
                        longPress = listOf(SkinAction.Text("1")),
                        repeat = SkinAction.Text("q"),
                    ),
                ),
            ),
        )
        val def = LayoutKeyDefBuilder.build(model).keyDefs[0][0]
        val press = def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.BackspaceAction, press.action)
        val swipe = def.behaviors.filterIsInstance<KeyDef.Behavior.Swipe>().single()
        assertEquals(KeyboardAction.KeySequenceAction("Q"), swipe.upAction)
        assertEquals(KeyboardAction.SpaceAction, swipe.downAction)
        assertEquals(KeyboardAction.CursorMoveAction(-1), swipe.leftAction)
        assertEquals(KeyboardAction.CursorMoveAction(1), swipe.rightAction)
        val long = def.behaviors.filterIsInstance<KeyDef.Behavior.LongPress>().single()
        assertEquals(KeyboardAction.KeySequenceAction("1"), long.action)
        val repeat = def.behaviors.filterIsInstance<KeyDef.Behavior.Repeat>().single()
        assertEquals(KeyboardAction.KeySequenceAction("q"), repeat.action)
    }

    @Test fun build_textTap_isKeySequence() {
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(listOf(key("k1", "a", 1.0))),
        )
        val def = LayoutKeyDefBuilder.build(model).keyDefs[0][0]
        val press = def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.KeySequenceAction("a"), press.action)
    }

    @Test fun build_missingTap_reportsIssueAndNoPress() {
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(listOf(key("k1", "q", 1.0, tap = null))),
        )
        val result = LayoutKeyDefBuilder.build(model)
        assertTrue(result.issues.any { it.contains("未设置点按动作") })
        assertTrue(result.keyDefs[0][0].behaviors.filterIsInstance<KeyDef.Behavior.Press>().isEmpty())
    }

    @Test fun build_longPressMany_takesFirstAndReports() {
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(
                listOf(
                    key(
                        "k1", "q", 1.0,
                        longPress = listOf(SkinAction.Text("1"), SkinAction.Text("2")),
                    ),
                ),
            ),
        )
        val result = LayoutKeyDefBuilder.build(model)
        assertTrue(result.issues.any { it.contains("长按动作有 2 个") })
        val long = result.keyDefs[0][0].behaviors.filterIsInstance<KeyDef.Behavior.LongPress>().single()
        assertEquals(KeyboardAction.KeySequenceAction("1"), long.action)
    }

    @Test fun build_preeditAndUppercased() {
        val k = key("k1", "q", 1.0).copy(
            preeditTap = SkinAction.Text("Q"),
            uppercasedTap = SkinAction.Text("Q"),
        )
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(listOf(k)),
        )
        val def = LayoutKeyDefBuilder.build(model).keyDefs[0][0]
        val press = def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.KeySequenceAction("Q"), press.preeditAction)
        assertEquals(KeyboardAction.KeySequenceAction("Q"), press.uppercasedAction)
        assertNotNull(press.action)
    }

    @Test fun build_spanFields_passThrough() {
        val k = key("k1", " tall ", 0.2).copy(rowSpan = 3, alignSpanEnd = true, spanCol = 2, spanColEnd = 3)
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(listOf(k)),
        )
        val appearance = LayoutKeyDefBuilder.build(model).keyDefs[0][0].appearance as KeyDef.Appearance.Text
        assertEquals(3, appearance.rowSpan)
        assertTrue(appearance.alignSpanEnd)
        assertEquals(2, appearance.spanCol)
        assertEquals(3, appearance.spanColEnd)
        assertNull(LayoutKeyDefBuilder.build(model).issues.firstOrNull())
    }
}
