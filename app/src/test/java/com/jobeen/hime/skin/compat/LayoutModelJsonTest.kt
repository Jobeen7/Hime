// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import com.jobeen.hime.R
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutModelJsonTest {

    private fun key(
        stableId: String,
        label: String,
        width: Double,
        tap: SkinAction? = SkinAction.Text(label),
        swipeUp: SkinAction? = null,
        longPress: List<SkinAction>? = null,
    ) = LayoutKeyModel(
        stableId = stableId,
        label = label,
        widthWeight = width,
        rowSpan = 1,
        alignSpanEnd = false,
        tap = tap,
        swipeUp = swipeUp,
        swipeDown = null,
        longPress = longPress,
    )

    private fun sampleModel() = LayoutModel(
        layoutId = "layout-abc",
        name = "测试布局",
        rows = listOf(
            listOf(
                key("k1", "q", 0.1, swipeUp = SkinAction.Command(WhitelistAction.DELETE)),
                key("k2", "w", 0.1, longPress = listOf(SkinAction.Text("1"))),
                key("k3", "⌫", 0.15, tap = SkinAction.Command(WhitelistAction.DELETE)),
            ),
            listOf(
                key("k4", "空格", 0.6, tap = SkinAction.Command(WhitelistAction.SPACE)),
                key("k5", "回车", 0.4, tap = SkinAction.Command(WhitelistAction.ENTER)),
            ),
        ),
        heightPercent = 40.0,
        heightPercentLandscape = 60.0,
        heightPercentTablet = 45.0,
        heightPercentTabletLandscape = 65.0,
        rowHeightWeights = listOf(0.25, 0.75),
    )

    @Test fun roundTrip_preservesLabelWidthActions() {
        val model = sampleModel()
        val text = LayoutModelJson.encode(model)
        val decoded = LayoutModelJson.decode(text, "layout-abc")
        assertNotNull(decoded)
        val back = decoded!!.model
        assertEquals(model.layoutId, back.layoutId)
        assertEquals(model.name, back.name)
        assertEquals(model.heightPercent, back.heightPercent)
        assertEquals(model.heightPercentLandscape, back.heightPercentLandscape)
        assertEquals(model.heightPercentTablet, back.heightPercentTablet)
        assertEquals(model.heightPercentTabletLandscape, back.heightPercentTabletLandscape)
        assertEquals(model.rowHeightWeights, back.rowHeightWeights)
        assertEquals(2, back.rows.size)
        assertEquals(3, back.rows[0].size)
        assertEquals(2, back.rows[1].size)
        val q = back.rows[0][0]
        assertEquals("k1", q.stableId)
        assertEquals("q", q.label)
        assertEquals(0.1, q.widthWeight, 1e-9)
        assertEquals(SkinAction.Text("q"), q.tap)
        assertEquals(SkinAction.Command(WhitelistAction.DELETE), q.swipeUp)
        val w = back.rows[0][1]
        assertEquals(listOf(SkinAction.Text("1")), w.longPress)
        val backspace = back.rows[0][2]
        assertEquals(SkinAction.Command(WhitelistAction.DELETE), backspace.tap)
        assertEquals(SkinAction.Command(WhitelistAction.SPACE), back.rows[1][0].tap)
        assertTrue(decoded.issues.isEmpty())
    }

    @Test fun rowHeightWeights_areNormalizedAndMisalignedValuesFallBack() {
        val valid = """{"name":"加权行","rowHeightWeights":[1,3],"rows":[{"keys":[{"stableId":"a","label":"a","width":1,"tap":{"kind":"text","value":"a"}}]},{"keys":[{"stableId":"b","label":"b","width":1,"tap":{"kind":"text","value":"b"}}]}]}"""
        val decoded = LayoutModelJson.decode(valid, "row-heights")!!
        assertEquals(listOf(0.25, 0.75), decoded.model.rowHeightWeights)
        val encoded = LayoutModelJson.encode(decoded.model)
        assertTrue(encoded.contains("\"rowHeightWeights\""))
        assertEquals(listOf(0.25, 0.75), LayoutModelJson.decode(encoded, "row-heights")!!.model.rowHeightWeights)

        val badCount = valid.replace("[1,3]", "[1]")
        assertNull(LayoutModelJson.decode(badCount, "row-heights")!!.model.rowHeightWeights)
        val badValue = valid.replace("[1,3]", "[1,0]")
        assertNull(LayoutModelJson.decode(badValue, "row-heights")!!.model.rowHeightWeights)
    }

    @Test fun heightTiers_outOfRange_ignoredWithIssue() {
        val text = """{"name":"越界分档","heightPercent":40,
            "heightPercentLandscape":250,"heightPercentTablet":10,"heightPercentTabletLandscape":201,
            "rows":[{"keys":[{"stableId":"k1","label":"q","width":1.0,"tap":{"kind":"text","value":"q"}}]}]}"""
        val decoded = LayoutModelJson.decode(text, "layout-range")
        assertNotNull(decoded)
        val model = decoded!!.model
        assertEquals(40.0, model.heightPercent!!, 1e-9)
        assertNull(model.heightPercentLandscape)
        assertNull(model.heightPercentTablet)
        assertNull(model.heightPercentTabletLandscape)
        assertEquals(3, decoded.issues.size)
        assertTrue(decoded.issues.any {
            it.template == R.string.layout_issue_height_percent_landscape && it.args == listOf(250.0)
        })
        assertTrue(decoded.issues.any {
            it.template == R.string.layout_issue_height_percent_tablet && it.args == listOf(10.0)
        })
        assertTrue(decoded.issues.any {
            it.template == R.string.layout_issue_height_percent_tablet_landscape && it.args == listOf(201.0)
        })
        // 编码不复活已丢弃的越界值：再解一次仍为空。
        val again = LayoutModelJson.decode(LayoutModelJson.encode(model), "layout-range")
        assertNotNull(again)
        assertNull(again!!.model.heightPercentLandscape)
        assertNull(again.model.heightPercentTablet)
        assertNull(again.model.heightPercentTabletLandscape)
    }

    @Test fun legacyFile_labelTextWidth_readsWithTextTap() {
        val legacy = """{"name":"旧布局","rows":[
            {"keys":[{"label":"q","text":"q","width":1},{"label":"w","text":"w","width":1}]},
            {"keys":[{"label":"a","width":2}]}
        ]}"""
        val decoded = LayoutModelJson.decode(legacy, "layout-old")
        assertNotNull(decoded)
        val model = decoded!!.model
        assertEquals("旧布局", model.name)
        assertEquals(2, model.rows.size)
        // 旧权重 1/1 与 2：按行归一成占比。
        assertEquals(0.5, model.rows[0][0].widthWeight, 1e-9)
        assertEquals(0.5, model.rows[0][1].widthWeight, 1e-9)
        assertEquals(1.0, model.rows[1][0].widthWeight, 1e-9)
        assertEquals(SkinAction.Text("q"), model.rows[0][0].tap)
        assertEquals(SkinAction.Text("a"), model.rows[1][0].tap)
        assertTrue(model.rows.flatten().all { it.stableId.isNotBlank() })
        assertTrue(decoded.issues.isNotEmpty())
    }

    @Test fun unknownNodes_surviveRoundTrip() {
        val withUnknown = """{"name":"带未知字段","vendorNote":"keep-me","rows":[
            {"keys":[{"stableId":"k1","label":"q","width":1.0,"tap":{"kind":"text","value":"q"},"mystery":42}]}
        ]}"""
        val decoded = LayoutModelJson.decode(withUnknown, "layout-u")
        assertNotNull(decoded)
        val text = LayoutModelJson.encode(decoded!!.model, decoded.sourceTree)
        assertTrue(text.contains("keep-me"))
        assertTrue(text.contains("mystery"))
        val again = LayoutModelJson.decode(text, "layout-u")
        assertNotNull(again)
        assertEquals("q", again!!.model.rows[0][0].label)
    }

    @Test fun badAction_fallsBackToTextWithIssue() {
        val text = """{"name":"坏动作","rows":[
            {"keys":[{"stableId":"k1","label":"q","width":1.0,"tap":{"kind":"command","action":"no_such_action"}}]}
        ]}"""
        val decoded = LayoutModelJson.decode(text, "layout-bad")
        assertNotNull(decoded)
        assertEquals(SkinAction.Text("q"), decoded!!.model.rows[0][0].tap)
        assertTrue(decoded.issues.any {
            it.template == R.string.layout_issue_action_unparsable && it.args.contains("tap")
        })
    }

    @Test fun invalidJson_returnsNull() {
        assertNull(LayoutModelJson.decode("not json", "layout-x"))
        assertNull(LayoutModelJson.decode("", "layout-x"))
        assertNull(LayoutModelJson.decode("""{"name":"无行"}""", "layout-x"))
        assertNull(LayoutModelJson.decode("""{"name":"空行","rows":[]}""", "layout-x"))
    }

    @Test fun actionJson_roundTrip_allKinds() {
        val actions: List<SkinAction> = listOf(
            SkinAction.Text("你好"),
            SkinAction.Command(WhitelistAction.DELETE),
            SkinAction.Command(WhitelistAction.SWITCH_LAYOUT, "custom:layout-1"),
            SkinAction.RimeOption("ascii_mode"),
            SkinAction.Snippet("{{date:yyyy-MM-dd}}"),
            SkinAction.KeyboardType("Qwerty"),
            SkinAction.Delay(120),
            SkinAction.Combine(listOf(SkinAction.Text("a"), SkinAction.Command(WhitelistAction.SPACE))),
            SkinAction.SendKeyEvent(61, ctrl = true),
            SkinAction.SendKeys(
                listOf(
                    com.jobeen.hime.input.keyboard.key.KeyboardAction.SendKeyCombo(
                        30,
                        com.jobeen.hime.engine.event.KeyModifiers(
                            com.jobeen.hime.engine.event.KeyModifier.Control,
                        ),
                    ),
                ),
            ),
        )
        for (action in actions) {
            val encoded = LayoutActionJson.encode(action)
            assertNotNull("encode failed for $action", encoded)
            assertEquals(action, LayoutActionJson.decode(encoded))
        }
    }

    @Test fun actionJson_rejectsBadValues() {
        // 带值命令缺 value、禁值命令带 value、未知 kind 一律拒绝。
        assertNull(LayoutActionJson.decode(LayoutActionJson.encode(SkinAction.SequencePlaceholder)))
        val missing = kotlinx.serialization.json.JsonObject(
            mapOf(
                "kind" to kotlinx.serialization.json.JsonPrimitive("command"),
                "action" to kotlinx.serialization.json.JsonPrimitive("switch_layout"),
            ),
        )
        assertNull(LayoutActionJson.decode(missing))
        val forbidden = kotlinx.serialization.json.JsonObject(
            mapOf(
                "kind" to kotlinx.serialization.json.JsonPrimitive("command"),
                "action" to kotlinx.serialization.json.JsonPrimitive("delete"),
                "value" to kotlinx.serialization.json.JsonPrimitive("x"),
            ),
        )
        assertNull(LayoutActionJson.decode(forbidden))
    }

    // ---- aux_bar 左侧栏（14 键）：无显式 keys 时取默认 7 符号 ----

    private fun auxBarJson(keysJson: String? = null): String {
        val keys = if (keysJson == null) "" else ""","keys":[$keysJson]"""
        return """{"name":"14 键","__meta__":{"aux_bar":{"position":"left","size_percent":12$keys}},
            "rows":[{"keys":[{"stableId":"k1","label":"q","width":1.0,"tap":{"kind":"text","value":"q"}}]}]}"""
    }

    @Test fun auxBar_withoutKeys_defaultsToSevenSymbols() {
        val decoded = LayoutModelJson.decode(auxBarJson(), "layout-14")
        assertNotNull(decoded)
        val bar = decoded!!.model.auxBar
        assertNotNull(bar)
        assertEquals("left", bar!!.position)
        assertEquals(12.0, bar.sizePercent, 1e-9)
        assertEquals(listOf("，", "。", "？", "！", "、", "：", "；"), bar.keys.map { it.label })
        assertTrue(bar.keys.all { it.tap == SkinAction.Text(it.label) })
        assertTrue(decoded.issues.isEmpty())
    }

    @Test fun auxBar_withExplicitKeys_parsesTaps() {
        val decoded = LayoutModelJson.decode(
            auxBarJson(
                """{"stableId":"a0","label":"？","width":0.1,"tap":{"kind":"text","value":"?"}},
                {"stableId":"a1","label":"!","width":0.1,"tap":{"kind":"text","value":"!"}}""",
            ),
            "layout-t9",
        )
        assertNotNull(decoded)
        val bar = decoded!!.model.auxBar
        assertNotNull(bar)
        assertEquals(12.0, bar!!.sizePercent, 1e-9)
        assertEquals(listOf("？", "!"), bar.keys.map { it.label })
        assertEquals(SkinAction.Text("?"), bar.keys[0].tap)
        assertEquals(SkinAction.Text("!"), bar.keys[1].tap)
        assertTrue(decoded.issues.isEmpty())
    }

    @Test fun auxBar_roundTrip_preservesBar() {
        val decoded = LayoutModelJson.decode(auxBarJson(), "layout-14")
        assertNotNull(decoded)
        val first = decoded!!.model.auxBar
        assertNotNull(first)
        val again = LayoutModelJson.decode(
            LayoutModelJson.encode(decoded.model, decoded.sourceTree),
            "layout-14",
        )
        assertNotNull(again)
        assertEquals(first, again!!.model.auxBar)
    }

    @Test fun auxBar_nonLeftPosition_ignored() {
        val text = """{"name":"14 键","__meta__":{"aux_bar":{"position":"right","size_percent":12}},
            "rows":[{"keys":[{"stableId":"k1","label":"q","width":1.0,"tap":{"kind":"text","value":"q"}}]}]}"""
        val decoded = LayoutModelJson.decode(text, "layout-14")
        assertNotNull(decoded)
        assertNull(decoded!!.model.auxBar)
        assertEquals(1, decoded.model.rows.size)
    }

    // E1：FMT-m21 —— rowSpan 非法记 issue 并回落 1（旧代码静默回落）。
    // 红（旧代码）：issues 为空。
    @Test fun decode_rowSpanInvalid_reportsIssueAndFallsBackToOne() {
        val json = """{"name":"T","rows":[{"keys":[
            {"stableId":"a","label":"q","width":0.5,"rowSpan":0},
            {"stableId":"b","label":"w","width":0.5,"rowSpan":-2}
        ]}]}"""
        val decoded = LayoutModelJson.decode(json, "t-span")
        assertNotNull(decoded)
        assertEquals(1, decoded!!.model.rows[0][0].rowSpan)
        assertEquals(1, decoded.model.rows[0][1].rowSpan)
        assertEquals(2, decoded.issues.filter { it.template == R.string.layout_issue_row_span_invalid }.size)
    }

    // E1：FMT-m21 —— spanCol/spanColEnd 非法记 issue 并双双回落 null（旧口径）。
    @Test fun decode_spanInvalid_reportsIssueAndFallsBackToLegacy() {
        val json = """{"name":"T","rows":[{"keys":[
            {"stableId":"a","label":"q","width":0.3,"spanCol":2,"spanColEnd":2},
            {"stableId":"b","label":"w","width":0.3,"spanCol":1},
            {"stableId":"c","label":"e","width":0.3,"spanCol":0,"spanColEnd":1}
        ]}]}"""
        val decoded = LayoutModelJson.decode(json, "t-span2")
        assertNotNull(decoded)
        val row = decoded!!.model.rows[0]
        assertNull(row[0].spanCol)
        assertNull(row[0].spanColEnd)
        assertNull(row[1].spanCol)
        assertNull(row[1].spanColEnd)
        assertEquals(0, row[2].spanCol)
        assertEquals(1, row[2].spanColEnd)
        assertEquals(2, decoded.issues.filter { it.template == R.string.layout_issue_span_invalid }.size)
    }

    @Test fun spanStart_roundTripsAndInvalidValueFallsBack() {
        val source = sampleModel().copy(rows = listOf(listOf(
            key("left", "L", 0.25).copy(rowSpan = 2, spanStart = 0.25),
            key("right", "R", 0.25).copy(rowSpan = 2, spanStart = 0.75),
        )), rowHeightWeights = listOf(1.0))
        val json = LayoutModelJson.encode(source)
        val decoded = LayoutModelJson.decode(json, "span-start")!!
        assertEquals(0.25, decoded.model.rows.single()[0].spanStart!!, 1e-6)
        assertEquals(0.75, decoded.model.rows.single()[1].spanStart!!, 1e-6)
        assertEquals(0, decoded.issues.size)

        val invalid = """{"name":"T","rows":[{"keys":[
            {"stableId":"bad","label":"x","width":0.2,"spanStart":1.2},
            {"stableId":"valid","label":"y","width":0.2,"spanStart":0.4}
        ]}]}"""
        val recovered = LayoutModelJson.decode(invalid, "span-start-invalid")!!
        assertNull(recovered.model.rows.single()[0].spanStart)
        assertEquals(0.4, recovered.model.rows.single()[1].spanStart!!, 1e-6)
        assertEquals(1, recovered.issues.count { it.template == R.string.layout_issue_span_invalid })
    }

    // E1：FMT-m22 —— 长按多项解码期记 issue（与校验器同口径），数据保留不截断。
    @Test fun decode_longPressMultiple_reportsIssueAndKeepsList() {
        val json = """{"name":"T","rows":[{"keys":[
            {"stableId":"a","label":"q","width":1.0,
             "longPress":[{"kind":"text","value":"1"},{"kind":"text","value":"2"}]}
        ]}]}"""
        val decoded = LayoutModelJson.decode(json, "t-lp")
        assertNotNull(decoded)
        assertEquals(2, decoded!!.model.rows[0][0].longPress?.size)
        assertEquals(1, decoded.issues.filter { it.template == R.string.layout_issue_long_press_too_many }.size)
    }

    // E1：FMT-m30 —— AuxBar 两处静默记 issue（非 left 位置、显式 keys 全坏）。
    @Test fun decode_auxBarSilencesReported() {
        val right = """{"name":"T","__meta__":{"aux_bar":{"position":"right","size_percent":12}},
            "rows":[{"keys":[{"stableId":"a","label":"q","width":1.0}]}]}"""
        val decodedRight = LayoutModelJson.decode(right, "t-aux1")
        assertNotNull(decodedRight)
        assertNull(decodedRight!!.model.auxBar)
        assertEquals(1, decodedRight.issues.filter { it.template == R.string.layout_issue_aux_bar_position_unsupported }.size)

        val badKeys = """{"name":"T","__meta__":{"aux_bar":{"position":"left","size_percent":12,
            "keys":[{"stableId":"x"}]}},
            "rows":[{"keys":[{"stableId":"a","label":"q","width":1.0}]}]}"""
        val decodedBad = LayoutModelJson.decode(badKeys, "t-aux2")
        assertNotNull(decodedBad)
        assertNotNull(decodedBad!!.model.auxBar)
        assertEquals(7, decodedBad.model.auxBar!!.keys.size)
        assertEquals(1, decodedBad.issues.filter { it.template == R.string.layout_issue_aux_bar_keys_fallback_default }.size)
    }

    @Test fun missingStableId_derivedFromRowCol_deterministically() {
        // M-F7 守门（报告 FMT-M8）：缺 stableId 的键按行列确定性派生，
        // 与 CrossDeviceJson.toLayoutModel 同口径（r{行}c{列}，0 起）；
        // 两次解码同一文件得到同一组 id。现状是随机 UUID，每次不同。
        val text = """{"name":"x","rows":[
            {"keys":[{"label":"q","width":0.5},{"label":"w","width":0.5}]},
            {"keys":[{"label":"a","width":1.0}]}
        ]}"""
        val first = LayoutModelJson.decode(text, "x")
        val second = LayoutModelJson.decode(text, "x")
        assertNotNull(first)
        assertNotNull(second)
        val firstIds = first!!.model.rows.flatten().map { it.stableId }
        assertEquals(listOf("r0c0", "r0c1", "r1c0"), firstIds)
        assertEquals(firstIds, second!!.model.rows.flatten().map { it.stableId })
        assertTrue(first.issues.isNotEmpty())
    }
}
