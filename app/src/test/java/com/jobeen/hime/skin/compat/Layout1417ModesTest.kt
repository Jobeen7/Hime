// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.pack.LayoutPackReader
import com.jobeen.hime.skin.pack.LayoutPackResult
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 14/17 键模式补入（随方案，只从 H 万象取）：
 * layout_9_18_26keys.json 内 wanxiang_14key / wanxiang_17key 两模式在位、
 * 行列与字母键数正确、sharedLetters 零残留、双字母 displayText 全在位。
 * 只读源码树资产，不触 Android 运行时。
 */
class Layout1417ModesTest {

    /** 源码树资产根（Gradle 工作目录两种可能，与布局包测试同口径）。 */
    private fun assetsRoot(): File {
        val candidates = listOf(
            File("app/src/main/assets"),
            File("src/main/assets"),
        )
        return candidates.firstOrNull { File(it, "skin/bundled/layouts").isDirectory }
            ?: throw AssertionError("layout pack assets dir missing (tried $candidates)")
    }

    private fun layoutFile() =
        File(assetsRoot(), "skin/bundled/layouts/layout_9_18_26keys.json")

    private fun loadRime(): JsonObject {
        val file = layoutFile()
        assertTrue("layout_9_18_26keys.json must exist", file.isFile)
        val tree = kotlinx.serialization.json.Json.parseToJsonElement(
            file.readText(Charsets.UTF_8),
        ) as JsonObject
        return tree["rime"] as JsonObject
    }

    private fun modeRows(rime: JsonObject, mode: String): List<List<JsonObject>> {
        val node = rime[mode] as? JsonObject
            ?: throw AssertionError("mode $mode missing")
        val rows = node["default"] as? JsonArray
            ?: throw AssertionError("mode $mode has no default rows")
        return rows.map { row -> (row as JsonArray).map { it as JsonObject } }
    }

    private fun alphabetKeys(rows: List<List<JsonObject>>): List<JsonObject> =
        rows.flatten().filter {
            (it["type"] as? JsonPrimitive)?.contentOrNull == "AlphabetKey"
        }

    @Test fun `both 14 and 17 key modes exist alongside the existing modes`() {
        val rime = loadRime()
        assertEquals(
            setOf(
                "__meta__",
                "default",
                "wanxiang_t9",
                "wanxiang_zrm_18keys",
                "数字",
                "wanxiang_14key",
                "wanxiang_15key",
                "wanxiang_17key",
            ),
            rime.keys,
        )
        // E1 FMT-m37：15 键模式名已由 t15 改齐为 wanxiang_15key，
        // 与 schema id 同名（此前三样：t15 / wanxiang_15key / T15）。
        // 现有主键盘不动：仍为 4 行。
        assertEquals(4, (rime["default"] as JsonArray).size)
    }

    @Test fun `14 key mode has 5 rows 10 5 5 6 7 and 14 alphabet keys`() {
        val rows = modeRows(loadRime(), "wanxiang_14key")
        assertEquals(listOf(10, 5, 5, 6, 7), rows.map { it.size })
        assertEquals(14, alphabetKeys(rows).size)
    }

    @Test fun `17 key mode has 5 rows 10 6 6 6 7 and 17 alphabet keys`() {
        val rows = modeRows(loadRime(), "wanxiang_17key")
        assertEquals(listOf(10, 6, 6, 6, 7), rows.map { it.size })
        assertEquals(17, alphabetKeys(rows).size)
    }

    @Test fun `no sharedLetters remains anywhere in the file`() {
        val text = layoutFile().readText(Charsets.UTF_8)
        assertEquals(0, text.split("sharedLetters").size - 1)
    }

    @Test fun `new modes carry no third-party input method name`() {
        // 红线：仓库不得出现第三方输入法名。万象源 tap 键的旧字段名已在
        // 转换时改为 Hime 口径 {"key": X}（LayoutPackReader.keyNameOf 先读
        // "key"，否则读对象唯一字段值——两种形状读到同一键名，行为不变）。
        val rime = loadRime()
        for (mode in listOf("wanxiang_14key", "wanxiang_17key")) {
            val text = (rime[mode] as JsonObject).toString()
            assertTrue("$mode must not contain legacy field", !text.lowercase().contains("fc" + "itx"))
        }
    }

    @Test fun `double letter displayTexts are all present`() {
        val rime = loadRime()
        val expected14 = setOf(
            "Q W", "E R", "T Y", "U I", "O P",
            "A S", "D F", "G H", "J K",
            "Z X", "C V", "B N",
        )
        val expected17 = setOf(
            "Q W", "E R", "Y U", "O P",
            "A S", "D F", "K L",
            "C V", "B N",
        )
        for ((mode, expected) in listOf(
            "wanxiang_14key" to expected14,
            "wanxiang_17key" to expected17,
        )) {
            val found = alphabetKeys(modeRows(rime, mode)).mapNotNull {
                (it["displayText"] as? JsonPrimitive)?.contentOrNull
            }.toSet()
            assertEquals("$mode double-letter displayTexts", expected, found)
        }
    }

    @Test fun `alphabet mains are uppercase and number row is intact`() {
        val rime = loadRime()
        for (mode in listOf("wanxiang_14key", "wanxiang_17key")) {
            val rows = modeRows(rime, mode)
            for (key in alphabetKeys(rows)) {
                val main = (key["main"] as? JsonPrimitive)?.contentOrNull
                assertTrue(
                    "$mode main must be a single uppercase letter: $main",
                    main != null && main.length == 1 && main[0].isUpperCase(),
                )
            }
            val numRow = rows[0]
            assertTrue(
                numRow.all { (it["type"] as? JsonPrimitive)?.contentOrNull == "NumPadKey" },
            )
            assertEquals(
                (1..9).map { it.toString() } + "0",
                numRow.map { (it["label"] as? JsonPrimitive)?.contentOrNull },
            )
            assertEquals(
                (1..9).map { "KP_$it" } + "KP_0",
                numRow.map { (it["sym"] as? JsonPrimitive)?.contentOrNull },
            )
        }
    }

    @Test fun `real 14key aux bar yields seven committable side panel defs`() {
        // aux_bar 接线（#310）的实际产出：真实资产文件的 wanxiang_14key
        // 模式按名解析，__meta__.aux_bar（默认 7 符号）进模型，
        // toSidePanelDefs 产出 7 项、点按均为 CommitAction（直提上屏）。
        // 核查级别：纯 JVM 解析＋构建，未到渲染像素／真机。
        val bytes = layoutFile().readBytes()
        val parsed = LayoutPackReader.parse(
            bytes, "pack-9-18-26keys", "9+18+26键",
            "skin/bundled/layouts/layout_9_18_26keys.json",
            keyboardName = "wanxiang_14key",
        )
        assertTrue("expected Ok, got $parsed", parsed is LayoutPackResult.Ok)
        val model = (parsed as LayoutPackResult.Ok).pack.model
        val bar = model.auxBar
        assertNotNull("wanxiang_14key must carry aux_bar", bar)
        assertEquals("left", bar!!.position)
        assertEquals(12.0, bar.sizePercent, 1e-9)
        assertEquals(listOf("，", "。", "？", "！", "、", "：", "；"), bar.keys.map { it.label })
        val defs = LayoutKeyDefBuilder.toSidePanelDefs(model)
        assertEquals(7, defs.size)
        for ((def, symbol) in defs.zip(listOf("，", "。", "？", "！", "、", "：", "；"))) {
            val press = def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single().action
            assertEquals("aux_bar $symbol must commit on tap", KeyboardAction.CommitAction(symbol), press)
        }
        // 17 键模式无 aux_bar 声明：不伪造侧栏。
        val parsed17 = LayoutPackReader.parse(
            bytes, "pack-9-18-26keys", "9+18+26键",
            "skin/bundled/layouts/layout_9_18_26keys.json",
            keyboardName = "wanxiang_17key",
        )
        assertTrue("expected Ok, got $parsed17", parsed17 is LayoutPackResult.Ok)
        val model17 = (parsed17 as LayoutPackResult.Ok).pack.model
        assertNull(model17.auxBar)
        assertTrue(LayoutKeyDefBuilder.toSidePanelDefs(model17).isEmpty())
    }

    @Test fun `converted weights and row heights are kept verbatim`() {
        val rows14 = modeRows(loadRime(), "wanxiang_14key")
        val firstAlpha14 = rows14[1][0]
        assertEquals(
            0.2,
            (firstAlpha14["weight"] as? JsonPrimitive)?.doubleOrNull!!,
            1e-9,
        )
        assertEquals(
            21.1,
            (firstAlpha14["rowHeightPercent"] as? JsonPrimitive)?.doubleOrNull!!,
            1e-9,
        )
        val rows17 = modeRows(loadRime(), "wanxiang_17key")
        val firstAlpha17 = rows17[1][0]
        assertEquals(
            0.16666666666666666,
            (firstAlpha17["weight"] as? JsonPrimitive)?.doubleOrNull!!,
            1e-12,
        )
    }
}
