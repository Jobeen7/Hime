// SPDX-License-Identifier: GPL-3.0-only

package com.jobeen.hime.skin.image

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 风景背景资产（F10b）单测：6 张图存在且可解码、资产 id 走既有
 * SkinImageStore 解析口径、快照链路逐张带到渲染层、缺失诚实报错。
 * 只用主机 JVM（ImageIO 解码 PNG，不触 Android 运行时）。
 */
class SceneryBackgroundsTest {

    /** 源码树资产根（Gradle 工作目录两种可能，与 BuiltinPluginsTest 同口径）。 */
    private fun assetsRoot(): File {
        val candidates = listOf(
            File("app/src/main/assets"),
            File("src/main/assets"),
        )
        return candidates.firstOrNull { File(it, "skin/scenery").isDirectory }
            ?: throw AssertionError("scenery assets dir missing (tried $candidates)")
    }

    /** 预期尺寸：5 张 160×160，通用图 144×144。 */
    private val expectedSize = mapOf(
        "yunxi_ruanyu" to (160 to 160),
        "morong_gediao" to (160 to 160),
        "shenkong_taiying" to (160 to 160),
        "zhuyue_qingyou" to (160 to 160),
        "jiyin_rouguang" to (160 to 160),
        "float_generic" to (144 to 144),
    )

    @Test
    fun `registry lists exactly six entries with unique ids and ascii names`() {
        assertEquals(6, SceneryBackgrounds.ALL.size)
        assertEquals(6, SceneryBackgrounds.ALL.map { it.id }.toSet().size)
        assertEquals(6, SceneryBackgrounds.ALL.map { it.assetId }.toSet().size)
        assertEquals(6, SceneryBackgrounds.ALL.map { it.fileName }.toSet().size)
        for (entry in SceneryBackgrounds.ALL) {
            assertTrue("file name must be ASCII: ${entry.fileName}", entry.fileName.all { it.code < 128 })
            assertEquals("scenery/${entry.fileName}", entry.assetId)
            assertEquals("skin/scenery/${entry.fileName}", entry.assetPath)
            assertEquals(entry, SceneryBackgrounds.byId(entry.id))
        }
        assertNull(SceneryBackgrounds.byId("no_such_scenery"))
    }

    @Test
    fun `all six assets exist in the source tree and none is missing`() {
        assertTrue(SceneryBackgrounds.missingInSourceTree(assetsRoot()).isEmpty())
        for (entry in SceneryBackgrounds.ALL) {
            val file = File(assetsRoot(), entry.assetPath)
            assertTrue("${entry.assetPath} must exist", file.isFile)
            assertTrue("${entry.assetPath} must be non-empty", file.length() > 0)
        }
        // 空目录下 6 张全报缺失，不静默当作齐全。
        val empty = File(System.getProperty("java.io.tmpdir"), "hime-f10b-empty-${System.nanoTime()}").apply { mkdirs() }
        try {
            assertEquals(6, SceneryBackgrounds.missingInSourceTree(empty).size)
        } finally {
            empty.delete()
        }
    }

    @Test
    fun `each asset decodes as a PNG with the expected dimensions and alpha`() {
        for (entry in SceneryBackgrounds.ALL) {
            val file = File(assetsRoot(), entry.assetPath)
            val image = ImageIO.read(file)
            assertNotNull("${entry.assetPath} must decode", image)
            val (w, h) = expectedSize.getValue(entry.id)
            assertEquals("${entry.assetPath} width", w, image!!.width)
            assertEquals("${entry.assetPath} height", h, image.height)
            assertTrue("${entry.assetPath} must carry alpha", image.colorModel.hasAlpha())
        }
    }

    @Test
    fun `asset ids fit the existing SkinImageStore resolution path`() {
        for (entry in SceneryBackgrounds.ALL) {
            // 资产 id 安全校验通过；已带 .png 后缀，候选名即自身；
            // 包内路径 = SkinImageStore 的 `skin/` 前缀 + 逻辑 id。
            assertTrue(SkinImageStoreLogic.isSafeAssetId(entry.assetId))
            assertEquals(listOf(entry.assetId), SkinImageStoreLogic.candidateNames(entry.assetId))
            assertEquals("skin/${entry.assetId}", entry.assetPath)
            assertTrue(SceneryBackgrounds.isSceneryAsset(entry.assetId))
        }
        assertFalse(SceneryBackgrounds.isSceneryAsset("scenic"))
        assertFalse(SceneryBackgrounds.isSceneryAsset("scenery/nope.png"))
        assertFalse(SceneryBackgrounds.isSceneryAsset("../scenery/yunxi_ruanyu.png"))
    }

    @Test
    fun `applyToStyle sets each image as the style background`() {
        for (entry in SceneryBackgrounds.ALL) {
            val result = SceneryBackgrounds.applyToStyle(SkinStyle(), entry.id)
            assertTrue(result is SceneryBackgrounds.ApplyResult.Applied)
            val style = (result as SceneryBackgrounds.ApplyResult.Applied).style
            assertEquals(entry.assetId, style.backgroundImage)
            // 只改背景图，不动其他样式字段。
            assertEquals(SkinStyle().colors, style.colors)
            assertNull(style.darkBackgroundImage)
        }
    }

    @Test
    fun `unknown scenery id is honestly reported, never silently applied`() {
        for (bad in listOf("no_such_scenery", "", "  ", "scenery/yunxi_ruanyu.png", "../secret")) {
            val result = SceneryBackgrounds.applyToStyle(SkinStyle(), bad)
            assertTrue("id '$bad' must be UnknownId", result is SceneryBackgrounds.ApplyResult.UnknownId)
            assertEquals(bad, (result as SceneryBackgrounds.ApplyResult.UnknownId).id)
        }
        // 未知 id 不改样式：原样式原样保留，无背景图即无背景图。
        val base = SkinStyle(backgroundImage = "scenery/yunxi_ruanyu.png")
        val result = SceneryBackgrounds.applyToStyle(base, "nope")
        assertTrue(result is SceneryBackgrounds.ApplyResult.UnknownId)
    }

    @Test
    fun `snapshot chain carries each background into the resolved scheme`() {
        val base = sampleScheme()
        for (entry in SceneryBackgrounds.ALL) {
            val applied = SceneryBackgrounds.applyToStyle(SkinStyle(), entry.id)
                as SceneryBackgrounds.ApplyResult.Applied
            val snapshot = snapshotWithStyle(applied.style)
            // 浅色：背景图资产 id 原样进 resolved scheme（渲染层即用它取图）。
            assertEquals(entry.assetId, KeyboardColors.applySnapshotColors(base, snapshot, false).backgroundImageAsset)
            // 深色：无深色背景图时跟随浅色背景图。
            assertEquals(entry.assetId, KeyboardColors.applySnapshotColors(base, snapshot, true).backgroundImageAsset)
        }
    }

    @Test
    fun `snapshot without a background image does not fabricate one`() {
        val snapshot = snapshotWithStyle(SkinStyle())
        assertNull(KeyboardColors.applySnapshotColors(sampleScheme(), snapshot, false).backgroundImageAsset)
        assertNull(KeyboardColors.applySnapshotColors(sampleScheme(), snapshot, true).backgroundImageAsset)
    }

    private fun snapshotWithStyle(style: SkinStyle): SkinSnapshot = SkinSnapshot(
        skinId = "f10b-test",
        name = "f10b-test",
        source = SkinSource.LAYOUT_JSON,
        sourceHash = "00",
        generation = 1,
        layout = LayoutModel(layoutId = "test", name = "test", rows = emptyList()),
        style = style,
        assetDir = File(assetsRoot(), "skin/scenery"),
    )

    /** 最小 ColorScheme（纯 Int，不触 android.graphics，与 SkinNativeThemeTest 同口径）。 */
    private fun sampleScheme() = KeyboardColors.ColorScheme(
        keyBackground = 0xFFFFFFFF.toInt(),
        keyPressed = 0xFFE6E6E6.toInt(),
        keyBorderStroke = 0x00000000,
        specialKeyBackground = 0xFFFFFFFF.toInt(),
        specialKeyPressed = 0xFFE6E6E6.toInt(),
        specialKeyBorderStroke = 0x00000000,
        accentKeyBackground = 0xFF4682C8.toInt(),
        accentKeyPressed = 0xFF376EB4.toInt(),
        accentKeyBorderStroke = 0x00000000,
        keyText = 0xFF192D50.toInt(),
        specialKeyText = 0xFF28466E.toInt(),
        accentKeyText = 0xFFFFFFFF.toInt(),
        altText = 0xFF6482AA.toInt(),
        background = 0xFF78A0D2.toInt(),
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = 0xAAE6F0FF.toInt(),
            toolbarText = 0xFF192D50.toInt(),
            toolbarActived = 0xFF4682C8.toInt(),
            toolbarIcon = 0xFF3C5A82.toInt(),
            candidateBackground = 0xD2FFFFFF.toInt(),
            candidateText = 0xFF192D50.toInt(),
            candidateIndex = 0xFF6482AA.toInt(),
            candidateDivider = 0x78A0BEDC.toInt(),
            toolbarPressed = 0xFF192D50.toInt(),
        ),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = 0xDCFFFFFF.toInt(),
            textColor = 0xFF192D50.toInt(),
            secondaryTextColor = 0xFF6482AA.toInt(),
        ),
    )
}
