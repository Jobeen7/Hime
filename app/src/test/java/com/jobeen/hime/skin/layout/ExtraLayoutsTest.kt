// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.layout

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C21 附加布局预设：键表与源实现（v0.2.0 BuiltinLayouts.kt）
 * 逐套对齐；预设经 LayoutKeyDefBuilder 可建键盘（行宽归一、
 * 动作映射、控制行接线）。
 */
class ExtraLayoutsTest {

    private fun press(defs: List<List<KeyDef>>, row: Int, col: Int): KeyboardAction =
        defs[row][col].behaviors.filterIsInstance<KeyDef.Behavior.Press>().single().action

    private fun labels(model: LayoutModel, row: Int): String =
        model.rows[row].joinToString("") { it.label }

    private fun taps(model: LayoutModel, row: Int): List<SkinAction?> =
        model.rows[row].map { it.tap }

    @Test fun presetsRegistered() {
        assertEquals(
            listOf("zhuyin41", "cangjie26", "romaji26", "kana12"),
            ExtraLayouts.all.map { it.layoutId },
        )
        assertEquals(
            listOf("注音 41 键", "仓颉 26 键", "罗马字 26 键", "假名 12 键"),
            ExtraLayouts.all.map { it.name },
        )
        assertEquals("注音 41 键", ExtraLayouts.byId("zhuyin41")?.name)
        assertNull(ExtraLayouts.byId("no-such-layout"))
    }

    @Test fun zhuyin41KeyTable() {
        val model = ExtraLayouts.zhuyin41
        assertEquals(listOf(11, 10, 10, 11, 5), model.rows.map { it.size })
        assertEquals(47, model.keyCount)
        assertEquals("ㄅㄉˇˋㄓˊ˙ㄚㄞㄢㄦ", labels(model, 0))
        assertEquals("ㄆㄊㄍㄐㄔㄗㄧㄛㄟㄣ", labels(model, 1))
        assertEquals("ㄇㄋㄎㄑㄕㄘㄨㄜㄠㄤ", labels(model, 2))
        assertEquals("ㄈㄌㄏㄒㄖㄙㄩㄝㄡㄥ⌫", labels(model, 3))
        // 键帽与发送码一一配对（行 1：11 帽对 11 码）。
        assertEquals(
            "1234567890-".map { SkinAction.Text(it.toString()) },
            taps(model, 0),
        )
        assertEquals(
            "qwertyuiop".map { SkinAction.Text(it.toString()) },
            taps(model, 1),
        )
        assertEquals(
            "asdfghjkl;".map { SkinAction.Text(it.toString()) },
            taps(model, 2),
        )
        assertEquals(
            "zxcvbnm,./".map { SkinAction.Text(it.toString()) },
            taps(model, 3).take(10),
        )
        assertEquals(
            SkinAction.Command(WhitelistAction.DELETE),
            model.rows[3][10].tap,
        )
    }

    @Test fun cangjie26KeyTable() {
        val model = ExtraLayouts.cangjie26
        assertEquals(listOf(10, 9, 7, 5), model.rows.map { it.size })
        assertEquals(31, model.keyCount)
        assertEquals("手田水口廿卜山戈人心", labels(model, 0))
        assertEquals("日尸木火土竹十大中", labels(model, 1))
        assertEquals("重難金女月弓一", labels(model, 2))
        // 字根帽 + 大写字母角标，点按喂小写字母码。
        assertEquals("QWERTYUIOP", model.rows[0].joinToString("") { it.secondaryLabel ?: "" })
        assertEquals("ASDFGHJKL", model.rows[1].joinToString("") { it.secondaryLabel ?: "" })
        assertEquals("ZXCVBNM", model.rows[2].joinToString("") { it.secondaryLabel ?: "" })
        assertEquals(
            "qwertyuiop".map { SkinAction.Text(it.toString()) },
            taps(model, 0),
        )
        assertEquals(
            "zxcvbnm".map { SkinAction.Text(it.toString()) },
            taps(model, 2),
        )
    }

    @Test fun romaji26KeyTable() {
        val model = ExtraLayouts.romaji26
        assertEquals(listOf(10, 10, 7, 5), model.rows.map { it.size })
        assertEquals(32, model.keyCount)
        assertEquals("qwertyuiop", labels(model, 0))
        assertEquals("asdfghjklー", labels(model, 1))
        assertEquals("zxcvbnm", labels(model, 2))
        // ー 键喂 `-` 码（长音走方案自身的标点处理），不是字面提交。
        assertEquals(SkinAction.Text("-"), model.rows[1][9].tap)
        assertEquals(
            "asdfghjkl".map { SkinAction.Text(it.toString()) },
            taps(model, 1).take(9),
        )
    }

    @Test fun kana12KeyTable() {
        val model = ExtraLayouts.kana12
        assertEquals(listOf(3, 3, 3, 3, 7), model.rows.map { it.size })
        assertEquals(19, model.keyCount)
        assertEquals("あかさ", labels(model, 0))
        assertEquals("たなは", labels(model, 1))
        assertEquals("まやら", labels(model, 2))
        assertEquals("小゛゜わ、。?!", labels(model, 3))
        assertEquals("←記号あ/A🌐⌫空格⏎", labels(model, 4))
        // 行键字面提交该假名（无假名引擎的布局-only 口径）。
        assertEquals(
            SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "か"),
            model.rows[0][1].tap,
        )
        // 小゛゜：点按浊点、长按半浊点（完整前字变音需假名引擎）。
        assertEquals(
            SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "゛"),
            model.rows[3][0].tap,
        )
        assertEquals(
            listOf(SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "゜")),
            model.rows[3][0].longPress,
        )
        // 、。?!：点按顿号，长按出句号／问号／叹号。
        assertEquals(
            SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "、"),
            model.rows[3][2].tap,
        )
        assertEquals(
            listOf("。", "？", "！").map {
                SkinAction.Command(WhitelistAction.COMMIT_DIRECT, it)
            },
            model.rows[3][2].longPress,
        )
    }

    @Test fun controlsRowWiring() {
        // 注音／仓颉／罗马字的控制行：布局键开切换板；
        // 假名第 5 行并入侧栏，首键为 ← 而非布局键，另行断言。
        for (model in ExtraLayouts.all) {
            if (model.layoutId == ExtraLayouts.KANA12_ID) continue
            val controls = model.rows.last()
            assertEquals("布局", controls[0].label)
            assertEquals(
                SkinAction.Command(WhitelistAction.SWITCH_LAYOUT, "layoutSwitch"),
                controls[0].tap,
            )
        }
        val defs = LayoutKeyDefBuilder.toKeyDefs(ExtraLayouts.zhuyin41)
        assertEquals(
            KeyboardAction.LayoutSwitchAction("layoutSwitch"),
            press(defs, 4, 0),
        )
        assertEquals(KeyboardAction.SpaceAction, press(defs, 4, 2))
        assertEquals(KeyboardAction.BackspaceAction, press(defs, 4, 3))
        assertEquals(KeyboardAction.ReturnAction(), press(defs, 4, 4))
        assertEquals(
            KeyDef.Appearance.Variant.Accent,
            defs[4][4].appearance.variant,
        )
        // 假名控制行：← 移光标、記号开符号板、🌐 切系统输入法。
        val kanaDefs = LayoutKeyDefBuilder.toKeyDefs(ExtraLayouts.kana12)
        assertEquals(KeyboardAction.CursorMoveAction(-1), press(kanaDefs, 4, 0))
        assertEquals(
            KeyboardAction.LayoutSwitchAction("Symbol"),
            press(kanaDefs, 4, 1),
        )
        assertEquals(KeyboardAction.LangSwitchAction, press(kanaDefs, 4, 3))
        assertEquals(KeyboardAction.SpaceAction, press(kanaDefs, 4, 5))
        assertEquals(KeyboardAction.ReturnAction(), press(kanaDefs, 4, 6))
        // 假名行键字面提交。
        assertEquals(
            KeyboardAction.LiteralCommitAction("あ"),
            press(kanaDefs, 0, 0),
        )
    }

    @Test fun presetsBuildToKeyDefs() {
        for (model in ExtraLayouts.all) {
            // 全部键有动作、stableId 行内唯一、标签非空。
            assertTrue(model.rows.all { row -> row.all { it.tap != null } })
            assertTrue(model.rows.all { row -> row.all { it.label.isNotEmpty() } })
            val ids = model.rows.flatten().map { it.stableId }
            assertEquals(ids.size, ids.toSet().size)
            // 建键盘：行／键数不变、每行宽度归一到 1.0、每键有且仅有一个点按动作。
            val defs = LayoutKeyDefBuilder.toKeyDefs(model)
            assertEquals(model.rows.size, defs.size)
            assertEquals(model.rows.map { it.size }, defs.map { it.size })
            for (row in defs) {
                val sum = row.sumOf { it.appearance.percentWidth.toDouble() }
                assertEquals(1.0, sum, 0.001)
                for (def in row) {
                    assertEquals(
                        1,
                        def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().size,
                    )
                }
            }
        }
    }
}
