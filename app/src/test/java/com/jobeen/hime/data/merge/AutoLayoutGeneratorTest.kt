// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.skin.layout.CompactLayoutGenerator
import com.jobeen.hime.skin.layout.LayoutEditorValidator
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F05 自动键位生成：26 键行/键数、折叠判定、笔画板、键盘构建链。 */
class AutoLayoutGeneratorTest {

    private val wanxiang = SchemaKeyProfile(
        SchemaKeyProfile.Kind.SYLLABIC,
        ('a'..'z').map { it.toString() },
    )

    private fun letterLabels(model: LayoutModel): List<String> =
        model.rows.flatten().map { it.label }

    @Test fun wanxiangKeys26MatchesBuiltinBoard() {
        val model = AutoLayoutGenerator.keys26("wanxiang_lite", "万象拼音", wanxiang)
        assertEquals("auto.wanxiang_lite.keys26", model.layoutId)
        assertTrue(AutoLayoutGenerator.isGeneratedId(model.layoutId))
        // 内置 26 键板：10/9/7 字母行 + 5 键底行，共 4 行 31 键。
        assertEquals(listOf(10, 9, 7, 5), model.rows.map { it.size })
        assertEquals("qwertyuiop", model.rows[0].joinToString("") { it.label })
        assertEquals("asdfghjkl", model.rows[1].joinToString("") { it.label })
        assertEquals("zxcvbnm", model.rows[2].joinToString("") { it.label })
        assertEquals(listOf("布局", "🌐", "空格", "⌫", "⏎"), model.rows[3].map { it.label })
        // 首行角标数字 q→1 … p→0。
        assertEquals("1234567890", model.rows[0].joinToString("") { it.secondaryLabel ?: "" })
        // 字母键点按进组字。
        assertEquals(SkinAction.Text("q"), model.rows[0][0].tap)
        assertEquals(SkinAction.Text("m"), model.rows[2][6].tap)
        // 布局校验通过（行和为 1.0、tap 非空、stableId 唯一）。
        assertTrue(LayoutEditorValidator.validate(model).isEmpty())
    }

    @Test fun keys26AddsMissingCodes() {
        // 画像多出数字 1/2 与符号 ?/!：数字另起顶行，?/! 补进第二行。
        val profile = SchemaKeyProfile(
            SchemaKeyProfile.Kind.SYLLABIC,
            ('a'..'z').map { it.toString() } + listOf("1", "2", "?", "!"),
        )
        val model = AutoLayoutGenerator.keys26("wanxiang_lite", "万象拼音", profile)
        assertEquals(5, model.rows.size)
        assertEquals(listOf("1", "2"), model.rows[0].map { it.label })
        assertEquals(11, model.rows[2].size)
        assertEquals(listOf("?", "!"), model.rows[2].takeLast(2).map { it.label })
        assertEquals("asdfghjkl", model.rows[2].take(9).joinToString("") { it.label })
        assertTrue(LayoutEditorValidator.validate(model).isEmpty())
    }

    @Test fun keys26MissingSymbolsWithoutDigitsJoinFirstRow() {
        val profile = SchemaKeyProfile(
            SchemaKeyProfile.Kind.SYLLABIC,
            ('a'..'z').map { it.toString() } + listOf("?", "!", "@"),
        )
        val model = AutoLayoutGenerator.keys26("wanxiang_lite", "万象拼音", profile)
        assertEquals(4, model.rows.size)
        assertEquals(11, model.rows[1].size)
        assertEquals(listOf("?", "!"), model.rows[1].takeLast(2).map { it.label })
        assertEquals(listOf("@"), model.rows[0].takeLast(1).map { it.label })
        assertTrue(LayoutEditorValidator.validate(model).isEmpty())
    }

    @Test fun syllabicFoldsTo9_14_18() {
        assertEquals(listOf(9, 14, 18), AutoLayoutGenerator.foldableKeyCounts(wanxiang))
        for (keyCount in listOf(9, 14, 18)) {
            val model = AutoLayoutGenerator.folded("wanxiang_lite", "万象拼音", keyCount, wanxiang)
            assertNotNull("folded $keyCount", model)
            model!!
            assertEquals("auto.wanxiang_lite.folded$keyCount", model.layoutId)
            assertTrue(AutoLayoutGenerator.isGeneratedId(model.layoutId))
            assertTrue(LayoutEditorValidator.validate(model).isEmpty())
        }
        // 9 键：标点键 + 8 组数字字母键（3 行）+ 底行。
        val nine = AutoLayoutGenerator.folded("wanxiang_lite", "万象拼音", 9, wanxiang)!!
        assertEquals(listOf(3, 3, 3, 5), nine.rows.map { it.size })
        assertEquals("，。？", nine.rows[0][0].label)
        assertEquals("ABC", nine.rows[0][1].label)
        assertEquals("WXYZ", nine.rows[2][2].label)
        assertEquals(SkinAction.Text("2"), nine.rows[0][1].tap)
        // 14/18 键：分组与引擎侧消歧分组一致（布局与引擎消歧码对得上）。
        val fourteen = AutoLayoutGenerator.folded("wanxiang_lite", "万象拼音", 14, wanxiang)!!
        val groups14 = CompactLayoutGenerator.groupingFor(14)!!.groups.map { it.letters }
        assertEquals(groups14, fourteen.rows.take(3).flatten().map { it.label })
        val eighteen = AutoLayoutGenerator.folded("wanxiang_lite", "万象拼音", 18, wanxiang)!!
        val groups18 = CompactLayoutGenerator.groupingFor(18)!!.groups.map { it.letters }
        assertEquals(groups18, eighteen.rows.take(3).flatten().map { it.label })
        // 合并键点按发首字母、长按发次字母。
        val qw = fourteen.rows[0][0]
        assertEquals("qw", qw.label)
        assertEquals(SkinAction.Text("q"), qw.tap)
        assertEquals(listOf(SkinAction.Text("w")), qw.longPress)
    }

    @Test fun nonSyllabicDoesNotFold() {
        val shape = SchemaKeyProfile(
            SchemaKeyProfile.Kind.SHAPE_CODE,
            ('a'..'z').map { it.toString() },
        )
        assertTrue(AutoLayoutGenerator.foldableKeyCounts(shape).isEmpty())
        for (keyCount in listOf(9, 14, 18)) {
            assertNull(AutoLayoutGenerator.folded("wubi", "五笔", keyCount, shape))
        }
        val strokes = SchemaKeyProfile(
            SchemaKeyProfile.Kind.STROKES,
            listOf("h", "s", "p", "n", "z"),
            listOf(SchemaKeyProfile.Stroke("h", "一")),
        )
        assertNull(AutoLayoutGenerator.folded("stroke", "笔画", 9, strokes))
        val unknown = SchemaKeyProfile(SchemaKeyProfile.Kind.UNKNOWN)
        assertNull(AutoLayoutGenerator.folded("zhuyin", "注音", 14, unknown))
        assertNull(AutoLayoutGenerator.folded("wanxiang_lite", "万象拼音", 10, wanxiang))
    }

    @Test fun strokesBoard() {
        val profile = AutoLayoutGenerator.profileForPreset("bihu")!!
        assertEquals(SchemaKeyProfile.Kind.STROKES, profile.kind)
        assertEquals(5, profile.strokes.size)
        val model = AutoLayoutGenerator.strokes("stroke", "笔画", profile)!!
        assertEquals("auto.stroke.strokes", model.layoutId)
        // 前三笔画 / 其余两画 + 退格 / 底行。
        assertEquals(listOf(3, 3, 5), model.rows.map { it.size })
        assertEquals(listOf("一", "丨", "丿"), model.rows[0].map { it.label })
        assertEquals(listOf("丶", "乙", "⌫"), model.rows[1].map { it.label })
        assertEquals(SkinAction.Text("h"), model.rows[0][0].tap)
        assertEquals(
            SkinAction.Command(WhitelistAction.DELETE),
            model.rows[1][2].tap,
        )
        assertTrue(LayoutEditorValidator.validate(model).isEmpty())
        // 非笔画型不造笔画板。
        assertNull(AutoLayoutGenerator.strokes("wanxiang_lite", "万象拼音", wanxiang))
    }

    @Test fun presetProfiles() {
        val wanxiangProfile = AutoLayoutGenerator.profileForPreset("wanxiang")!!
        assertEquals(SchemaKeyProfile.Kind.SYLLABIC, wanxiangProfile.kind)
        assertTrue(wanxiangProfile.allowsFolding)
        assertEquals(('a'..'z').map { it.toString() }, wanxiangProfile.codes)
        assertEquals("wanxiang_lite", AutoLayoutGenerator.schemaIdForPreset("wanxiang"))
        val wubi = AutoLayoutGenerator.profileForPreset("wubi")!!
        assertEquals(SchemaKeyProfile.Kind.SHAPE_CODE, wubi.kind)
        assertFalse(wubi.allowsFolding)
        val zhuyin = AutoLayoutGenerator.profileForPreset("zhuyin")!!
        assertEquals(SchemaKeyProfile.Kind.UNKNOWN, zhuyin.kind)
        assertFalse(zhuyin.allowsFolding)
        assertNull(AutoLayoutGenerator.profileForPreset("no-such-preset"))
        assertNull(AutoLayoutGenerator.schemaIdForPreset("no-such-preset"))
    }

    @Test fun generatedLayoutsBuildIntoKeyboardKeys() {
        // 生成布局经 F10 快照的唯一键盘接线进键盘：行/键无丢失、点按动作齐全。
        val models = listOf(
            AutoLayoutGenerator.keys26("wanxiang_lite", "万象拼音", wanxiang),
            AutoLayoutGenerator.folded("wanxiang_lite", "万象拼音", 9, wanxiang)!!,
            AutoLayoutGenerator.folded("wanxiang_lite", "万象拼音", 14, wanxiang)!!,
            AutoLayoutGenerator.folded("wanxiang_lite", "万象拼音", 18, wanxiang)!!,
            AutoLayoutGenerator.strokes("stroke", "笔画", AutoLayoutGenerator.profileForPreset("bihu")!!)!!,
        )
        for (model in models) {
            val keyDefs = LayoutKeyDefBuilder.toKeyDefs(model)
            assertEquals(model.rows.size, keyDefs.size)
            assertEquals(model.rows.map { it.size }, keyDefs.map { it.size })
            for (row in keyDefs) {
                for (key in row) {
                    assertTrue(key.behaviors.any { it is com.jobeen.hime.input.keyboard.key.KeyDef.Behavior.Press })
                }
            }
        }
    }

    @Test fun mergeWiringEntryPoints() {
        val keys26 = MergeWiring.autoLayoutKeys26("wanxiang")
        assertNotNull(keys26)
        assertEquals("auto.wanxiang_lite.keys26", keys26!!.layoutId)
        assertEquals(4, keys26.rows.size)
        assertNotNull(MergeWiring.autoLayoutFolded("wanxiang", 14))
        assertNull(MergeWiring.autoLayoutFolded("wubi", 14))
        assertNull(MergeWiring.autoLayoutFolded("wanxiang", 10))
        assertNotNull(MergeWiring.autoLayoutStrokes("bihu"))
        assertNull(MergeWiring.autoLayoutStrokes("wanxiang"))
        assertNull(MergeWiring.autoLayoutKeys26("no-such-preset"))
        assertEquals(26, letterLabels(keys26).count { it.length == 1 && it[0] in 'a'..'z' })
    }

    @Test fun idHelpers() {
        assertEquals("auto.x.keys26", AutoLayoutGenerator.keys26Id("x"))
        assertEquals("auto.x.strokes", AutoLayoutGenerator.strokesId("x"))
        assertEquals("auto.x.folded14", AutoLayoutGenerator.foldedId("x", 14))
        assertTrue(AutoLayoutGenerator.isGeneratedId("auto.x.keys26"))
        assertFalse(AutoLayoutGenerator.isGeneratedId("qwerty26"))
    }

    @Test fun generatedIdsForPreset_listsFiveIdsWithoutBuildingModels() {
        // S19：列表行“已添加”计数只按 id 算，不调 optionsFor、不建 LayoutModel。
        assertEquals(
            listOf(
                "auto.wanxiang_lite.keys26",
                "auto.wanxiang_lite.strokes",
                "auto.wanxiang_lite.folded9",
                "auto.wanxiang_lite.folded14",
                "auto.wanxiang_lite.folded18",
            ),
            AutoLayoutGenerator.generatedIdsForPreset("wanxiang"),
        )
        assertEquals(
            emptyList<String>(),
            AutoLayoutGenerator.generatedIdsForPreset("no-such-preset"),
        )
    }
}
