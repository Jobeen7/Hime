// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.appearance

import com.jobeen.hime.skin.model.SkinStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 内置外观预设：6 套、id 唯一、深浅两套 10 角色齐全、色值合法、对比度过关。 */
class AppearancePresetsTest {

    @Test
    fun sixPresets_uniqueIds() {
        assertEquals(6, AppearancePresets.ALL.size)
        assertEquals(6, AppearancePresets.ALL.map { it.id }.toSet().size)
        assertEquals(6, AppearancePresets.BUILT_IN_IDS.size)
    }

    @Test
    fun everyPreset_rolesValidHex_missingOnlyBorder() {
        // 源表口径：缺失角色由默认值补（resolvedColors）；除 border 外 9 个角色
        // 每套齐全，border 只在首套显式给出，其余套走回落。
        for (preset in AppearancePresets.ALL) {
            for (dark in listOf(false, true)) {
                val colors = preset.style.colorsFor(dark)
                val missing = SkinStyle.COLOR_ROLES.toSet() - colors.keys
                assertTrue(
                    "preset ${preset.id} dark=$dark missing=$missing",
                    missing.all { it == "border" },
                )
                for ((role, value) in colors) {
                    assertTrue("${preset.id} $role $value", SkinStyle.isValidHex(value))
                    assertTrue("${preset.id} $role", role in SkinStyle.COLOR_ROLES)
                }
            }
            assertTrue("${preset.id} validate", preset.style.validate().isEmpty())
        }
    }

    @Test
    fun everyPreset_passesContrastAudit() {
        for (preset in AppearancePresets.ALL) {
            assertEquals(
                "${preset.id} audit",
                emptyList<WallpaperPalette.ContrastProblem>(),
                WallpaperPalette.audit(preset.style),
            )
        }
    }

    @Test
    fun byIdAndBuiltIn() {
        assertNotNull(AppearancePresets.byId("preset-moyun"))
        assertNull(AppearancePresets.byId("preset-nope"))
        assertTrue(AppearancePresets.isBuiltIn("preset-xingkong"))
        assertFalse(AppearancePresets.isBuiltIn(AppearancePresets.WALLPAPER_ID))
        assertFalse(AppearancePresets.isBuiltIn("preset-nope"))
        assertEquals(AppearancePresets.ALL.first(), AppearancePresets.default)
    }
}
