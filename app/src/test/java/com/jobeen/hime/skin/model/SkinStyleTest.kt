// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SkinStyle 契约模型纯逻辑：深浅取表、色值校验、合并。 */
class SkinStyleTest {

    private fun style() = SkinStyle(
        colors = mapOf("panel" to "#FFFFFF", "key" to "#EEEEEE", "text" to "#111111"),
        darkColors = mapOf("panel" to "#111111", "key" to "#222222", "text" to "#FFFFFF"),
    )

    @Test
    fun colorsFor_picksVariant() {
        val s = style()
        assertEquals("#FFFFFF", s.colorsFor(dark = false)["panel"])
        assertEquals("#111111", s.colorsFor(dark = true)["panel"])
    }

    @Test
    fun parseHex_sixDigitsGetsOpaqueAlpha() {
        assertEquals(0xFF112233.toInt(), SkinStyle.parseHex("#112233"))
        assertEquals(0x80112233.toInt(), SkinStyle.parseHex("#80112233"))
        assertNull(SkinStyle.parseHex("112233"))
        assertNull(SkinStyle.parseHex("#12345"))
        assertNull(SkinStyle.parseHex("#GGGGGG"))
        assertNull(SkinStyle.parseHex(""))
    }

    @Test
    fun validate_acceptsGoodStyle_reportsBad() {
        assertTrue(style().validate().isEmpty())
        val bad = SkinStyle(
            colors = mapOf("nope" to "#FFFFFF", "key" to "red"),
            typography = SkinStyle.Typography(keySize = 99.0),
        )
        val issues = bad.validate()
        assertTrue(issues.any { it.contains("nope") })
        assertTrue(issues.any { it.contains("key") })
        assertTrue(issues.any { it.contains("keySize") })
    }

    @Test
    fun mergedOver_patchWinsPerRole_emptyPatchKeepsBase() {
        val base = style()
        val patch = SkinStyle(colors = mapOf("key" to "#ABCDEF"))
        val merged = patch.mergedOver(base)
        assertEquals("#ABCDEF", merged.colors["key"])
        assertEquals("#FFFFFF", merged.colors["panel"])
        assertEquals("#222222", merged.darkColors["key"])
        assertEquals(base, SkinStyle.EMPTY.mergedOver(base))
    }

    // E1：FMT-m24 —— validate() 校验 backgroundColor（旧代码只校验 colors 表）。
    @Test
    fun validate_backgroundColorHexChecked() {
        val bad = style().copy(backgroundColor = "red")
        assertTrue(bad.validate().any { it.contains("backgroundColor") })
        assertTrue(style().copy(backgroundColor = "#80FF0000").validate().isEmpty())
        assertTrue(style().copy(backgroundColor = null).validate().isEmpty())
    }

    // E1：FMT-m25 —— skinReadIssue 的 kind 分类补全（映射丢失 / 字段回落 /
    // 资源缺失不再一律落 INFO）。
    @Test
    fun skinReadIssue_kindClassification() {
        assertEquals(
            SkinIssue.Kind.RETAINED_INACTIVE,
            skinReadIssue("unmapped_click", "").kind,
        )
        assertEquals(
            SkinIssue.Kind.RETAINED_INACTIVE,
            skinReadIssue("page_switch_unsupported", "").kind,
        )
        assertEquals(
            SkinIssue.Kind.RETAINED_INACTIVE,
            skinReadIssue("long_press_delay_ignored", "").kind,
        )
        assertEquals(
            SkinIssue.Kind.FIELD_FALLBACK,
            skinReadIssue("unresolved_color_alias", "").kind,
        )
        assertEquals(
            SkinIssue.Kind.FIELD_FALLBACK,
            skinReadIssue("background_image_guessed", "").kind,
        )
        assertEquals(
            SkinIssue.Kind.FIELD_FALLBACK,
            skinReadIssue("back_style_truncated", "").kind,
        )
        assertEquals(
            SkinIssue.Kind.RESOURCE_FALLBACK,
            skinReadIssue("missing_resource", "").kind,
        )
        assertEquals(
            SkinIssue.Kind.RESOURCE_FALLBACK,
            skinReadIssue("image_too_large", "").kind,
        )
        assertEquals(
            SkinIssue.Kind.REJECTED,
            skinReadIssue("background_type_unknown", "").kind,
        )
    }
}
