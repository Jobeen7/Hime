// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import com.jobeen.hime.base.speech.cloud.Base64Codec
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图标槽位编辑器纯逻辑：分类表、只看已自定义过滤、分类禁用、
 * 选图值转换（PNG/SVG）、槽位显示名与预览摘要。
 * 形态对照来源仓图标主题编辑器（分类 tab＋禁用开关＋槽位选图＋
 * 只看已自定义）；槽位表以 Hime 随包主题实测为准。
 */
class IconSlotEditorLogicTest {

    private val codec = object : Base64Codec {
        override fun decode(input: String): ByteArray = Base64.getDecoder().decode(input)
        override fun encodeToString(bytes: ByteArray): String =
            Base64.getEncoder().encodeToString(bytes)
    }

    @Test
    fun categories_fourInSourceOrder() {
        assertEquals(
            listOf(
                HimeIconTheme.CATEGORY_FUNCTION_KEYS,
                HimeIconTheme.CATEGORY_TOOLBAR,
                HimeIconTheme.CATEGORY_SYSTEM,
                HimeIconTheme.CATEGORY_LETTERS,
            ),
            IconSlotEditorLogic.CATEGORIES.map { it.key },
        )
    }

    @Test
    fun toolbarCategory_has29BundledSlots() {
        val toolbar = IconSlotEditorLogic.CATEGORIES
            .first { it.key == HimeIconTheme.CATEGORY_TOOLBAR }
        val slots = toolbar.sections.flatMap { it.slots }
        assertTrue(slots.containsAll(HimeIconTheme.TOOLBAR_SLOTS))
        assertEquals(29, HimeIconTheme.TOOLBAR_SLOTS.size)
        // 旧编辑器写入的池钮显式槽位也在表内，不丢可见性。
        assertTrue("toolbar.emoji" in slots)
        assertEquals(slots.size, slots.toSet().size)
    }

    @Test
    fun lettersCategory_has26LetterSlots() {
        val letters = IconSlotEditorLogic.CATEGORIES
            .first { it.key == HimeIconTheme.CATEGORY_LETTERS }
        assertEquals(
            ('a'..'z').map { "keys.letter.$it" },
            letters.sections.flatMap { it.slots },
        )
    }

    @Test
    fun everyEditorSlot_belongsToItsCategory() {
        for (category in IconSlotEditorLogic.CATEGORIES) {
            for (slot in category.sections.flatMap { it.slots }) {
                assertEquals(
                    "$slot 应归 ${category.key}",
                    category.key,
                    HimeIconTheme.categoryForSlot(slot),
                )
            }
        }
    }

    @Test
    fun visibleSections_onlyCustomizedFiltersEmptySlotsAndSections() {
        val icons = mapOf("toolbar.undo" to "<svg/>", "toolbar.redo" to "")
        val all = IconSlotEditorLogic.visibleSections(
            HimeIconTheme.CATEGORY_TOOLBAR, icons, onlyCustomized = false,
        )
        assertTrue(all.flatMap { it.slots }.contains("toolbar.redo"))
        val filtered = IconSlotEditorLogic.visibleSections(
            HimeIconTheme.CATEGORY_TOOLBAR, icons, onlyCustomized = true,
        )
        assertEquals(listOf("toolbar.undo"), filtered.flatMap { it.slots })
    }

    @Test
    fun visibleSections_onlyCustomizedEmpty_returnsNoSections() {
        val filtered = IconSlotEditorLogic.visibleSections(
            HimeIconTheme.CATEGORY_SYSTEM, emptyMap(), onlyCustomized = true,
        )
        assertTrue(filtered.isEmpty())
    }

    @Test
    fun customCount_countsNonEmptyInCategory() {
        val icons = mapOf(
            "toolbar.undo" to "<svg/>",
            "toolbar.redo" to "",
            "keys.space" to "<svg/>",
        )
        assertEquals(
            1,
            IconSlotEditorLogic.customCount(HimeIconTheme.CATEGORY_TOOLBAR, icons),
        )
        assertEquals(
            IconSlotEditorLogic.CATEGORIES
                .first { it.key == HimeIconTheme.CATEGORY_TOOLBAR }
                .sections.sumOf { it.slots.size },
            IconSlotEditorLogic.slotCount(HimeIconTheme.CATEGORY_TOOLBAR),
        )
    }

    @Test
    fun setCategoryEnabled_togglesDisabledSetKeepingIcons() {
        val theme = HimeIconTheme(
            name = "t",
            icons = mapOf("toolbar.undo" to "<svg/>"),
        )
        val disabled = IconSlotEditorLogic.setCategoryEnabled(
            theme, HimeIconTheme.CATEGORY_TOOLBAR, enabled = false,
        )
        assertEquals(setOf(HimeIconTheme.CATEGORY_TOOLBAR), disabled.disabledCategories)
        // 禁用不删配置，生效取用回落默认。
        assertEquals("<svg/>", disabled.icons["toolbar.undo"])
        assertNull(disabled.resolveEnabledIcon("toolbar.undo"))
        val enabled = IconSlotEditorLogic.setCategoryEnabled(
            disabled, HimeIconTheme.CATEGORY_TOOLBAR, enabled = true,
        )
        assertTrue(enabled.disabledCategories.isEmpty())
        assertEquals("<svg/>", enabled.resolveEnabledIcon("toolbar.undo"))
    }

    @Test
    fun withSlotValue_blankRemoves() {
        val theme = HimeIconTheme(name = "t", icons = mapOf("toolbar.undo" to "x"))
        val cleared = IconSlotEditorLogic.withSlotValue(theme, "toolbar.undo", "  ")
        assertFalse("toolbar.undo" in cleared.icons)
        val set = IconSlotEditorLogic.withSlotValue(theme, "keys.space", " y ")
        assertEquals("y", set.icons["keys.space"])
    }

    /** 最小合法 PNG 头（魔数 + IHDR 宽高），像素预算判定只读这两处。 */
    private fun pngBytes(width: Int = 24, height: Int = 24, total: Int = 64): ByteArray {
        val bytes = ByteArray(total)
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            .copyInto(bytes)
        fun be32(at: Int, v: Int) {
            bytes[at] = (v shr 24).toByte()
            bytes[at + 1] = (v shr 16).toByte()
            bytes[at + 2] = (v shr 8).toByte()
            bytes[at + 3] = v.toByte()
        }
        be32(16, width)
        be32(20, height)
        return bytes
    }

    @Test
    fun pngValue_validPng_becomesDataUriRoundTrippable() {
        val value = IconSlotEditorLogic.pngValue(pngBytes(), codec)
        assertTrue(value!!.startsWith("data:image/png;base64,"))
        val parsed = KeyIconValueParser.parse(value, codec)
        assertEquals(IconValueKind.PNG_DATA_URI, parsed?.kind)
        assertFalse(parsed!!.tint)
    }

    @Test
    fun pngValue_rejectsNonPngOversizeAndOverCap() {
        assertNull(IconSlotEditorLogic.pngValue(byteArrayOf(1, 2, 3), codec))
        assertNull(IconSlotEditorLogic.pngValue(pngBytes(width = 4096), codec))
        // 编码后超单值上限（保存校验会拒）时选图期即拒，不留存不下的草稿。
        assertNull(IconSlotEditorLogic.pngValue(pngBytes(total = 40_000), codec))
    }

    @Test
    fun svgValue_acceptsSvgAndVectorRejectsTextAndOverCap() {
        assertEquals(
            "<svg viewBox=\"0 0 24 24\"/>",
            IconSlotEditorLogic.svgValue("  <svg viewBox=\"0 0 24 24\"/>  ", codec),
        )
        assertTrue(
            IconSlotEditorLogic.svgValue("<vector xmlns:android=\"x\"/>", codec) != null,
        )
        assertNull(IconSlotEditorLogic.svgValue("not an icon", codec))
        assertNull(
            IconSlotEditorLogic.svgValue(
                "<svg>" + "x".repeat(HimeIconTheme.MAX_VALUE_CHARS) + "</svg>", codec,
            ),
        )
    }

    @Test
    fun supportsTextInput_toolbarAndSystemOnly() {
        assertTrue(IconSlotEditorLogic.supportsTextInput("toolbar.undo"))
        assertTrue(IconSlotEditorLogic.supportsTextInput("system.settings"))
        assertFalse(IconSlotEditorLogic.supportsTextInput("keys.space"))
        assertFalse(IconSlotEditorLogic.supportsTextInput("keys.letter.a"))
        assertFalse(IconSlotEditorLogic.supportsTextInput("text_editor.copy"))
    }

    @Test
    fun slotDisplayName_letterIsUppercaseOthersTitleCase() {
        assertEquals("A", IconSlotEditorLogic.slotDisplayName("keys.letter.a"))
        assertEquals(
            "Chinese Conversion / Simplified",
            IconSlotEditorLogic.slotDisplayName("toolbar.chinese_conversion.simplified"),
        )
        assertEquals(
            "Select All",
            IconSlotEditorLogic.slotDisplayName("text_editor.select_all"),
        )
    }

    @Test
    fun previewSummary_classifiesValues() {
        assertEquals("--", IconSlotEditorLogic.previewSummary(null))
        assertEquals("--", IconSlotEditorLogic.previewSummary(""))
        assertEquals("PNG", IconSlotEditorLogic.previewSummary("data:image/png;base64,AAAA"))
        assertEquals("SVG", IconSlotEditorLogic.previewSummary("<svg/>"))
        assertEquals("SVG", IconSlotEditorLogic.previewSummary("svg:<svg/>"))
        assertEquals("XML", IconSlotEditorLogic.previewSummary("<vector/>"))
        assertEquals("undo", IconSlotEditorLogic.previewSummary("undo"))
    }
}
