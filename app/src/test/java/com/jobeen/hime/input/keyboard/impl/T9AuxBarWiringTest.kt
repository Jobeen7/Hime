// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.engine.data.CandidatePinYin
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.panel.component.PinYinKeyDefCache
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.pack.LayoutPackReader
import com.jobeen.hime.skin.pack.LayoutPackResult
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T9 路 JSON aux_bar 接线（A + A-符2 口径，TDD：先写失败测试再写实现）：
 * 无候选时喂 JSON aux_bar 的 3 符号（`符` 死键已过滤）＋自定义入口（4 项），
 * 有候选时仍喂拼音，取不到 JSON aux_bar 时回落用户符号栏。只测纯决策与
 * 纯映射，不建键盘视图（本模块单测无 Robolectric，与 T14AuxBarWiringTest
 * 同口径）。
 */
class T9AuxBarWiringTest {

    /** 源码树资产根（与 Layout1417ModesTest / LayoutPackTest 同口径）。 */
    private fun assetsRoot(): File {
        val candidates = listOf(
            File("app/src/main/assets"),
            File("src/main/assets"),
        )
        return candidates.firstOrNull { File(it, "skin/bundled/layouts").isDirectory }
            ?: throw AssertionError("layout pack assets dir missing (tried $candidates)")
    }

    /** 真实 JSON 里的 wanxiang_t9 模型（与 modelForKeyboard 同解析口径）。 */
    private fun wanxiang9Model(): LayoutModel {
        val file = File(assetsRoot(), "skin/bundled/layouts/layout_9_18_26keys.json")
        assertTrue("layout_9_18_26keys.json must exist", file.isFile)
        val result = LayoutPackReader.parse(
            file.readBytes(),
            "pack-9-18-26keys",
            "9+18+26键",
            "skin/bundled/layouts/layout_9_18_26keys.json",
            keyboardName = "wanxiang_t9",
        )
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack.model
    }

    /** JSON aux_bar 转出的侧栏项（T9Keyboard 构造时取的 3 项，`符` 已过滤）。 */
    private fun auxBarDefs(): List<KeyDef> =
        T9Keyboard.auxBarDefsFor(wanxiang9Model()) ?: emptyList()

    /** “自定义”入口（与 T9Keyboard.customEntryDef 同形：标签取 customEntryLabel）。 */
    private fun customEntry(): KeyDef = KeyDef(
        appearance = KeyDef.Appearance.Text(
            displayText = customEntryLabel(),
            textSize = 12f,
            percentWidth = 0.5f,
            margin = false,
            variant = KeyDef.Appearance.Variant.Normal,
        ),
        behaviors = setOf(KeyDef.Behavior.Press(KeyboardAction.OpenSymbolBarSettingsAction)),
    )

    /** 用户符号栏（默认 16 符号＋自定义入口，与 T9Keyboard.symbolItemDefs 同形，全角态）。 */
    private fun userSymbolItems(): List<KeyDef> =
        listOf(
            "，", "。", "？", "！", "…", "～", "、", "=", "+", "-", "*", "/", "%", "#", "@", "&",
        ).map { symbol ->
            KeyDef(
                appearance = KeyDef.Appearance.Text(
                    displayText = symbol,
                    textSize = 15f,
                    percentWidth = 0.5f,
                    margin = false,
                    variant = KeyDef.Appearance.Variant.Alternative,
                ),
                behaviors = setOf(KeyDef.Behavior.Press(KeyboardAction.CommitAction(symbol))),
            )
        } + customEntry()

    private fun labels(defs: List<KeyDef>): List<String> =
        defs.map { (it.appearance as KeyDef.Appearance.Text).displayText }

    private fun pressAction(def: KeyDef): KeyboardAction =
        def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single().action

    @Test
    fun noCandidates_auxBarFeedsThreeSymbolsPlusCustomEntry() {
        val defs = auxBarDefs()
        assertEquals(
            listOf("?", "!", "\""),
            labels(defs),
        )
        val resolved = T9Keyboard.resolveSidePanelItems(
            candidates = emptyList(),
            auxBarItems = defs,
            customEntry = customEntry(),
            userSymbolItems = { userSymbolItems() },
            pinyinItems = { emptyList() },
        )
        assertEquals(4, resolved.size)
        assertEquals(labels(defs), labels(resolved.take(3)))
        assertEquals(customEntryLabel(), labels(resolved).last())
    }

    @Test
    fun auxBarDefs_pressCommitsSymbol() {
        for (def in auxBarDefs()) {
            val label = labels(listOf(def)).single()
            assertEquals(KeyboardAction.CommitAction(label), pressAction(def))
        }
    }

    @Test
    fun customEntry_opensSymbolBarSettings() {
        val resolved = T9Keyboard.resolveSidePanelItems(
            candidates = emptyList(),
            auxBarItems = auxBarDefs(),
            customEntry = customEntry(),
            userSymbolItems = { userSymbolItems() },
            pinyinItems = { emptyList() },
        )
        assertEquals(
            KeyboardAction.OpenSymbolBarSettingsAction,
            pressAction(resolved.last()),
        )
    }

    @Test
    fun withCandidates_feedsPinyin() {
        val candidates = listOf(
            CandidatePinYin("ni", "ni", 0),
            CandidatePinYin("hao", "hao", 1),
        )
        val pinyin = PinYinKeyDefCache.get(candidates)
        assertEquals(listOf("ni", "hao"), labels(pinyin))
        val resolved = T9Keyboard.resolveSidePanelItems(
            candidates = candidates,
            auxBarItems = auxBarDefs(),
            customEntry = customEntry(),
            userSymbolItems = { userSymbolItems() },
            pinyinItems = { pinyin },
        )
        assertEquals(pinyin, resolved)
    }

    @Test
    fun noAuxBar_fallsBackToUserSymbolBar() {
        val user = userSymbolItems()
        val resolved = T9Keyboard.resolveSidePanelItems(
            candidates = emptyList(),
            auxBarItems = emptyList(),
            customEntry = customEntry(),
            userSymbolItems = { user },
            pinyinItems = { emptyList() },
        )
        assertEquals(user, resolved)
        // 取不到 JSON 模型／模型无栏 → null（T9Keyboard 回落用户符号栏）。
        assertNull(T9Keyboard.auxBarDefsFor(null))
        assertNull(T9Keyboard.auxBarDefsFor(wanxiang9Model().copy(auxBar = null)))
        assertEquals(3, T9Keyboard.auxBarDefsFor(wanxiang9Model())?.size)
    }

    @Test
    fun fuKey_notInSidePanel() {
        // 原始转出 4 项含死键 `符`（LayoutSwitchKey → Command(NONE) → NoOpAction），
        // auxBarDefsFor 过滤后剩 3 符号，`符` 不在侧栏出现。
        val raw = LayoutKeyDefBuilder.toSidePanelDefs(wanxiang9Model())
        assertEquals(4, raw.size)
        assertTrue(labels(raw).contains("符"))
        assertTrue(raw.any { pressAction(it) is KeyboardAction.NoOpAction })
        val filtered = auxBarDefs()
        assertEquals(3, filtered.size)
        assertFalse(labels(filtered).contains("符"))
        assertFalse(filtered.any { pressAction(it) is KeyboardAction.NoOpAction })
    }
}
