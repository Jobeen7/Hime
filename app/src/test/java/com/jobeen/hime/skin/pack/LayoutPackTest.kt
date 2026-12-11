// SPDX-License-Identifier: GPL-3.0-only

package com.jobeen.hime.skin.pack

import com.jobeen.hime.data.merge.FeatureRegistry
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预置键盘布局包单测（F05b）：12 套真实文件逐套解析为 LayoutModel、
 * 逐套经 LayoutKeyDefBuilder 建键定义（与真机同一构建路径）、
 * 清单与资产一致、缺失／损坏诚实失败。只用主机 JVM，不触 Android 运行时。
 */
class LayoutPackTest {

    /** 源码树资产根（Gradle 工作目录两种可能，与风景资产测试同口径）。 */
    private fun assetsRoot(): File {
        val candidates = listOf(
            File("app/src/main/assets"),
            File("src/main/assets"),
        )
        return candidates.firstOrNull { File(it, "skin/bundled/layouts").isDirectory }
            ?: throw AssertionError("layout pack assets dir missing (tried $candidates)")
    }

    /** 清单顺序即 BUNDLED_LAYOUTS 顺序；行／键／映射数按真实文件实测值钉死。 */
    private val expected = listOf(
        PackExpect("layout_zhaohua.json", "pack-zhaohua", "朝花", 5, 33, 33, 0),
        PackExpect("layout_num26_t9.json", "pack-num26-t9", "数字行26+万象九键", 5, 46, 44, 2),
        PackExpect("layout_t9.json", "pack-t9", "九键布局", 4, 35, 35, 0),
        PackExpect("layout_9_18_26keys.json", "pack-9-18-26keys", "9+18+26键", 4, 36, 36, 0),
        PackExpect("layout_pulan.json", "pack-pulan", "普蓝", 4, 36, 34, 2),
        PackExpect("layout_shuicai.json", "pack-shuicai", "水彩", 4, 37, 35, 2),
        PackExpect("layout_26key.json", "pack-26key", "26键", 4, 44, 36, 8),
        PackExpect("layout_wanxiang_t9.json", "pack-wanxiang-t9", "万象九键", 4, 35, 35, 0),
        // 4 套恢复布局（#299 文件，登记项）：顶层 default 主键盘，非 rime.default。
        PackExpect("TextKeyboardLayout.七列键盘.json", "pack-qilie", "七列键盘", 5, 33, 33, 0, "default"),
        PackExpect("TextKeyboardLayout.芝士.json", "pack-zhishi", "芝士", 4, 33, 33, 0, "default"),
        PackExpect("TextKeyboardLayout.虎整句18键.json", "pack-huzhengju-18", "虎整句18键", 4, 33, 33, 0, "default"),
        // m-9：企鹅布局补登记（旧节点词表，顶层 default 单键盘，34 键；
        // ?123 层切换键本批已接通数字板，无空操作；行／键／映射数按真实文件实测值钉死）。
        PackExpect("TextKeyboardLayout.企鹅.json", "pack-qie", "企鹅", 4, 34, 34, 0, "default"),
        PackExpect("default.json", "pack-default", "default", 5, 44, 44, 0, "default"),
    )

    private data class PackExpect(
        val assetFile: String,
        val layoutId: String,
        val displayName: String,
        val rows: Int,
        val keys: Int,
        val mapped: Int,
        val inert: Int,
        val mainKeyboard: String = "rime.default",
    )

    private fun parseAll(): List<LayoutPack> = expected.map { e ->
        val file = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/${e.assetFile}")
        assertTrue("${e.assetFile} must exist", file.isFile)
        val result = LayoutPackReader.parse(file.readBytes(), e.layoutId, e.displayName, "skin/bundled/layouts/${e.assetFile}")
        assertTrue("expected Ok for ${e.assetFile}, got $result", result is LayoutPackResult.Ok)
        (result as LayoutPackResult.Ok).pack
    }

    @Test
    fun `registry lists exactly thirteen packs with unique ids files and names`() {
        assertEquals(13, LayoutPackStore.BUNDLED_LAYOUTS.size)
        assertEquals(expected.map { it.assetFile }, LayoutPackStore.BUNDLED_LAYOUTS.map { it.assetFile })
        assertEquals(expected.map { it.layoutId }, LayoutPackStore.BUNDLED_LAYOUTS.map { it.layoutId })
        assertEquals(expected.map { it.displayName }, LayoutPackStore.BUNDLED_LAYOUTS.map { it.displayName })
        for (entry in LayoutPackStore.BUNDLED_LAYOUTS) {
            // 资产文件名不必 ASCII：4 套恢复布局沿用来源文件名原样（含中文），
            assertTrue("asset file must be a single path segment: ${entry.assetFile}", !entry.assetFile.contains('/') && entry.assetFile.isNotEmpty())
            assertTrue("asset file must contain no control characters: ${entry.assetFile}", entry.assetFile.none { it.code < 0x20 })
            assertTrue("layout id must use pack- prefix: ${entry.layoutId}", entry.layoutId.startsWith("pack-"))
        }
        assertEquals(13, LayoutPackStore.BUNDLED_LAYOUTS.map { it.layoutId }.toSet().size)
        assertEquals(13, LayoutPackStore.BUNDLED_LAYOUTS.map { it.assetFile }.toSet().size)
    }

    @Test
    fun `all thirteen assets exist in the source tree and none is missing`() {
        assertTrue(LayoutPackStore.missingInSourceTree(assetsRoot()).isEmpty())
        for (entry in LayoutPackStore.BUNDLED_LAYOUTS) {
            val file = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/${entry.assetFile}")
            assertTrue("${entry.assetFile} must exist", file.isFile)
            assertTrue("${entry.assetFile} must be non-empty", file.length() > 0)
        }
        val popup = File(assetsRoot(), LayoutPackStore.POPUP_PRESET_ASSET)
        assertTrue("popup_preset.json must exist", popup.isFile)
        assertTrue("popup_preset.json must be non-empty", popup.length() > 0)
        // 空目录下 13 套 + 弹出定义全报缺失，不静默当作齐全。
        val empty = File(System.getProperty("java.io.tmpdir"), "hime-f05b-empty-${System.nanoTime()}").apply { mkdirs() }
        try {
            assertEquals(14, LayoutPackStore.missingInSourceTree(empty).size)
        } finally {
            empty.delete()
        }
    }

    @Test
    fun `all thirteen packs parse to models with expected rows keys and mapping`() {
        val packs = parseAll()
        assertEquals(13, packs.size)
        for ((pack, e) in packs.zip(expected)) {
            assertEquals(e.layoutId, pack.layoutId)
            assertEquals(e.displayName, pack.name)
            assertEquals(e.mainKeyboard, pack.mainKeyboard)
            assertEquals(e.rows, pack.model.rows.size)
            assertEquals(e.keys, pack.model.keyCount)
            assertEquals(e.mapped, pack.mappedKeys)
            assertEquals(e.inert, pack.inertKeys)
            assertEquals(0, pack.skippedKeys)
            assertEquals(e.keys, pack.mappedKeys + pack.inertKeys + pack.skippedKeys)
            assertTrue("pack ${e.layoutId} must list its keyboards", pack.keyboards.contains(e.mainKeyboard))
        }
        // 合计：479 键，465 已映射，14 空操作（层切换／应用动作未接），0 跳过。
        // （staging 合计 479／456／23，本批 ?123／123 接通数字板使 9 套各
        // +1 已映射／-1 空操作，含 E2 补登记的企鹅，两边并集重算。）
        assertEquals(479, packs.sumOf { it.model.keyCount })
        assertEquals(465, packs.sumOf { it.mappedKeys })
        assertEquals(14, packs.sumOf { it.inertKeys })
        assertEquals(0, packs.sumOf { it.skippedKeys })
    }

    @Test
    fun `every pack builds key defs through the same builder as the live keyboard`() {
        for (pack in parseAll()) {
            val keyDefs = LayoutKeyDefBuilder.toKeyDefs(pack.model)
            assertEquals(pack.model.rows.size, keyDefs.size)
            assertEquals(pack.model.keyCount, keyDefs.sumOf { it.size })
            assertTrue("all rows must be non-empty for ${pack.layoutId}", keyDefs.all { it.isNotEmpty() })
            // 宽度：行内归一后每键占 (0, 1)，不留 0 宽／超宽键。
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
            // 逻辑 ID 全唯一（layoutId + 行列稳定号），且无空 id。
            val ids = keyDefs.flatten().mapNotNull { it.id }
            assertEquals(pack.model.keyCount, ids.size)
            assertTrue("ids must carry the pack layout id", ids.all { it.startsWith("${pack.layoutId}:K-") })
        }
    }

    @Test
    fun `space key takes the remaining row width instead of collapsing`() {
        // 九键布局底行：固定键 0.15+0.1+0.1+0.1+0.15，空格弹性键应占剩余 0.4。
        val pack = parseAll().first { it.layoutId == "pack-t9" }
        val bottomRow = pack.model.rows.last()
        val space = bottomRow.first { it.label == "空格" }
        assertEquals(0.4, space.widthWeight, 0.001)
        assertTrue("space must be the widest key in its row", space.widthWeight > bottomRow.filter { it !== space }.maxOf { it.widthWeight })
    }

    @Test
    fun `popup preset parses with expected entries`() {
        val file = File(assetsRoot(), LayoutPackStore.POPUP_PRESET_ASSET)
        val preset = LayoutPackReader.parsePopupPreset(file.readBytes())
        assertNotNull(preset)
        val p = requireNotNull(preset)
        assertEquals(112, p.size)
        assertEquals(listOf("¡"), p["!"])
        assertEquals(listOf("¿", "‽"), p["?"])
        assertEquals(listOf("¢", "€", "£", "¥", "₹", "₽", "₺", "₩", "₱", "₿"), p["\$"])
    }

    @Test
    fun `reader fails honestly on bad input`() {
        val empty = LayoutPackReader.parse(ByteArray(0), "x", "X", "x.json")
        assertTrue(empty is LayoutPackResult.Fail)
        val garbage = LayoutPackReader.parse("not json".toByteArray(Charsets.UTF_8), "x", "X", "x.json")
        assertTrue(garbage is LayoutPackResult.Fail)
        val noKeyboard = LayoutPackReader.parse("{}".toByteArray(Charsets.UTF_8), "x", "X", "x.json")
        assertTrue(noKeyboard is LayoutPackResult.Fail)
        val emptyRime = LayoutPackReader.parse(
            """{"rime": {}}""".toByteArray(Charsets.UTF_8), "x", "X", "x.json",
        )
        assertTrue(emptyRime is LayoutPackResult.Fail)
        val emptyLayout = LayoutPackReader.parse(
            """{"rime": {"default": []}}""".toByteArray(Charsets.UTF_8), "x", "X", "x.json",
        )
        assertTrue(emptyLayout is LayoutPackResult.Fail)
        val oversize = LayoutPackReader.parse(ByteArray(LayoutPackReader.MAX_BYTES + 1), "x", "X", "x.json")
        assertTrue(oversize is LayoutPackResult.Fail)
        assertNull(LayoutPackReader.parsePopupPreset(ByteArray(0)))
        assertNull(LayoutPackReader.parsePopupPreset("[]".toByteArray(Charsets.UTF_8)))
        assertNull(LayoutPackReader.parsePopupPreset("""{"a": "not-an-array"}""".toByteArray(Charsets.UTF_8)))
        assertNull(LayoutPackReader.parsePopupPreset("""{"a": [1]}""".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun `registry gates the pack feature as preview`() {
        val entry = FeatureRegistry.entries.firstOrNull { it.id == "layout_packs" }
        assertNotNull(entry)
        assertEquals(FeatureRegistry.Status.PREVIEW, entry!!.status)
        assertEquals(FeatureRegistry.Category.LAYOUT, entry.category)
    }

    /** 最小宏布局：单 MacroKey，tap 为 keys 数组给定的键对象。 */
    private fun parseMinimalTap(keysJson: String): LayoutPack {
        val json = """{"rime":{"default":[[{"type":"MacroKey","label":"A","tap":{"macro":[{"type":"tap","keys":$keysJson}]}}]]}}"""
        val result = LayoutPackReader.parse(json.toByteArray(Charsets.UTF_8), "x", "X", "x.json")
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack
    }

    @Test
    fun `legacy key still loads and maps identically to the new key`() {
        // S6 旧文件兼容：旧键名单字段兜底读取，宏不得静默失效。
        val legacy = parseMinimalTap("""[{"legacy":"A"}]""")
        val current = parseMinimalTap("""[{"key":"A"}]""")
        assertEquals(current.model, legacy.model)
        assertEquals(SkinAction.Text("A"), current.model.rows[0][0].tap)
        assertEquals(SkinAction.Text("A"), legacy.model.rows[0][0].tap)
        // 多键宏、具名键、小键盘键均走同一别名口径。
        assertEquals(
            SkinAction.Combine(listOf(SkinAction.Text("/"), SkinAction.Text("Y"))),
            parseMinimalTap("""[{"legacy":"slash"},{"legacy":"Y"}]""").model.rows[0][0].tap,
        )
        assertEquals(SkinAction.Text(","), parseMinimalTap("""[{"legacy":"comma"}]""").model.rows[0][0].tap)
        assertEquals(SkinAction.Text("1"), parseMinimalTap("""[{"key":"KP_1"}]""").model.rows[0][0].tap)
        // 新旧同在时新键优先。
        assertEquals(SkinAction.Text("B"), parseMinimalTap("""[{"key":"B","legacy":"A"}]""").model.rows[0][0].tap)
    }

    @Test
    fun `bundled layouts use the new key`() {
        // S6 改名一次改全：内置布局不得残留旧键名。企鹅是旧节点词表
        //（全 AlphabetKey/main/alt，文件里零 "key" 字段，读器直接
        // 支持）——它从未用过新旧任一键名，不适用本断言；其解析
        // 覆盖由 parseAll 钉死。其余 12 套（含另 3 套旧词表恢复布局，
        // 它们经 MacroKey 步骤含 "key"）照常断言。
        val oldVocabularyWithoutKey = setOf("TextKeyboardLayout.企鹅.json")
        for (e in expected) {
            if (e.assetFile in oldVocabularyWithoutKey) continue
            val file = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/${e.assetFile}")
            val text = file.readText(Charsets.UTF_8)
            assertTrue("${e.assetFile} must use the new key", text.contains("\"key\""))
        }
    }

    /** 最小包 + 顶层总高分档字段（D 项）：四档一次给全／缺省／越界。 */
    private fun parsePackWithHeights(heightsJson: String): LayoutPack {
        val json = """{"heightPercent":100.0$heightsJson,"rime":{"default":[[{"type":"MacroKey","label":"A","tap":{"macro":[{"type":"tap","keys":[{"key":"A"}]}]}}]]}}"""
        val result = LayoutPackReader.parse(json.toByteArray(Charsets.UTF_8), "x", "X", "x.json")
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack
    }

    @Test fun `pack top-level height tiers parse into the model`() {
        val pack = parsePackWithHeights(
            """, "heightPercentLandscape":80.0, "heightPercentTablet":140.0, "heightPercentTabletLandscape":120.0""",
        )
        assertEquals(100.0, pack.model.heightPercent!!, 1e-9)
        assertEquals(80.0, pack.model.heightPercentLandscape!!, 1e-9)
        assertEquals(140.0, pack.model.heightPercentTablet!!, 1e-9)
        assertEquals(120.0, pack.model.heightPercentTabletLandscape!!, 1e-9)
    }

    @Test fun `pack height tiers out of range are ignored with a note`() {
        val pack = parsePackWithHeights(
            """, "heightPercentLandscape":250.0, "heightPercentTablet":10.0, "heightPercentTabletLandscape":201.0""",
        )
        assertEquals(100.0, pack.model.heightPercent!!, 1e-9)
        assertNull(pack.model.heightPercentLandscape)
        assertNull(pack.model.heightPercentTablet)
        assertNull(pack.model.heightPercentTabletLandscape)
        assertTrue(pack.notes.any { it.contains("heightPercentLandscape") })
        assertTrue(pack.notes.any { it.contains("heightPercentTablet") })
    }

    @Test fun `bundled packs carry no height tiers`() {
        // 12 套内置布局不写总高：旧行为不变，总高走 App 设置。
        for (pack in parseAll()) {
            assertNull(pack.model.heightPercent)
            assertNull(pack.model.heightPercentLandscape)
            assertNull(pack.model.heightPercentTablet)
            assertNull(pack.model.heightPercentTabletLandscape)
        }
    }

    // ---- aux_bar 左侧栏（14 键）：按名取分键盘，栏进模型 ----

    /** 14 键分键盘（H 形：rime.<模式> 对象，__meta__.aux_bar + default 行数组）。 */
    private fun fourteenKeyJson(): String = """{"rime":{
        "default":[[{"type":"AlphabetKey","main":"q","weight":0.1}]],
        "wanxiang_14key":{"__meta__":{"aux_bar":{"position":"left","size_percent":12}},
        "default":[[{"type":"AlphabetKey","main":"q","weight":0.2}]]}
    }}"""

    private fun parseNamed(json: String, keyboardName: String): LayoutPack {
        val result = LayoutPackReader.parse(
            json.toByteArray(Charsets.UTF_8), "x", "X", "x.json", keyboardName = keyboardName,
        )
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack
    }

    /** 真实文件字节 + 分键盘名解析（keyboardName 为 null 时取主键盘）。 */
    private fun parseNamedBytes(bytes: ByteArray, keyboardName: String?): LayoutPack {
        val result = LayoutPackReader.parse(bytes, "x", "X", "x.json", keyboardName = keyboardName)
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack
    }

    @Test fun `switch keys map to numeric primary resume and symbol boards`() {
        // 研究报告 §4 定论（方案 A）：?123/123 → 数字板；ABC → 回主键盘；
        // 返回 → ResumeAction；6 个 Symbol 键仍切符号板（防回归，位置同 #319）。
        val numeric = SkinAction.KeyboardType("numeric")
        val symbolic = SkinAction.KeyboardType("symbolic")
        val primary = SkinAction.Command(WhitelistAction.RETURN_PRIMARY_KEYBOARD)
        val resume = SkinAction.Command(WhitelistAction.RESUME)
        val multi = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/layout_9_18_26keys.json").readBytes()
        // 6 个 Symbol 键（防回归）。
        val t9aux = parseNamedBytes(multi, "wanxiang_t9")
        assertEquals("符", t9aux.model.auxBar!!.keys[3].label)
        assertEquals(symbolic, t9aux.model.auxBar!!.keys[3].tap)
        val t15 = parseNamedBytes(multi, "wanxiang_15key")
        assertEquals("符", t15.model.auxBar!!.keys[7].label)
        assertEquals(symbolic, t15.model.auxBar!!.keys[7].tap)
        val k14 = parseNamedBytes(multi, "wanxiang_14key")
        assertEquals("符号", k14.model.rows[4][0].label)
        assertEquals(symbolic, k14.model.rows[4][0].tap)
        val k17 = parseNamedBytes(multi, "wanxiang_17key")
        assertEquals("符号", k17.model.rows[4][0].label)
        assertEquals(symbolic, k17.model.rows[4][0].tap)
        val numericBoard = parseNamedBytes(multi, "数字")
        assertEquals("符号", numericBoard.model.rows[0][0].label)
        assertEquals(symbolic, numericBoard.model.rows[0][0].tap)
        val shuicai = parseAll().first { it.layoutId == "pack-shuicai" }
        assertEquals("符", shuicai.model.rows[3][2].label)
        assertEquals(symbolic, shuicai.model.rows[3][2].tap)
        // ?123 主键盘行键 → 数字板（26 键的 label 带首尾空格，断言原值以锁定 trim）。
        val main = parseNamedBytes(multi, null)
        assertEquals("?123", main.model.rows[3][0].label)
        assertEquals(numeric, main.model.rows[3][0].tap)
        val num26t9Bytes = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/layout_num26_t9.json").readBytes()
        val num26t9 = parseNamedBytes(num26t9Bytes, null)
        assertEquals("?123", num26t9.model.rows[4][0].label)
        assertEquals(numeric, num26t9.model.rows[4][0].tap)
        val t9Bytes = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/layout_t9.json").readBytes()
        val t9 = parseNamedBytes(t9Bytes, null)
        assertEquals("?123", t9.model.rows[3][0].label)
        assertEquals(numeric, t9.model.rows[3][0].tap)
        val key26Bytes = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/layout_26key.json").readBytes()
        val key26 = parseNamedBytes(key26Bytes, null)
        assertEquals(" ?123 ", key26.model.rows[3][1].label)
        assertEquals(numeric, key26.model.rows[3][1].tap)
        val wanxiangBytes = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/layout_wanxiang_t9.json").readBytes()
        val wanxiang = parseNamedBytes(wanxiangBytes, null)
        assertEquals("?123", wanxiang.model.rows[3][0].label)
        assertEquals(numeric, wanxiang.model.rows[3][0].tap)
        // 123 主键盘行键 → 数字板（与 ?123 同槽位同意图）。
        assertEquals("123", k14.model.rows[4][1].label)
        assertEquals(numeric, k14.model.rows[4][1].tap)
        val qilieBytes = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/TextKeyboardLayout.七列键盘.json").readBytes()
        val qilie = parseNamedBytes(qilieBytes, null)
        assertEquals("123", qilie.model.rows[4][0].label)
        assertEquals(numeric, qilie.model.rows[4][0].tap)
        val zhishiBytes = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/TextKeyboardLayout.芝士.json").readBytes()
        val zhishi = parseNamedBytes(zhishiBytes, null)
        assertEquals("123", zhishi.model.rows[3][0].label)
        assertEquals(numeric, zhishi.model.rows[3][0].tap)
        val huzhengjuBytes = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/TextKeyboardLayout.虎整句18键.json").readBytes()
        val huzhengju = parseNamedBytes(huzhengjuBytes, null)
        assertEquals("123", huzhengju.model.rows[3][0].label)
        assertEquals(numeric, huzhengju.model.rows[3][0].tap)
        // aux_bar 里的 ?123 → 数字板（经 toSidePanelDefs 产 SwitchKeyboardTypeAction）。
        val num26t9Aux = parseNamedBytes(num26t9Bytes, "wanxiang_t9")
        assertEquals("?123", num26t9Aux.model.auxBar!!.keys[3].label)
        assertEquals(numeric, num26t9Aux.model.auxBar!!.keys[3].tap)
        val wanxiangAux = parseNamedBytes(wanxiangBytes, "万象九键")
        assertEquals("?123", wanxiangAux.model.auxBar!!.keys[3].label)
        assertEquals(numeric, wanxiangAux.model.auxBar!!.keys[3].tap)
        // ABC → 回主键盘（不走 RETURN_LAST，见研究报告 §4.2 边角推演）。
        val pulanBytes = File(assetsRoot(), "${LayoutPackStore.LAYOUT_ASSET_DIR}/layout_pulan.json").readBytes()
        val pulanEditor = parseNamedBytes(pulanBytes, "editor")
        assertEquals("ABC", pulanEditor.model.rows[3][0].label)
        assertEquals(primary, pulanEditor.model.rows[3][0].tap)
        val pulanTextEditor = parseNamedBytes(pulanBytes, "text_editor")
        assertEquals("ABC", pulanTextEditor.model.rows[0][0].label)
        assertEquals(primary, pulanTextEditor.model.rows[0][0].tap)
        // num26_t9 的 ABC 在顶层对象形 数字/default（selectKeyboard 不取该形），
        // 键对象原文照抄，仅把位置改挂到 rime.数字 对象形下解析。
        val num26t9AbcJson = """{"rime":{"数字":{"default":[[{"type":"LayoutSwitchKey","label":"ABC","subLabel":"Text","weight":0.15}]]}}}"""
        val num26t9Abc = parseNamed(num26t9AbcJson, "数字")
        assertEquals("ABC", num26t9Abc.model.rows[0][0].label)
        assertEquals(primary, num26t9Abc.model.rows[0][0].tap)
        // 返回 → ResumeAction（与出厂数字板返回键同动作）。
        assertEquals("返回", numericBoard.model.rows[3][0].label)
        assertEquals(resume, numericBoard.model.rows[3][0].tap)
    }

    @Test fun `named keyboard parses aux bar with default symbols`() {
        val pack = parseNamed(fourteenKeyJson(), "wanxiang_14key")
        assertEquals("rime.wanxiang_14key", pack.mainKeyboard)
        assertTrue(pack.keyboards.contains("rime.wanxiang_14key"))
        assertEquals(1, pack.model.rows.size)
        val bar = pack.model.auxBar
        assertNotNull(bar)
        assertEquals("left", bar!!.position)
        assertEquals(12.0, bar.sizePercent, 1e-9)
        assertEquals(listOf("，", "。", "？", "！", "、", "：", "；"), bar.keys.map { it.label })
    }

    @Test fun `named keyboard parses explicit aux bar keys`() {
        val json = """{"rime":{"wanxiang_t9":{
            "__meta__":{"aux_bar":{"position":"left","size_percent":18.0,"keys":[
                {"displayText":"?","label":"？","type":"MacroKey","tap":{"macro":[{"type":"tap","keys":[{"key":"question"}]}]}},
                {"displayText":"!","label":"!","type":"MacroKey","tap":{"macro":[{"type":"tap","keys":[{"key":"exclam"}]}]}},
                {"type":"LayoutSwitchKey","label":"符","subLabel":"Symbol"}
            ]}},
            "default":[[{"type":"AlphabetKey","main":"a","weight":0.1}]]
        }}}"""
        val pack = parseNamed(json, "wanxiang_t9")
        val bar = pack.model.auxBar
        assertNotNull(bar)
        assertEquals(18.0, bar!!.sizePercent, 1e-9)
        assertEquals(listOf("?", "!", "符"), bar.keys.map { it.label })
        assertEquals(SkinAction.Text("?"), bar.keys[0].tap)
        assertEquals(SkinAction.Text("!"), bar.keys[1].tap)
        // 符键切符号板：subLabel == "Symbol" 的 LayoutSwitchKey 改产 KeyboardType("symbolic")。
        assertEquals(SkinAction.KeyboardType("symbolic"), bar.keys[2].tap)
    }

    @Test fun `main keyboard without aux bar meta parses with null aux bar`() {
        val result = LayoutPackReader.parse(
            fourteenKeyJson().toByteArray(Charsets.UTF_8), "x", "X", "x.json",
        )
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        val pack = (result as LayoutPackResult.Ok).pack
        assertEquals("rime.default", pack.mainKeyboard)
        assertNull(pack.model.auxBar)
    }

    /** 最小单键布局：单 MacroKey／SpaceKey，便于直读四向滑动字段。 */
    private fun parseMinimalKey(json: String): LayoutKeyModel {
        val wrapped = """{"rime":{"default":[[$json]]}}"""
        val result = LayoutPackReader.parse(wrapped.toByteArray(Charsets.UTF_8), "x", "X", "x.json")
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack.model.rows[0][0]
    }

    @Test
    fun `swipeUp key maps to swipe-up action and wins over legacy swipe`() {
        val tapA = """{"macro":[{"type":"tap","keys":[{"key":"A"}]}]}"""
        val tapB = """{"macro":[{"type":"tap","keys":[{"key":"B"}]}]}"""
        // 新键名 swipeUp 直读。
        val up = parseMinimalKey("""{"type":"MacroKey","label":"q","tap":$tapA,"swipeUp":$tapB}""")
        assertEquals(SkinAction.Text("B"), up.swipeUp)
        // 旧键名 swipe 仍作上滑回落。
        val legacy = parseMinimalKey("""{"type":"MacroKey","label":"q","tap":$tapA,"swipe":$tapB}""")
        assertEquals(SkinAction.Text("B"), legacy.swipeUp)
        // 两键同在时 swipeUp 优先。
        val both = parseMinimalKey("""{"type":"MacroKey","label":"q","tap":$tapA,"swipe":$tapA,"swipeUp":$tapB}""")
        assertEquals(SkinAction.Text("B"), both.swipeUp)
        // 四向：左右滑直读。
        val fourWay = parseMinimalKey(
            """{"type":"MacroKey","label":"q","tap":$tapA,"swipeLeft":{"macro":[{"type":"text","text":"<"}]},"swipeRight":{"macro":[{"type":"text","text":">"}]}}""",
        )
        assertEquals(SkinAction.Text("<"), fourWay.swipeLeft)
        assertEquals(SkinAction.Text(">"), fourWay.swipeRight)
        // 空格键同样接上滑（与慢滑移光标共存，见 BaseKeyboard 双声明调和）。
        val space = parseMinimalKey("""{"type":"SpaceKey","swipeUp":$tapB}""")
        assertEquals(SkinAction.Text("B"), space.swipeUp)
    }

    /** 最小 layer 宏布局：单 MacroKey，tap 为单步 layer 宏（mode/target 给定）。 */
    private fun parseMinimalLayer(mode: String, target: String): LayoutKeyModel {
        val json = """{"rime":{"default":[[{"type":"MacroKey","label":"A","tap":{"macro":[{"type":"layer","mode":"$mode","target":"$target"}]}}]]}}"""
        val result = LayoutPackReader.parse(json.toByteArray(Charsets.UTF_8), "x", "X", "x.json")
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack.model.rows[0][0]
    }

    @Test
    fun `chinese layer targets map to factory keyboards`() {
        // 研究报告 §3.1：14 个中文目标按同名键盘内容翻成出厂类型／回主键盘。
        // 数字板。
        assertEquals(SkinAction.KeyboardType("numeric"), parseMinimalLayer("to", "数字").tap)
        assertEquals(SkinAction.KeyboardType("numeric"), parseMinimalLayer("to", "[公共] 数字键盘").tap)
        assertEquals(SkinAction.KeyboardType("numeric"), parseMinimalLayer("to", "Number").tap)
        assertEquals(SkinAction.KeyboardType("numeric"), parseMinimalLayer("to", "rime:数字").tap)
        // 符号板。
        assertEquals(SkinAction.KeyboardType("symbolic"), parseMinimalLayer("to", "符号").tap)
        assertEquals(SkinAction.KeyboardType("symbolic"), parseMinimalLayer("to", "[公共] 中符键盘").tap)
        assertEquals(SkinAction.KeyboardType("symbolic"), parseMinimalLayer("to", "[公共] 英符键盘").tap)
        assertEquals(SkinAction.KeyboardType("symbolic"), parseMinimalLayer("to", "[公共] symbol 键盘").tap)
        assertEquals(SkinAction.KeyboardType("symbolic"), parseMinimalLayer("to", "symbol").tap)
        // 表情板。
        assertEquals(SkinAction.KeyboardType("emojis"), parseMinimalLayer("to", "表情").tap)
        // 回主键盘（㞢／九键与 #320 的 ABC 同理：label 命名目的地）。
        assertEquals(
            SkinAction.Command(WhitelistAction.RETURN_PRIMARY_KEYBOARD),
            parseMinimalLayer("to", "rime").tap,
        )
        assertEquals(
            SkinAction.Command(WhitelistAction.RETURN_PRIMARY_KEYBOARD),
            parseMinimalLayer("to", "rime:中文九键").tap,
        )
        // 全 26 键板。
        assertEquals(SkinAction.KeyboardType("alphabetic"), parseMinimalLayer("to", "full_26").tap)
        assertEquals(SkinAction.KeyboardType("alphabetic"), parseMinimalLayer("to", "临时26").tap)
    }

    @Test
    fun `osl layer targets reuse the to mapping`() {
        // 方案 A：osl（一次层）复用同一张目标表；Hime 无一次层机制，
        // 按 "to" 处理即变粘性切换（符号／表情板均有返回路径）。
        assertEquals(SkinAction.KeyboardType("symbolic"), parseMinimalLayer("osl", "符号").tap)
        assertEquals(SkinAction.KeyboardType("emojis"), parseMinimalLayer("osl", "表情").tap)
        assertEquals(SkinAction.KeyboardType("numeric"), parseMinimalLayer("osl", "数字").tap)
    }

    @Test
    fun `unmappable layer targets stay inert`() {
        // 研究报告 §3.2：无等价板／无板可渲的目标留死，不接错板。
        // 注意目标原文即“编缉”（错字），不要改成“编辑”。
        val none = SkinAction.Command(WhitelistAction.NONE)
        assertEquals(none, parseMinimalLayer("to", "常用语").tap)
        assertEquals(none, parseMinimalLayer("to", "编缉").tap)
        assertEquals(none, parseMinimalLayer("to", "test").tap)
        assertEquals(none, parseMinimalLayer("to", "[公共] symbol 键盘 2").tap)
        assertEquals(none, parseMinimalLayer("osl", "常用语").tap)
    }

    @Test
    fun `shipped packs wire their dead 123 keys to the number board`() {
        // 4 个死点按（研究报告 §2.2）：主键盘 123/?123 键的点按宏
        // 是单步 layer（to → Number／数字／[公共] 数字键盘）。
        val packs = parseAll()
        val default = packs.first { it.layoutId == "pack-default" }
        assertEquals("123", default.model.rows[4][0].label)
        assertEquals(SkinAction.KeyboardType("numeric"), default.model.rows[4][0].tap)
        val pulan = packs.first { it.layoutId == "pack-pulan" }
        assertEquals("?123", pulan.model.rows[3][0].label)
        assertEquals(SkinAction.KeyboardType("numeric"), pulan.model.rows[3][0].tap)
        val shuicai = packs.first { it.layoutId == "pack-shuicai" }
        assertEquals("?123", shuicai.model.rows[3][0].label)
        assertEquals(SkinAction.KeyboardType("numeric"), shuicai.model.rows[3][0].tap)
        val zhaohua = packs.first { it.layoutId == "pack-zhaohua" }
        assertEquals("123", zhaohua.model.rows[4][0].label.trim())
        assertEquals(SkinAction.KeyboardType("numeric"), zhaohua.model.rows[4][0].tap)
    }

    @Test
    fun `shipped packs keep their swipeUp actions`() {
        // 水彩与 9+18+26 键的 rime.default 用 swipeUp 键名写上滑；
        // 读不到该键名时 27+22 个上滑动作会静默丢失。
        val packs = parseAll()
        val shuicai = packs.first { it.layoutId == "pack-shuicai" }
        val q = shuicai.model.rows[0].first { it.label == "q" }
        assertEquals(SkinAction.Text("1"), q.swipeUp)
        val multi = packs.first { it.layoutId == "pack-9-18-26keys" }
        val bigQ = multi.model.rows[0].first { it.label == "Q" }
        assertEquals(SkinAction.Text("1"), bigQ.swipeUp)
    }
}
