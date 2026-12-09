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
        RestoredExpect("TextKeyboardLayout.七列键盘.json", "pack-qilie", "七列键盘", 5, 33, 32, 1),
        RestoredExpect("TextKeyboardLayout.芝士.json", "pack-zhishi", "芝士", 4, 33, 32, 1),
        RestoredExpect("TextKeyboardLayout.虎整句18键.json", "pack-huzhengju-18", "虎整句18键", 4, 33, 32, 1),
        RestoredExpect("default.json", "pack-default", "default", 5, 44, 43, 1),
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
            assertTrue("${e.assetFile} must not keep the legacy field", !text.contains("fcitx"))
            assertTrue("${e.assetFile} must not keep the legacy field case variant", !text.contains("Fcitx"))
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
        // 合计：143 键，139 已映射，4 空操作，0 跳过。
        assertEquals(143, packs.sumOf { it.model.keyCount })
        assertEquals(139, packs.sumOf { it.mappedKeys })
        assertEquals(4, packs.sumOf { it.inertKeys })
        assertEquals(0, packs.sumOf { it.skippedKeys })
    }

    @Test
    fun `the only inert key in each restored layout is the 123 key`() {
        for (pack in parseAll()) {
            val inert = pack.model.rows.flatten().filter { key ->
                key.tap is SkinAction.Command &&
                    (key.tap as SkinAction.Command).action == com.jobeen.hime.skin.model.WhitelistAction.NONE
            }
            assertEquals(1, inert.size)
            assertEquals("123", inert.single().label)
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
    fun `hex two letter keys are preserved in file and stay inert`() {
        // 0x0100e100-0x0100e107 是虎整句18键中文板 8 个双字母键（QW/ER/YU/AS/FG/KL/ZX/VB）
        // 的自定义码（XKB 口径 = Unicode 私用区 U+E100-U+E107，无标准键名）；
        // 解析器无映射，文件原样保留、键显示为空操作，不删、不猜；待父级定 18 键接线。
        val file = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/TextKeyboardLayout.虎整句18键.json")
        val text = file.readText(Charsets.UTF_8)
        for (i in 0..7) {
            assertTrue("hex key 0x0100e10$i must be preserved", text.contains("0x0100e10$i"))
        }
        assertEquals(
            SkinAction.Command(com.jobeen.hime.skin.model.WhitelistAction.NONE),
            parseMinimalTap("""[{"key":"0x0100e100"}]""").model.rows[0][0].tap,
        )
    }
}
