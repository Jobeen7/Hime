// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跨端布局/外观 JSON 互通（C22）验收：同一份 wire 文档在 Hime
 * 解码再编码后逐字段一致（未知节点原样带回）；不合规文档整文件
 * 拒收；布局/外观桥接与 F10 的动作映射同口径。
 *
 * Fixture 来源：既有测试资源（layout-qwerty26 / layout-merged18 /
 * appearance-paper / skin-paper）+ 手写 9 键文档
 * （cross-device-layout-phone9.json，覆盖侧栏/候选区/九键字段/
 * 未知字段）。对端测试资源不在本地参考源内，本轮只验 Hime 侧
 * JSON 往返一致，不验对端。
 */
class CrossDeviceJsonTest {

    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!
            .bufferedReader(Charsets.UTF_8).readText()

    private fun treeOf(text: String) = Json.parseToJsonElement(text).jsonObject

    /**
     * JSON 树逐字段比对；数值按 Double 值相等即算一致。
     * 注意：kotlinx 的编码器写回数字一律用最短形式，源文的长小数写法
     * （如 fixture 里的 `0.20000000000000001`）会被写成 `0.2`，数值同值
     * 但字面不同——全树 assertEquals 在此必败，故不能用字面比对。
     * 整数保形另由空格键宽断言单独覆盖。
     */
    private fun assertJsonEquals(expected: JsonElement, actual: JsonElement, path: String = "$") {
        when {
            expected is JsonObject && actual is JsonObject -> {
                assertEquals("keys differ at $path", expected.keys, actual.keys)
                for (key in expected.keys) assertJsonEquals(expected[key]!!, actual[key]!!, "$path.$key")
            }
            expected is JsonArray && actual is JsonArray -> {
                assertEquals("array size differs at $path", expected.size, actual.size)
                expected.forEachIndexed { i, e -> assertJsonEquals(e, actual[i], "$path[$i]") }
            }
            expected is JsonPrimitive && actual is JsonPrimitive -> {
                if (expected.isString || actual.isString) {
                    assertEquals("mismatch at $path", expected, actual)
                } else {
                    val e = expected.doubleOrNull
                    val a = actual.doubleOrNull
                    if (e != null && a != null) assertEquals("number differs at $path", e, a, 0.0)
                    else assertEquals("mismatch at $path", expected, actual)
                }
            }
            else -> assertEquals("mismatch at $path", expected, actual)
        }
    }

    // MARK: - 布局往返

    @Test fun qwerty26RoundTripLossless() {
        val original = resource("layout-qwerty26.json")
        val decoded = CrossDeviceJson.decodeLayout(original)
        assertNotNull(decoded)
        decoded!!
        assertEquals("custom-qwerty", decoded.id)
        assertEquals("qwerty26", decoded.input.builtinLayout)
        assertEquals(listOf(10, 9, 7, 5), decoded.rows.map { it.keys.size })
        assertEquals(31, decoded.keyCount)
        assertEquals("always", decoded.split?.activation)
        assertEquals(listOf(5, 5, 3), decoded.split?.rowBreaks)
        assertEquals(0.2, decoded.split?.gapFraction ?: -1.0, 0.001)
        // 编码后 JSON 树与原文逐字段一致；空格键宽整数写法保形（"4" 不写成 "4.0"）。
        assertJsonEquals(treeOf(original), treeOf(decoded.encode()))
        val spaceWidth = treeOf(decoded.encode())["rows"]!!.jsonArray
            .flatMap { it.jsonObject["keys"]!!.jsonArray }
            .first { it.jsonObject["label"]?.jsonPrimitive?.content == "空格" }
            .jsonObject["width"]?.jsonPrimitive?.content
        assertEquals("4", spaceWidth)
        // 二次解码同一份。
        val second = CrossDeviceJson.decodeLayout(decoded.encode())
        assertNotNull(second)
        val firstLabels = decoded.rows.map { row -> row.keys.map { it.label } }
        val secondLabels = second!!.rows.map { row -> row.keys.map { it.label } }
        assertEquals(firstLabels, secondLabels)
        assertEquals(decoded.split, second.split)
    }

    @Test fun merged18RoundTripLossless() {
        val original = resource("layout-merged18.json")
        val decoded = CrossDeviceJson.decodeLayout(original)
        assertNotNull(decoded)
        decoded!!
        assertEquals("merged18", decoded.input.builtinLayout)
        assertEquals("automatic", decoded.split?.activation)
        assertEquals(0.32, decoded.split?.gapFraction ?: -1.0, 0.001)
        assertTrue(decoded.note?.startsWith("部分键由两个字母合用") == true)
        assertJsonEquals(treeOf(original), treeOf(decoded.encode()))
    }

    @Test fun codesAndTitleModePreserved() {
        // 合并键 codes 与 titleMode 是 wire 字段：F10 一期只记 issue
        // 丢弃，本编解码器往返保留。
        val text = """
            {"id":"m1","name":"M","input":{"builtinLayout":"merged14"},
             "rows":[{"keys":[
               {"label":"QW","action":{"type":"code","value":"q"},"codes":"qw","titleMode":"custom",
                "longPress":[{"label":"w","action":{"type":"literal","value":"w"}}]},
               {"label":"ER","action":{"type":"code","value":"e"},"codes":"er"}
             ]}]}
        """.trimIndent()
        val decoded = CrossDeviceJson.decodeLayout(text)
        assertNotNull(decoded)
        decoded!!
        assertEquals("qw", decoded.rows[0].keys[0].codes)
        assertEquals("custom", decoded.rows[0].keys[0].titleMode)
        assertEquals("er", decoded.rows[0].keys[1].codes)
        assertJsonEquals(treeOf(text), treeOf(decoded.encode()))
    }

    @Test fun phone9RoundTripKeepsAuxiliaryAreasAndT9() {
        val original = resource("cross-device-layout-phone9.json")
        val decoded = CrossDeviceJson.decodeLayout(original)
        assertNotNull(decoded)
        decoded!!
        assertEquals("phone9", decoded.id)
        assertEquals(listOf(3, 3, 3, 3), decoded.rows.map { it.keys.size })
        assertEquals(2, decoded.auxiliaryAreas?.size)
        val trailing = decoded.auxiliaryAreas!![0]
        assertEquals("trailing", trailing.position)
        assertEquals("editing", trailing.role)
        assertEquals(listOf("⌫", "分词", "⏎"), trailing.keys.map { it.label })
        // 空消歧侧栏：keys 恒写 []，往返不丢。
        val leading = decoded.auxiliaryAreas[1]
        assertEquals("leading", leading.position)
        assertEquals("disambiguation", leading.role)
        assertTrue(leading.keys.isEmpty())
        assertEquals(CrossDeviceJson.WireCandidateArea(true, false), decoded.candidateArea)
        assertEquals(0.35, decoded.longPressDelay ?: -1.0, 0.001)
        assertEquals("quickSymbols", decoded.t9FirstKeyBehavior)
        assertEquals("，。？！…", decoded.t9QuickSymbols)
        assertJsonEquals(treeOf(original), treeOf(decoded.encode()))
        assertTrue(decoded.encode().contains("\"keys\": []"))
        // 未知顶层字段原样带回。
        assertEquals("must-survive-round-trip", treeOf(decoded.encode())["vendorField"]?.jsonPrimitive?.content)
    }

    @Test fun layoutToModelKeepsRowsAndActions() {
        val decoded = CrossDeviceJson.decodeLayout(resource("layout-qwerty26.json"))!!
        val model = decoded.toLayoutModel()
        assertEquals("custom-qwerty", model.layoutId)
        assertEquals(31, model.keyCount)
        assertEquals(SkinAction.Text("q"), model.rows[0][0].tap)
        assertEquals("1", model.rows[0][0].secondaryLabel)
        assertEquals(SkinAction.Command(WhitelistAction.NONE), model.rows[3][0].tap)
        assertEquals(SkinAction.Command(WhitelistAction.SPACE), model.rows[3][2].tap)
        assertEquals(4.0, model.rows[3][2].widthWeight, 0.001)
    }

    @Test fun layoutFromModelRoundTripsThroughWire() {
        val decoded = CrossDeviceJson.decodeLayout(resource("layout-merged18.json"))!!
        val model = decoded.toLayoutModel()
        val rebuilt = CrossDeviceJson.layoutFromModel(model, CrossDeviceJson.WireInput(builtinLayout = "merged18"))
        val text = rebuilt.encode()
        val back = CrossDeviceJson.decodeLayout(text)
        assertNotNull(back)
        back!!
        val modelLabels = model.rows.map { row -> row.map { it.label } }
        val backLabels = back.rows.map { row -> row.keys.map { it.label } }
        assertEquals(modelLabels, backLabels)
        val modelWidths = model.rows.map { row -> row.map { it.widthWeight } }
        val backWidths = back.rows.map { row -> row.keys.map { it.widthWeight } }
        assertEquals(modelWidths, backWidths)
        // 合并键首字母仍是 code 动作。
        assertEquals("code", back.rows[0].keys[0].action.type)
        assertEquals("q", back.rows[0].keys[0].action.value)
    }

    @Test fun layoutFromModel_flagsHeightTiersNotInWire() {
        val key = LayoutKeyModel(
            stableId = "k1",
            label = "q",
            widthWeight = 1.0,
            rowSpan = 1,
            alignSpanEnd = false,
            tap = SkinAction.Text("q"),
            swipeUp = null,
            swipeDown = null,
            longPress = null,
        )
        val withTier = LayoutModel(
            layoutId = "layout-wire-height",
            name = "高度",
            rows = listOf(listOf(key)),
            heightPercentLandscape = 80.0,
        )
        val rebuilt = CrossDeviceJson.layoutFromModel(
            withTier,
            CrossDeviceJson.WireInput(builtinLayout = "merged18"),
        )
        // 任一分档字段在位都只记一条“高度百分比不进 wire”诊断。
        assertEquals(1, rebuilt.issues.count { it.code == "height_percent_not_in_wire" })
        val plain = withTier.copy(heightPercentLandscape = null)
        val rebuiltPlain = CrossDeviceJson.layoutFromModel(
            plain,
            CrossDeviceJson.WireInput(builtinLayout = "merged18"),
        )
        assertTrue(rebuiltPlain.issues.none { it.code == "height_percent_not_in_wire" })
    }

    // MARK: - 布局拒收

    @Test fun invalidLayoutDocsRejected() {
        val base = resource("layout-qwerty26.json")
        // code 动作须恰好一个可打印 ASCII。
        assertNull(CrossDeviceJson.decodeLayout(base.replace("\"value\" : \"q\"", "\"value\" : \"qw\"")))
        // 未知动作种。
        assertNull(CrossDeviceJson.decodeLayout(base.replace("\"type\" : \"code\"", "\"type\" : \"teleport\"")))
        // 空 id。
        assertNull(CrossDeviceJson.decodeLayout(base.replace("\"custom-qwerty\"", "\"\"")))
        // 未知内置布局。
        assertNull(CrossDeviceJson.decodeLayout(base.replace("qwerty26", "dvorak99")))
        // function 键不得带 value。
        assertNull(CrossDeviceJson.decodeLayout(base.replace("\"type\" : \"space\"", "\"type\" : \"space\", \"value\" : \"x\"")))
        // asciiValue 只许 literal 带。
        assertNull(
            CrossDeviceJson.decodeLayout(
                base.replace("\"type\" : \"code\"", "\"type\" : \"code\", \"asciiValue\" : \"q\""),
            ),
        )
        // 九键字段只在 9 键布局上。
        val phone9 = resource("cross-device-layout-phone9.json")
        assertNull(CrossDeviceJson.decodeLayout(phone9.replace("phone9", "merged18")))
        // 消歧侧栏带键不合法（fixture 为紧凑写法，无空格）。
        assertNull(
            CrossDeviceJson.decodeLayout(
                phone9.replace(
                    "\"keys\":[],\"position\":\"leading\"",
                    "\"keys\":[{\"action\":{\"type\":\"code\",\"value\":\"a\"},\"label\":\"a\"}],\"position\":\"leading\"",
                ),
            ),
        )
        // 超预算拒收。
        assertNull(CrossDeviceJson.decodeLayout(" ".repeat(CrossDeviceJson.MAX_LAYOUT_BYTES + 1)))
        assertNull(CrossDeviceJson.decodeLayout("{not json"))
        assertNull(CrossDeviceJson.decodeLayout(""))
    }

    @Test fun unknownFieldsPreservedNotRejected() {
        val original = resource("layout-qwerty26.json")
        val withUnknown = original.replace(
            "\"name\" : \"自定义 26 键\"",
            "\"name\" : \"自定义 26 键\", \"futureField\" : {\"a\" : 1}",
        )
        val decoded = CrossDeviceJson.decodeLayout(withUnknown)
        assertNotNull(decoded)
        assertEquals(1, treeOf(decoded!!.encode())["futureField"]?.jsonObject?.get("a")?.jsonPrimitive?.content?.toInt())
    }

    // MARK: - 外观往返

    @Test fun appearancePaperRoundTrip() {
        val original = resource("appearance-paper.json")
        val decoded = CrossDeviceJson.decodeAppearance(original)
        assertNotNull(decoded)
        decoded!!
        assertEquals("builtin-paper", decoded.id)
        assertEquals("system", decoded.appearance)
        assertNotNull(decoded.candidateBar)
        assertEquals("#B0622A", decoded.style.colors["accent"])
        assertEquals("#AA6531", decoded.style.darkColors["accent"])
        // 编码后重解，样式一致；候选栏原节点保留。
        val redecoded = CrossDeviceJson.decodeAppearance(decoded.encode())
        assertNotNull(redecoded)
        assertEquals(decoded.style, redecoded!!.style)
        assertEquals(decoded.candidateBar, redecoded.candidateBar)
        assertEquals(decoded.id, redecoded.id)
        assertEquals(decoded.name, redecoded.name)
        // 已知字段逐值一致（整数写法的字号/圆角不改写）。
        val encodedTree = treeOf(decoded.encode())
        val originalTree = treeOf(original)
        assertEquals(originalTree["skin"], encodedTree["skin"])
        assertEquals(originalTree["candidateBar"], encodedTree["candidateBar"])
    }

    @Test fun bareSkinPaperRoundTrip() {
        val original = resource("skin-paper.json")
        val decoded = CrossDeviceJson.decodeAppearance(original)
        assertNotNull(decoded)
        decoded!!
        assertNull(decoded.appearance)
        assertEquals("builtin-paper", decoded.id)
        assertEquals("#B5652B", decoded.style.colors["accent"])
        assertEquals(22.0, decoded.style.typography.keySize)
        val redecoded = CrossDeviceJson.decodeAppearance(decoded.encode())
        assertNotNull(redecoded)
        assertEquals(decoded.style, redecoded!!.style)
        assertJsonEquals(treeOf(original)["variants"]!!, treeOf(decoded.encode())["variants"]!!)
        assertJsonEquals(treeOf(original)["typography"]!!, treeOf(decoded.encode())["typography"]!!)
    }

    @Test fun appearanceFromStyleRoundTrips() {
        val decoded = CrossDeviceJson.decodeAppearance(resource("appearance-paper.json"))!!
        val rebuilt = CrossDeviceJson.appearanceFromStyle(
            decoded.style,
            id = decoded.id,
            name = decoded.name,
            appearance = decoded.appearance,
            candidateBar = decoded.candidateBar,
        )
        val back = CrossDeviceJson.decodeAppearance(rebuilt.encode())
        assertNotNull(back)
        assertEquals(decoded.style, back!!.style)
        assertEquals(decoded.candidateBar, back.candidateBar)
    }

    @Test fun invalidAppearanceRejected() {
        // 布局文档不是外观文档。
        assertNull(CrossDeviceJson.decodeAppearance(resource("layout-qwerty26.json")))
        assertNull(CrossDeviceJson.decodeAppearance("{not json"))
        assertNull(CrossDeviceJson.decodeAppearance(""))
        // 非法色值拒收整文件（与 F10 同口径）。
        val paper = resource("skin-paper.json")
        assertNull(CrossDeviceJson.decodeAppearance(paper.replace("#B5652B", "not-a-color")))
    }

    @Test fun layoutModelFromPhone9KeepsMainRows() {
        val decoded = CrossDeviceJson.decodeLayout(resource("cross-device-layout-phone9.json"))!!
        val model = decoded.toLayoutModel()
        assertEquals(12, model.keyCount)
        assertEquals(SkinAction.Text("2"), model.rows[0][1].tap)
        assertEquals(SkinAction.Command(WhitelistAction.SPACE), model.rows[3][1].tap)
        // 侧栏键未进主行，但记了 issue（wire 文档中保留）。
        assertTrue(decoded.toLayoutModel().let { model.rows.flatten().none { it.label == "分词" } })
    }

    // E1：FMT-m15 —— toLayoutModel 的侧栏 issue 经 issuesOut 返回调用方。
    // 红（旧代码）：toLayoutModel 无 issues 出口，auxiliary_area_retained 丢失。
    @Test fun toLayoutModel_returnsSideBarIssue() {
        val decoded = CrossDeviceJson.decodeLayout(resource("cross-device-layout-phone9.json"))!!
        assertTrue(decoded.auxiliaryAreas.orEmpty().sumOf { it.keys.size } > 0)
        val out = mutableListOf<com.jobeen.hime.skin.model.SkinIssue>()
        val model = decoded.toLayoutModel(out)
        assertNotNull(model)
        assertTrue(out.any { it.code == "auxiliary_area_retained" })
    }

    // E1：FMT-m16 —— layoutFromModel 丢弃的 8 类字段同样记 issue。
    @Test fun layoutFromModel_flagsDroppedFields() {
        val key = LayoutKeyModel(
            stableId = "k1",
            label = "q",
            widthWeight = 1.0,
            rowSpan = 2,
            alignSpanEnd = false,
            tap = SkinAction.Text("q"),
            swipeUp = SkinAction.Command(WhitelistAction.DELETE),
            swipeDown = null,
            longPress = null,
            preeditTap = SkinAction.Text("q"),
            repeat = SkinAction.Command(WhitelistAction.DELETE),
            landscapeWidthWeight = 0.5,
            styleRef = "ghost",
            spanCol = 0,
            spanColEnd = 1,
        )
        val model = LayoutModel(
            layoutId = "layout-wire-drops",
            name = "丢字段",
            rows = listOf(listOf(key)),
            auxBar = com.jobeen.hime.skin.layout.AuxBar(
                position = "left",
                sizePercent = 12.0,
                keys = emptyList(),
            ),
        )
        val rebuilt = CrossDeviceJson.layoutFromModel(
            model,
            CrossDeviceJson.WireInput(builtinLayout = "merged18"),
        )
        val dropped = rebuilt.issues.filter { it.code == "layout_field_not_in_wire" }
            .map { it.args.firstOrNull() as? String }
        for (field in listOf(
            "auxBar", "swipeUp/swipeDown/swipeLeft/swipeRight", "preeditTap/preeditSwipe*",
            "repeat", "styleRef", "rowSpan", "spanCol/spanColEnd", "landscapeWidthWeight",
        )) {
            assertTrue("missing issue for $field, got $dropped", field in dropped)
        }
    }

    // E1：FMT-m32 —— wire 宽度非法记 issue + 按 1 份计，不再整文件拒收。
    // 红（旧代码）：decodeLayout 返回 null。
    @Test fun wireInvalidWidth_reportedNotRejected() {
        val doc = """
            {"id":"w1","name":"W","input":{"builtinLayout":"merged18"},
             "rows":[{"keys":[
               {"label":"A","width":0,"action":{"type":"literal","value":"a"}},
               {"label":"B","width":2,"action":{"type":"literal","value":"b"}}
             ]}]}
        """.trimIndent()
        val decoded = CrossDeviceJson.decodeLayout(doc)
        assertNotNull(decoded)
        assertTrue(decoded!!.issues.any { it.code == "wire_key_width_invalid" })
        assertEquals(1.0, decoded.rows[0].keys[0].widthWeight, 0.001)
        assertEquals(2.0, decoded.rows[0].keys[1].widthWeight, 0.001)
    }
}
