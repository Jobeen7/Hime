// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.layout

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
        // 行 1：权重和超 1 时才归一；行 2 单键宽度保持原比例。
        assertEquals(0.25f, (defs[0][0].appearance as KeyDef.Appearance.Text).percentWidth, 0.001f)
        assertEquals(0.75f, (defs[0][1].appearance as KeyDef.Appearance.Text).percentWidth, 0.001f)
        assertEquals(1f, (defs[1][0].appearance as KeyDef.Appearance.Text).percentWidth, 0.001f)
    }

    @Test fun narrowDeclaredWidthsAreNotClampedOrReNormalized() {
        val model = LayoutModel(
            layoutId = "narrow",
            name = "Narrow",
            rows = listOf(
                listOf(key("a", "a", 0.15), key("b", "b", 0.70), key("c", "c", 0.15)),
                listOf(key("left", "L", 0.03), key("wide", "W", 0.94), key("right", "R", 0.03)),
            ),
        )
        val rows = LayoutKeyDefBuilder.toKeyDefs(model)
        assertEquals(0.15f, rows[0][0].appearance.percentWidth, 0.001f)
        assertEquals(0.70f, rows[0][1].appearance.percentWidth, 0.001f)
        assertEquals(0.15f, rows[0][2].appearance.percentWidth, 0.001f)
        assertEquals(0.03f, rows[1][0].appearance.percentWidth, 0.001f)
        assertEquals(0.94f, rows[1][1].appearance.percentWidth, 0.001f)
        assertEquals(0.03f, rows[1][2].appearance.percentWidth, 0.001f)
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

    @Test fun spaceKeyGetsCursorDrag() {
        // C20：自创布局里点按为空格的键同样挂滑行移光标。
        val defs = LayoutKeyDefBuilder.toKeyDefs(model())
        val space = defs[1][0]
        assertTrue(space.behaviors.any { it is KeyDef.Behavior.SwipeMoveCursor })
        // 非空格键不挂。
        assertTrue(defs[0].none { def -> def.behaviors.any { it is KeyDef.Behavior.SwipeMoveCursor } })
    }

    @Test fun backspaceTapWithoutExplicitRepeat_repeatsBackspace() {
        // 退格长按重复删除：未显式配 repeat 的退格点按键缺省挂 Repeat，
        // 与出厂退格键同款；显式 repeat 优先（见 mapsTapSwipeLongPressRepeat）。
        val defs = LayoutKeyDefBuilder.toKeyDefs(model())
        val backspace = defs[0][1]
        val repeat = backspace.behaviors.filterIsInstance<KeyDef.Behavior.Repeat>().single()
        assertEquals(KeyboardAction.BackspaceAction, repeat.action)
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

    // ---- 以下移植自 F06 分支的覆盖（合入时构建器以 F10 的 toKeyDefs 为准，
    // 旧 build()/issues 口径按新语义改写；不重归一那条与主线行为冲突，已丢弃） ----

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

    @Test fun logicalIds() {
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(listOf(key("k1", "q", 1.0))),
        )
        val def = LayoutKeyDefBuilder.toKeyDefs(model)[0][0]
        assertEquals("layout-b:K-k1", def.id)
        assertEquals("q", (def.appearance as KeyDef.Appearance.Text).displayText)
    }

    @Test fun mapsTapSwipeLongPressRepeat() {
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
        val def = LayoutKeyDefBuilder.toKeyDefs(model)[0][0]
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

    @Test fun textTap_isKeySequence() {
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(listOf(key("k1", "a", 1.0))),
        )
        val def = LayoutKeyDefBuilder.toKeyDefs(model)[0][0]
        val press = def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.KeySequenceAction("a"), press.action)
    }

    @Test fun missingTap_fallsBackToTextKey() {
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(listOf(key("k1", "q", 1.0, tap = null))),
        )
        val def = LayoutKeyDefBuilder.toKeyDefs(model)[0][0]
        val press = def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.KeySequenceAction("q"), press.action)
    }

    @Test fun longPressMany_combined() {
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
        val def = LayoutKeyDefBuilder.toKeyDefs(model)[0][0]
        val long = def.behaviors.filterIsInstance<KeyDef.Behavior.LongPress>().single()
        assertEquals(
            KeyboardAction.CombineAction(
                listOf(
                    KeyboardAction.KeySequenceAction("1"),
                    KeyboardAction.KeySequenceAction("2"),
                ),
            ),
            long.action,
        )
    }

    @Test fun preeditAndUppercased() {
        val k = key("k1", "q", 1.0).copy(
            preeditTap = SkinAction.Text("Q"),
            uppercasedTap = SkinAction.Text("Q"),
        )
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(listOf(k)),
        )
        val def = LayoutKeyDefBuilder.toKeyDefs(model)[0][0]
        val press = def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.KeySequenceAction("Q"), press.preeditAction)
        assertEquals(KeyboardAction.KeySequenceAction("Q"), press.uppercasedAction)
        assertNotNull(press.action)
    }

    @Test fun spanFields_passThrough() {
        val k = key("k1", " tall ", 0.2).copy(rowSpan = 3, alignSpanEnd = true, spanCol = 2, spanColEnd = 3)
        val model = LayoutModel(
            layoutId = "layout-b",
            name = "构建",
            rows = listOf(listOf(k)),
        )
        val appearance = LayoutKeyDefBuilder.toKeyDefs(model)[0][0].appearance as KeyDef.Appearance.Text
        assertEquals(3, appearance.rowSpan)
        assertTrue(appearance.alignSpanEnd)
        assertEquals(2, appearance.spanCol)
        assertEquals(3, appearance.spanColEnd)
    }

    // ---- aux_bar 左侧栏（14 键）：占位键进首行＋侧栏项直提 ----

    private fun auxBarModel() = LayoutModel(
        layoutId = "demo",
        name = "Demo",
        rows = listOf(
            listOf(key("k1", "q", 1.0)),
            listOf(key("k2", "a", 1.0)),
        ),
        auxBar = AuxBar(
            position = "left",
            sizePercent = 12.0,
            keys = AuxBar.defaultKeys(),
        ),
    )

    @Test fun auxBar_addsLeftSidePanelPlaceholder() {
        val defs = LayoutKeyDefBuilder.toKeyDefs(auxBarModel())
        assertEquals(2, defs.size)
        assertEquals(2, defs[0].size)
        val panel = defs[0][0]
        assertEquals("demo:K-auxBar", panel.id)
        val appearance = panel.appearance as KeyDef.Appearance.SidePannel
        assertEquals(0.12f, appearance.percentWidth, 0.001f)
        assertEquals(2, appearance.rowSpan)
        assertTrue(panel.behaviors.isEmpty())
        // 主行键不受影响（仍在占位键之后）。
        assertEquals("demo:K-k1", defs[0][1].id)
        assertEquals(1, defs[1].size)
    }

    @Test fun auxBar_sidePanelDefs_commitSymbols() {
        val defs = LayoutKeyDefBuilder.toSidePanelDefs(auxBarModel())
        assertEquals(
            listOf("，", "。", "？", "！", "、", "：", "；"),
            defs.map { (it.appearance as KeyDef.Appearance.Text).displayText },
        )
        for (def in defs) {
            val press = def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
            val label = (def.appearance as KeyDef.Appearance.Text).displayText
            assertEquals(KeyboardAction.CommitAction(label), press.action)
        }
    }

    @Test fun auxBar_sidePanelDefs_nonTextTap_mapsRuntimeAndSkipsUnmappable() {
        val bar = AuxBar(
            position = "left",
            sizePercent = 12.0,
            keys = listOf(
                key("a0", "⌫", 0.1, tap = SkinAction.Command(WhitelistAction.DELETE)),
                key("a1", "?", 0.1, tap = SkinAction.SequencePlaceholder),
            ),
        )
        val model = LayoutModel(
            layoutId = "demo",
            name = "Demo",
            rows = listOf(listOf(key("k1", "q", 1.0))),
            auxBar = bar,
        )
        val defs = LayoutKeyDefBuilder.toSidePanelDefs(model)
        assertEquals(1, defs.size)
        val press = defs[0].behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.BackspaceAction, press.action)
    }

    @Test fun noAuxBar_noPlaceholderAndNoPanelDefs() {
        val defs = LayoutKeyDefBuilder.toKeyDefs(model())
        assertTrue(defs.flatten().none { it.appearance is KeyDef.Appearance.SidePannel })
        assertTrue(LayoutKeyDefBuilder.toSidePanelDefs(model()).isEmpty())
    }

    // E1：FMT-m23③ —— repeat 在位但映射失败时回落默认 Repeat（旧代码既无显式
    // Repeat 又丢了默认 Repeat）。映射失败用 COMMIT_DIRECT（无 value，
    // toRuntime 的 requireNotNull 抛错 → toRuntimeOrNull 为 null）触发。
    @Test fun buildKey_repeatUnmappable_fallsBackToDefaultRepeat() {
        val badRepeat = key(
            "bk", "⌫", 0.1,
            tap = SkinAction.Command(WhitelistAction.DELETE),
            repeat = SkinAction.Command(WhitelistAction.COMMIT_DIRECT),
        )
        val layout = LayoutModel(
            layoutId = "demo",
            name = "Demo",
            rows = listOf(listOf(badRepeat)),
        )
        val def = LayoutKeyDefBuilder.toKeyDefs(layout)[0][0]
        val repeats = def.behaviors.filterIsInstance<KeyDef.Behavior.Repeat>()
        assertEquals(1, repeats.size)
        assertTrue(repeats[0].action is KeyboardAction.BackspaceAction)
    }
}
