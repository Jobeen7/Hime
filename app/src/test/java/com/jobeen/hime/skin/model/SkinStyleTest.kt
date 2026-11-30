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
}
