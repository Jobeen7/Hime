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
 * T14 路 JSON aux_bar 接线（A2 口径，TDD：先写失败测试再写实现）：
 * 无候选时喂 JSON aux_bar 的 7 符号＋自定义入口（8 项），有候选时仍喂拼音，
 * 取不到 JSON aux_bar 时回落用户符号栏。只测纯决策与纯映射，不建键盘视图
 * （本模块单测无 Robolectric，与 QwertyKeyboardTest 同口径）。
 */
class T14AuxBarWiringTest {

    /** 源码树资产根（与 Layout1417ModesTest / LayoutPackTest 同口径）。 */
    private fun assetsRoot(): File {
        val candidates = listOf(
            File("app/src/main/assets"),
            File("src/main/assets"),
        )
        return candidates.firstOrNull { File(it, "skin/bundled/layouts").isDirectory }
            ?: throw AssertionError("layout pack assets dir missing (tried $candidates)")
    }

    /** 真实 JSON 里的 wanxiang_14key 模型（与 modelForKeyboard 同解析口径）。 */
    private fun wanxiang14Model(): LayoutModel {
        val file = File(assetsRoot(), "skin/bundled/layouts/layout_9_18_26keys.json")
        assertTrue("layout_9_18_26keys.json must exist", file.isFile)
        val result = LayoutPackReader.parse(
            file.readBytes(),
            "pack-9-18-26keys",
            "9+18+26键",
            "skin/bundled/layouts/layout_9_18_26keys.json",
            keyboardName = "wanxiang_14key",
        )
        assertTrue("expected Ok, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack.model
    }

    /** JSON aux_bar 转出的侧栏项（T14Keyboard 构造时传入 CompactKeyboard 的那 7 项）。 */
    private fun auxBarDefs(): List<KeyDef> =
        LayoutKeyDefBuilder.toSidePanelDefs(wanxiang14Model())

    /** “自定义”入口（与 CompactKeyboard.customEntryDef 同形：标签取 customEntryLabel）。 */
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

    /** 用户符号栏（默认 16 符号＋自定义入口，与 CompactKeyboard.symbolItemDefs 同形，全角态）。 */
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
    fun noCandidates_auxBarFeedsSevenSymbolsPlusCustomEntry() {
        val defs = auxBarDefs()
        assertEquals(
            listOf("，", "。", "？", "！", "、", "：", "；"),
            labels(defs),
        )
        val resolved = CompactKeyboard.resolveSidePanelItems(
            candidates = emptyList(),
            auxBarItems = defs,
            customEntry = customEntry(),
            userSymbolItems = { userSymbolItems() },
            pinyinItems = { emptyList() },
        )
        assertEquals(8, resolved.size)
        assertEquals(labels(defs), labels(resolved.take(7)))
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
        val resolved = CompactKeyboard.resolveSidePanelItems(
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
        val resolved = CompactKeyboard.resolveSidePanelItems(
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
        val resolved = CompactKeyboard.resolveSidePanelItems(
            candidates = emptyList(),
            auxBarItems = emptyList(),
            customEntry = customEntry(),
            userSymbolItems = { user },
            pinyinItems = { emptyList() },
        )
        assertEquals(user, resolved)
        // 取不到 JSON 模型／模型无栏 → null（T14Keyboard 回落用户符号栏）。
        assertNull(T14Keyboard.auxBarDefsFor(null))
        assertNull(T14Keyboard.auxBarDefsFor(wanxiang14Model().copy(auxBar = null)))
        assertEquals(7, T14Keyboard.auxBarDefsFor(wanxiang14Model())?.size)
    }

    @Test
    fun resolve_doesNotBuildUnusedBranch() {
        var userBuilt = false
        var pinyinBuilt = false
        CompactKeyboard.resolveSidePanelItems(
            candidates = emptyList(),
            auxBarItems = auxBarDefs(),
            customEntry = customEntry(),
            userSymbolItems = { userBuilt = true; emptyList() },
            pinyinItems = { pinyinBuilt = true; emptyList() },
        )
        assertFalse(userBuilt)
        assertFalse(pinyinBuilt)
    }
}
