// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin

import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.icon.IconScales
import com.jobeen.hime.skin.image.SceneryPack
import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 皮肤第二批 B 组：双 clamp 缩放、风景包 15 页整套、三套缺槽登记。 */
class SkinBatch23BTest {

    @Test fun doubleClamp_themeTimesUser_cappedAt2() {
        // theme clamp(0.6,1.8) × user clamp(70,160)/100，乘积上限 2.0
        assertEquals(2.0f, IconScales.effectiveScale(1.8f, 160), 0.0001f)
        assertEquals(2.0f, IconScales.effectiveScale(5.0f, 500), 0.0001f)
        assertEquals(0.42f, IconScales.effectiveScale(0.1f, 10), 0.0001f)
        assertEquals(0.95f, IconScales.effectiveScale(0.95f, 100), 0.0001f)
        assertEquals(1.0f, IconScales.effectiveScale(Float.NaN, 100), 0.0001f)
        assertEquals(1.0f, IconScales.effectiveScale(1.0f, 0), 0.0001f)
    }

    @Test fun scaleForSlot_appliesUserPercent_andSpaceFallbackKept() {
        val scales = IconScales(keyIconScale = 1.0f, spaceIconScale = 1.32f, userIconScalePercent = 150)
        assertEquals(1.5f, IconScales.scaleForSlot("keys.backspace", scales), 0.0001f)
        assertEquals(1.98f, IconScales.scaleForSlot("keys.space", scales), 0.0001f)
    }

    @Test fun iconScaleFor_userPercent() {
        val theme = HimeIconTheme(name = "t", toolbarIconScale = 1.0f, keyIconScale = 0.95f)
        assertEquals(1.6f, theme.iconScaleFor("toolbar.theme", 160), 0.0001f)
        assertEquals(0.95f, theme.iconScaleFor("keys.backspace", 100), 0.0001f)
    }

    @Test fun aspectClamp_halfToFourPointFive() {
        assertEquals(450 to 100, IconScales.clampAspect(1000, 100))
        assertEquals(100 to 200, IconScales.clampAspect(100, 1000))
        assertEquals(100 to 80, IconScales.clampAspect(100, 80))
    }

    @Test fun missingRandomTheme_registeredExactlyThree() {
        assertEquals(setOf("shuicai", "pulan", "sise"), HimeIconTheme.MISSING_RANDOM_THEME_BUNDLED_IDS)
    }

    @Test fun sceneryPack_sevenFamiliesFifteenPages() {
        assertEquals(7, SceneryPack.FAMILIES.size)
        assertEquals(15, SceneryPack.PAGE_SUFFIXES.size)
        assertEquals(105, SceneryPack.allPageIds().size)
        assertEquals(105, SceneryPack.allPageIds().toSet().size)
        assertTrue("custom_scenic_black_gold" in SceneryPack.allPageIds())
        assertTrue("custom_scenic_crimson_wall_hub" in SceneryPack.allPageIds())
    }

    @Test fun sceneryPack_materials256InAssets() {
        val root = listOf(File("app/src/main/assets"), File("src/main/assets"))
            .first { File(it, "skin/scenery").isDirectory }
        val manifest = File(root, "skin/scenery/materials_manifest.txt")
            .readLines().filter { it.isNotBlank() }
        assertEquals(256, manifest.size)
        assertEquals(manifest.toSet(), SceneryPack.expectedMaterialPaths())
        ZipFile(File(root, "skin/scenery/materials.zip")).use { zip ->
            assertEquals(manifest.toSet(), zip.entries().asSequence().map { it.name }.toSet())
        }
    }
}
