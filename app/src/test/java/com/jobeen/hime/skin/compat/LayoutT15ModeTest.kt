// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.ai.assistant.rime.RimeKnowledgeAssetsTest
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 15 键模式补入（取自上游 T15 布局，模式名 `wanxiang_15key`，
 * E1 FMT-m37 已与 schema id 改齐）：
 * layout_9_18_26keys.json 内 `wanxiang_15key` 模式在位、行列与字母键数正确、
 * `displayText` 全在位（双字母键面无空格分隔）、sharedLetters 零残留、
 * aux_bar 数据在位。JSON 经 [JsonUtil.lenient] 解析。
 * 只读源码树资产，不触 Android 运行时。
 *
 * 行数口径：文件内 `default` 为 [6, 6, 6, 5]——行 0 首键是侧栏，
 * 在 JSON 里不进 `default`，改放 `__meta__.aux_bar`（与 14/17 键同口径）；
 * 运行时 #310 的构建器在行 0 首位补一个 SidePannel 占位键，生效行列为
 * [7, 6, 6, 5]，与上游 `T15Keyboard.buildLayout` 的行列一致。
 */
class LayoutT15ModeTest {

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
        val tree = JsonUtil.lenient.parseToJsonElement(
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

    private fun auxBar(rime: JsonObject): JsonObject {
        val mode = rime["wanxiang_15key"] as? JsonObject
            ?: throw AssertionError("mode t15 missing")
        val meta = mode["__meta__"] as? JsonObject
            ?: throw AssertionError("mode t15 has no __meta__")
        return meta["aux_bar"] as? JsonObject
            ?: throw AssertionError("mode t15 has no __meta__.aux_bar")
    }

    private fun stringOf(key: JsonObject, field: String): String? =
        (key[field] as? JsonPrimitive)?.contentOrNull

    @Test fun `t15 mode exists alongside the existing modes`() {
        val rime = loadRime()
        // 只断言包含，不钉死全集：并行的 14/17 键 PR (#309) 合入后会再加
        // wanxiang_14key / wanxiang_17key，全集断言会因合入顺序变红。
        for (mode in listOf("__meta__", "default", "wanxiang_t9", "wanxiang_zrm_18keys", "数字", "wanxiang_15key")) {
            assertTrue("mode $mode must exist", rime.containsKey(mode))
        }
        // 现有主键盘不动：仍为 4 行。
        assertEquals(4, (rime["default"] as JsonArray).size)
    }

    @Test fun `t15 mode has 4 file rows 6 6 6 5 and effective rows 7 6 6 5 with 15 alphabet keys`() {
        val rime = loadRime()
        val rows = modeRows(rime, "wanxiang_15key")
        assertEquals(listOf(6, 6, 6, 5), rows.map { it.size })
        // 行 0 的第 7 键是 aux_bar 侧栏（文件内不占行内位置，运行时补占位键）。
        assertTrue("t15 must carry __meta__.aux_bar", (auxBar(rime)).isNotEmpty())
        assertEquals(listOf(7, 6, 6, 5), listOf(rows[0].size + 1) + rows.drop(1).map { it.size })
        val alphas = alphabetKeys(rows)
        assertEquals(15, alphas.size)
        assertEquals(listOf(5, 5, 5, 0), rows.map { row -> row.count { (it["type"] as? JsonPrimitive)?.contentOrNull == "AlphabetKey" } })
    }

    @Test fun `no sharedLetters remains anywhere in the file`() {
        val text = layoutFile().readText(Charsets.UTF_8)
        assertEquals(0, text.split("sharedLetters").size - 1)
    }

    @Test fun `t15 mode carries no banned third-party input method name`() {
        // 红线：仓库不得出现第三方输入法名。`t15` 为布局名（与 Kotlin 布局名
        // T15 一致），不含方案归属；登记名用「中文15键」，见开工单 §1.3。
        val rime = loadRime()
        val text = (rime["wanxiang_15key"] as JsonObject).toString().lowercase()
        for (banned in RimeKnowledgeAssetsTest.BANNED_NAMES) {
            assertTrue("t15 must not contain $banned", !text.contains(banned.lowercase()))
        }
    }

    @Test fun `displayTexts are all present and double letters are unspaced`() {
        val rime = loadRime()
        val found = alphabetKeys(modeRows(rime, "wanxiang_15key")).mapNotNull {
            stringOf(it, "displayText")
        }.toSet()
        assertEquals(
            setOf(
                "B", "P", "M", "RF", "ẐZ",
                "D", "T", "N", "L", "ĈC",
                "GJ", "KQ", "HX", "YW", "ŜS",
            ),
            found,
        )
        // 双字母键面是单个键的两个面文字母、只发一个字母，不得写成合并键
        // 的空格分隔形（"R F" 在 Hime 口径里表示合并键）。
        assertTrue("RF must not be spaced as a merged key", !found.contains("R F"))
        assertTrue("ẐZ must not be spaced as a merged key", !found.contains("Ẑ Z"))
    }

    @Test fun `alphabet mains and alts match the source key table`() {
        val rime = loadRime()
        val alphas = alphabetKeys(modeRows(rime, "wanxiang_15key"))
        val expectedMainToAlt = mapOf(
            "Q" to "1", "W" to "2", "E" to "3", "R" to "4", "T" to "5",
            "A" to "6", "S" to "7", "D" to "8", "F" to "9", "G" to "0",
            "Z" to "&", "X" to "*", "C" to "^", "V" to "#", "B" to ";",
        )
        val found = alphas.associate { stringOf(it, "main")!! to stringOf(it, "alt")!! }
        assertEquals(expectedMainToAlt, found)
        for (key in alphas) {
            val main = stringOf(key, "main")
            assertTrue(
                "main must be a single uppercase letter: $main",
                main != null && main.length == 1 && main[0].isUpperCase(),
            )
            assertEquals(
                0.0,
                (key["weight"] as? JsonPrimitive)?.doubleOrNull!!,
                1e-9,
            )
        }
        // 每行首个字母键补 rowHeightPercent 21.1（与 18 键同口径）。
        val rows = modeRows(rime, "wanxiang_15key")
        for (row in rows.take(3)) {
            assertEquals(
                21.1,
                (row[0]["rowHeightPercent"] as? JsonPrimitive)?.doubleOrNull!!,
                1e-9,
            )
        }
    }

    @Test fun `aux_bar is a left 15 percent bar with seven punctuation keys`() {
        // 数据级断言：运行时生效依赖 #310 的接线（staging 头未合入时
        // LayoutPackReader 不读 __meta__.aux_bar，数据静默 inert）。
        val bar = auxBar(loadRime())
        assertEquals("left", stringOf(bar, "position"))
        assertEquals(
            15.0,
            (bar["size_percent"] as? JsonPrimitive)?.doubleOrNull!!,
            1e-9,
        )
        val keys = (bar["keys"] as? JsonArray)
            ?: throw AssertionError("aux_bar has no keys")
        assertEquals(8, keys.size)
        assertEquals(
            listOf("，", "。", "？", "！", "：", "~", "..."),
            keys.take(7).map { stringOf(it as JsonObject, "displayText") },
        )
        assertEquals(
            listOf("，", "。", "？", "！", "：", "~", "..."),
            keys.take(7).map { stringOf(it as JsonObject, "label") },
        )
        val last = keys[7] as JsonObject
        assertEquals("LayoutSwitchKey", stringOf(last, "type"))
        assertEquals("符", stringOf(last, "label"))
        assertEquals("Symbol", stringOf(last, "subLabel"))
    }

    @Test fun `row 3 function keys match the 18-key bottom row spellings`() {
        val rime = loadRime()
        val row3 = modeRows(rime, "wanxiang_15key")[3]
        assertEquals(
            listOf("LayoutSwitchKey", "LanguageKey", "SpaceKey", "SymbolKey", "ReturnKey"),
            row3.map { stringOf(it, "type") },
        )
        assertEquals("?123", stringOf(row3[0], "label"))
        assertEquals(0.15, (row3[0]["weight"] as? JsonPrimitive)?.doubleOrNull!!, 1e-9)
        assertEquals(0.105, (row3[1]["weight"] as? JsonPrimitive)?.doubleOrNull!!, 1e-9)
        assertEquals(0.3, (row3[2]["weight"] as? JsonPrimitive)?.doubleOrNull!!, 1e-9)
        assertEquals(".", stringOf(row3[3], "label"))
        assertEquals(0.09, (row3[3]["weight"] as? JsonPrimitive)?.doubleOrNull!!, 1e-9)
        assertEquals(0.15, (row3[4]["weight"] as? JsonPrimitive)?.doubleOrNull!!, 1e-9)
    }

    @Test fun `row end keys are backspace clear and at-sign`() {
        val rime = loadRime()
        val rows = modeRows(rime, "wanxiang_15key")
        // 行 0 末键：退格（18 键行 3 写法，上滑清空）。
        assertEquals("BackspaceKey", stringOf(rows[0][5], "type"))
        assertEquals(0.15, (rows[0][5]["weight"] as? JsonPrimitive)?.doubleOrNull!!, 1e-9)
        // 行 1 末键：清空（上游 clearKey：点按 ClearAction；JSON 无此动作，
        // 用文件内既有的「全选＋删除」清空宏表达）。
        val clear = rows[1][5]
        assertEquals("MacroKey", stringOf(clear, "type"))
        assertEquals("清空", stringOf(clear, "label"))
        // 行 2 末键：上游 zeroKey 点按上屏 "@"，长按上屏 "0"。
        val zero = rows[2][5]
        assertEquals("MacroKey", stringOf(zero, "type"))
        assertEquals("@", stringOf(zero, "label"))
        val tap = ((zero["tap"] as? JsonObject)?.get("macro") as? JsonArray)
            ?: throw AssertionError("zero key has no tap macro")
        assertEquals("@", stringOf((tap[0] as JsonObject), "text"))
        val longPress = ((zero["longPress"] as? JsonObject)?.get("macro") as? JsonArray)
            ?: throw AssertionError("zero key has no longPress macro")
        assertEquals("0", stringOf((longPress[0] as JsonObject), "text"))
    }

    // E1：FMT-m37 守卫——15 键三元组钉死：JSON 模式名 == schema id
    // `wanxiang_15key`（SchemeIdMap 登记在内）；键盘名 `T15` 是 T 系列
    // 键盘名口径（T9/T14/T15/T17/T18），与模式名不同名是既定口径，
    // 方案→布局绑定只走显式登记，禁止按名推导。
    @Test fun companionNaming_tripleIsPinned() {
        val rime = loadRime()
        assertTrue(rime.containsKey("wanxiang_15key"))
        assertTrue(!rime.containsKey("t15"))
        assertTrue(
            com.jobeen.hime.data.merge.SchemeIdMap.BUILTIN_IDS.contains("wanxiang_15key"),
        )
        assertEquals("T15", com.jobeen.hime.input.keyboard.impl.T15Keyboard.NAME)
    }
}
