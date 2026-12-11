// SPDX-License-Identifier: GPL-3.0-only

package com.jobeen.hime.skin.pack

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 读器 `ellipsis` 映射（TDD：先写失败测试再写实现）：
 * `mapKeyName` 此前全表无 `ellipsis` 条目，`...` 的 tap 落空为
 * Command(NONE) → NoOpAction，JSON 路由（GenericLayoutKeyboard）下
 * wanxiang_15key 的 `...` 键点按无反应。修后 `...` 解析为 Text("...")，
 * 经 toSidePanelDefs 为 CommitAction("...")。
 * 只测解析与纯映射，不建键盘视图（本模块单测无 Robolectric，
 * 与 T14AuxBarWiringTest 同口径）。
 */
class EllipsisMappingTest {

    /** 源码树资产根（与 LayoutPackTest 同口径）。 */
    private fun assetsRoot(): File {
        val candidates = listOf(
            File("app/src/main/assets"),
            File("src/main/assets"),
        )
        return candidates.firstOrNull { File(it, "skin/bundled/layouts").isDirectory }
            ?: throw AssertionError("layout pack assets dir missing (tried $candidates)")
    }

    /** 真实 JSON 里的 wanxiang_15key 模型（与 modelForKeyboard 同解析口径）。 */
    private fun wanxiang15Model(): LayoutModel {
        val file = File(assetsRoot(), "skin/bundled/layouts/layout_9_18_26keys.json")
        assertTrue("layout_9_18_26keys.json must exist", file.isFile)
        val result = LayoutPackReader.parse(
            file.readBytes(),
            "pack-9-18-26keys",
            "9+18+26键",
            "skin/bundled/layouts/layout_9_18_26keys.json",
            keyboardName = "wanxiang_15key",
        )
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack.model
    }

    private fun pressAction(def: KeyDef): KeyboardAction =
        def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single().action

    private fun label(def: KeyDef): String =
        (def.appearance as KeyDef.Appearance.Text).displayText

    @Test
    fun wanxiang15AuxBar_ellipsisKeyParsesToText() {
        val bar = wanxiang15Model().auxBar
        assertTrue("wanxiang_15key model must have an aux bar", bar != null)
        assertEquals(
            listOf("，", "。", "？", "！", "：", "~", "...", "符"),
            bar!!.keys.map { it.label },
        )
        // “...”键的 tap 是 Text("...")，不再是空操作。
        val ellipsis = bar.keys.single { it.label == "..." }
        assertEquals(SkinAction.Text("..."), ellipsis.tap)
        // 其余 6 个 MacroKey 同组口径不变（ASCII 键名 → Text）。
        val expected = mapOf(
            "，" to SkinAction.Text(","),
            "。" to SkinAction.Text("."),
            "？" to SkinAction.Text("?"),
            "！" to SkinAction.Text("!"),
            "：" to SkinAction.Text(":"),
            "~" to SkinAction.Text("~"),
        )
        for ((text, action) in expected) {
            assertEquals(action, bar.keys.single { it.label == text }.tap)
        }
        // `符` 键随 #319 修法切符号板：subLabel == "Symbol" 的 LayoutSwitchKey
        // 改产 KeyboardType("symbolic")，不再是空操作。
        assertEquals(
            SkinAction.KeyboardType("symbolic"),
            bar.keys.single { it.label == "符" }.tap,
        )
    }

    @Test
    fun wanxiang15AuxBar_ellipsisKeyCommitsOnPress() {
        val defs = LayoutKeyDefBuilder.toSidePanelDefs(wanxiang15Model())
        assertEquals(8, defs.size)
        val ellipsis = defs.single { label(it) == "..." }
        assertEquals(KeyboardAction.CommitAction("..."), pressAction(ellipsis))
        // 7 个 MacroKey 全部可点按上屏，无 NoOpAction。
        val macroLabels = listOf("，", "。", "？", "！", "：", "~", "...")
        val expectedCommits = mapOf(
            "，" to ",", "。" to ".", "？" to "?", "！" to "!",
            "：" to ":", "~" to "~", "..." to "...",
        )
        for (def in defs.filter { label(it) in macroLabels }) {
            assertEquals(
                KeyboardAction.CommitAction(expectedCommits.getValue(label(def))),
                pressAction(def),
            )
            assertNotEquals(KeyboardAction.NoOpAction, pressAction(def))
        }
    }

    @Test
    fun ellipsisMacroKeyInRows_mapsToText() {
        // 同一映射走行内键亦生效：任何用 `ellipsis` MacroKey 的布局同修。
        val json = """{"rime":{"default":[[
            {"type":"MacroKey","displayText":"...","label":"...","tap":{"macro":[{"type":"tap","keys":[{"key":"ellipsis"}]}]}}
        ]]}}"""
        val result = LayoutPackReader.parse(
            json.toByteArray(Charsets.UTF_8), "x", "X", "x.json",
        )
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        val key = (result as LayoutPackResult.Ok).pack.model.rows.single().single()
        assertEquals(SkinAction.Text("..."), key.tap)
    }
}
