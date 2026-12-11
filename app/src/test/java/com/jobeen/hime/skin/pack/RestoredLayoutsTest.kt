// SPDX-License-Identifier: GPL-3.0-only

package com.jobeen.hime.skin.pack

import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.model.SkinAction
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 恢复的 4 套布局单测（#277 原文转换，改名不删除）。
 *
 * 来源：#277 原分支头 302500eb 的 4 套文件，键名字段转 Hime
 * `{"key": "X"}`；`虎整句18键`全名保留——虎整句是 Rime 方案名
 * （虎单/虎词/虎整句，Lee 2026-12-09 20:43 纠正），与万象/雾凇/小鹤
 * 同口径豁免。内容无第三方名，无 name 字段。
 * 标点按 XKB 名改值，依据是
 * [LayoutPackReader.mapKeyName]（`$`/`&`/`|` 三值解析器不认
 * dollar/ampersand/bar，按单字符分支保留原字符，见
 * [unrecognizedKeyNamesStayInertAndRawPunctuationMaps]）。
 *
 * 4 套文件已登记进 [LayoutPackStore.BUNDLED_LAYOUTS]（登记项：layoutId／
 * 显示名按 pack- 口径定为 pack-qilie／pack-zhishi／pack-huzhengju-18／
 * pack-default，清单测试见 [LayoutPackTest]），本测试保留文件级核查：
 * 文件在源码树、解析器能解析、映射数钉死、构建路径与真机一致。
 * 只用主机 JVM，不触 Android 运行时。
 */
class RestoredLayoutsTest {

    /** 源码树资产根（与 LayoutPackTest 同口径）。 */
    private fun assetsRoot(): File {
        val candidates = listOf(
            File("app/src/main/assets"),
            File("src/main/assets"),
        )
        return candidates.firstOrNull { File(it, "skin/bundled/layouts").isDirectory }
            ?: throw AssertionError("layout pack assets dir missing (tried $candidates)")
    }

    /** layoutId 为登记后的最终 id（与 BUNDLED_LAYOUTS 一致）。 */
    private val expected = listOf(
        RestoredExpect("TextKeyboardLayout.七列键盘.json", "pack-qilie", "七列键盘", 5, 33, 33, 0),
        RestoredExpect("TextKeyboardLayout.芝士.json", "pack-zhishi", "芝士", 4, 33, 33, 0),
        RestoredExpect("TextKeyboardLayout.虎整句18键.json", "pack-huzhengju-18", "虎整句18键", 4, 33, 33, 0),
        RestoredExpect("default.json", "pack-default", "default", 5, 44, 44, 0),
    )

    private data class RestoredExpect(
        val assetFile: String,
        val layoutId: String,
        val displayName: String,
        val rows: Int,
        val keys: Int,
        val mapped: Int,
        val inert: Int,
    )

    private fun parseAll(): List<LayoutPack> = expected.map { e ->
        val file = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/${e.assetFile}")
        assertTrue("${e.assetFile} must exist", file.isFile)
        val result = LayoutPackReader.parse(file.readBytes(), e.layoutId, e.displayName, "skin/bundled/layouts/${e.assetFile}")
        assertTrue("expected Ok for ${e.assetFile}, got $result", result is LayoutPackResult.Ok)
        (result as LayoutPackResult.Ok).pack
    }

    @Test
    fun `all four restored layouts exist use the new key and carry no legacy field`() {
        for (e in expected) {
            val file = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/${e.assetFile}")
            assertTrue("${e.assetFile} must exist", file.isFile)
            assertTrue("${e.assetFile} must be non-empty", file.length() > 0)
            val text = file.readText(Charsets.UTF_8)
            assertTrue("${e.assetFile} must use the new key", text.contains("\"key\""))
            assertTrue("${e.assetFile} must not keep the legacy field", !text.contains("fc" + "itx"))
            assertTrue("${e.assetFile} must not keep the legacy field case variant", !text.contains("Fc" + "itx"))
        }
    }

    @Test
    fun `all four restored layouts parse to models with expected rows keys and mapping`() {
        val packs = parseAll()
        assertEquals(4, packs.size)
        for ((pack, e) in packs.zip(expected)) {
            assertEquals(e.layoutId, pack.layoutId)
            assertEquals(e.displayName, pack.name)
            // 4 套均为顶层 default 主键盘（无 rime 子键盘），与 8 套的 rime.default 不同。
            assertEquals("default", pack.mainKeyboard)
            assertTrue("pack ${e.layoutId} must list both keyboards", pack.keyboards.contains("default"))
            assertTrue("pack ${e.layoutId} must list the second keyboard", pack.keyboards.contains("中文"))
            assertEquals(e.rows, pack.model.rows.size)
            assertEquals(e.keys, pack.model.keyCount)
            assertEquals(e.mapped, pack.mappedKeys)
            assertEquals(e.inert, pack.inertKeys)
            assertEquals(0, pack.skippedKeys)
            assertEquals(e.keys, pack.mappedKeys + pack.inertKeys + pack.skippedKeys)
        }
        // 合计：143 键，143 已映射，0 空操作，0 跳过。
        assertEquals(143, packs.sumOf { it.model.keyCount })
        assertEquals(143, packs.sumOf { it.mappedKeys })
        assertEquals(0, packs.sumOf { it.inertKeys })
        assertEquals(0, packs.sumOf { it.skippedKeys })
    }

    @Test
    fun `no restored layout has an inert key after both 123 fixes`() {
        // 七列／芝士／虎整句的 123 键是 LayoutSwitchKey，本批已接通数字板；
        // pack-default 的 123 键是 MacroKey（layer to → Number → numeric），
        // 已由基底接通。四套均无空操作键。
        for (pack in parseAll()) {
            val inert = pack.model.rows.flatten().filter { key ->
                key.tap is SkinAction.Command &&
                    (key.tap as SkinAction.Command).action == com.jobeen.hime.skin.model.WhitelistAction.NONE
            }
            if (pack.layoutId == "pack-default") {
                assertEquals("pack ${pack.layoutId} must have no inert keys", 0, inert.size)
            } else {
                assertEquals("pack ${pack.layoutId} must have no inert keys", 0, inert.size)
            }
        }
    }

    @Test
    fun `every restored pack builds key defs through the same builder as the live keyboard`() {
        for (pack in parseAll()) {
            val keyDefs = LayoutKeyDefBuilder.toKeyDefs(pack.model)
            assertEquals(pack.model.rows.size, keyDefs.size)
            assertEquals(pack.model.keyCount, keyDefs.sumOf { it.size })
            assertTrue("all rows must be non-empty for ${pack.layoutId}", keyDefs.all { it.isNotEmpty() })
            for (row in keyDefs) {
                for (def in row) {
                    val width = when (val a = def.appearance) {
                        is com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Text -> a.percentWidth
                        is com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.AltText -> a.percentWidth
                        else -> 0f
                    }
                    assertTrue("width must be in (0, 1) for ${pack.layoutId}: $width", width > 0f && width < 1f)
                }
            }
            val ids = keyDefs.flatten().mapNotNull { it.id }
            assertEquals(pack.model.keyCount, ids.size)
            assertTrue("ids must carry the pack layout id", ids.all { it.startsWith("${pack.layoutId}:K-") })
        }
    }

    /** 最小宏布局：单 MacroKey，tap 为 keys 数组给定的键对象（与 LayoutPackTest 同口径）。 */
    private fun parseMinimalTap(keysJson: String): LayoutPack {
        val json = """{"rime":{"default":[[{"type":"MacroKey","label":"A","tap":{"macro":[{"type":"tap","keys":$keysJson}]}}]]}}"""
        val result = LayoutPackReader.parse(json.toByteArray(Charsets.UTF_8), "x", "X", "x.json")
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack
    }

    @Test
    fun `unrecognized key names stay inert and raw punctuation maps`() {
        // 解析器不认 dollar/ampersand/bar（LayoutPackReader.mapKeyName L366-422 无此三名）：
        // 用这三名会使键变空操作，故转换保留原字符，走 L367 单字符分支。
        assertEquals(
            SkinAction.Command(com.jobeen.hime.skin.model.WhitelistAction.NONE),
            parseMinimalTap("""[{"key":"dollar"}]""").model.rows[0][0].tap,
        )
        assertEquals(
            SkinAction.Command(com.jobeen.hime.skin.model.WhitelistAction.NONE),
            parseMinimalTap("""[{"key":"ampersand"}]""").model.rows[0][0].tap,
        )
        assertEquals(
            SkinAction.Command(com.jobeen.hime.skin.model.WhitelistAction.NONE),
            parseMinimalTap("""[{"key":"bar"}]""").model.rows[0][0].tap,
        )
        assertEquals(SkinAction.Text("$"), parseMinimalTap("""[{"key":"$"}]""").model.rows[0][0].tap)
        assertEquals(SkinAction.Text("&"), parseMinimalTap("""[{"key":"&"}]""").model.rows[0][0].tap)
        assertEquals(SkinAction.Text("|"), parseMinimalTap("""[{"key":"|"}]""").model.rows[0][0].tap)
        // 标点 XKB 名按映射表进解析器（各取一例）。
        assertEquals(SkinAction.Text("!"), parseMinimalTap("""[{"key":"exclam"}]""").model.rows[0][0].tap)
        assertEquals(SkinAction.Text("#"), parseMinimalTap("""[{"key":"numbersign"}]""").model.rows[0][0].tap)
        assertEquals(SkinAction.Text("`"), parseMinimalTap("""[{"key":"grave"}]""").model.rows[0][0].tap)
        assertEquals(SkinAction.Text("~"), parseMinimalTap("""[{"key":"asciitilde"}]""").model.rows[0][0].tap)
    }

    @Test
    fun `hex two letter keys wire to their letter pairs`() {
        // 0x0100e100-0x0100e107 是虎整句18键中文板 8 个双字母键（QW/ER/YU/AS/FG/KL/ZX/VB）
        // 的自定义码（XKB 口径 = Unicode 私用区 U+E100-U+E107，无标准键名）；
        // 解析器按双字母键口径接线：点按喂双字母进组字，与连打两键等价。
        // 文件原样保留（码值仍在文件内），只改解析口径。
        val file = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/TextKeyboardLayout.虎整句18键.json")
        val text = file.readText(Charsets.UTF_8)
        for (i in 0..7) {
            assertTrue("hex key 0x0100e10$i must be preserved", text.contains("0x0100e10$i"))
        }
        val pairs = mapOf(
            "0x0100e100" to "qw",
            "0x0100e101" to "er",
            "0x0100e102" to "yu",
            "0x0100e103" to "as",
            "0x0100e104" to "fg",
            "0x0100e105" to "kl",
            "0x0100e106" to "zx",
            "0x0100e107" to "vb",
        )
        for ((code, letters) in pairs) {
            assertEquals(
                SkinAction.Text(letters),
                parseMinimalTap("""[{"key":"$code"}]""").model.rows[0][0].tap,
            )
        }
        // 真实文件中文板：25 键，25 已映射——123 键（LayoutSwitchKey）本批已接通数字板，
        // 无空操作；8 个双字母键的点按即双字母组字。
        val board = parseBoard("restored-huzhengju-18", "中文")
        assertEquals("中文", board.mainKeyboard)
        assertEquals(25, board.model.keyCount)
        assertEquals(25, board.mappedKeys)
        assertEquals(0, board.inertKeys)
        assertEquals(0, board.skippedKeys)
        val byLabel = board.model.rows.flatten().associateBy { it.label }
        for ((label, letters) in mapOf(
            "QW" to "qw",
            "ER" to "er",
            "YU" to "yu",
            "AS" to "as",
            "FG" to "fg",
            "KL" to "kl",
            "ZX" to "zx",
            "VB" to "vb",
        )) {
            assertEquals(SkinAction.Text(letters), byLabel.getValue(label).tap)
        }
        val inert = board.model.rows.flatten().filter { key ->
            key.tap is SkinAction.Command &&
                (key.tap as SkinAction.Command).action == com.jobeen.hime.skin.model.WhitelistAction.NONE
        }
        assertEquals("chinese board must have no inert keys after 123 maps to numeric", 0, inert.size)
        // 未知分板名：Fail，不静默回落主键盘。
        val unknown = LayoutPackReader.parse(
            file.readBytes(), "restored-huzhengju-18", "虎整句18键",
            "skin/bundled/layouts/TextKeyboardLayout.虎整句18键.json", keyboardName = "不存在",
        )
        assertTrue("expected Fail for unknown board, got $unknown", unknown is LayoutPackResult.Fail)
    }

    /** 解析真实文件指定分板（接线验证用；主键盘仍走默认口径）。 */
    private fun parseBoard(layoutId: String, board: String): LayoutPack {
        val file = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/TextKeyboardLayout.虎整句18键.json")
        val result = LayoutPackReader.parse(
            file.readBytes(), layoutId, "虎整句18键",
            "skin/bundled/layouts/TextKeyboardLayout.虎整句18键.json", keyboardName = board,
        )
        assertTrue("expected Ok for board $board, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack
    }
}
