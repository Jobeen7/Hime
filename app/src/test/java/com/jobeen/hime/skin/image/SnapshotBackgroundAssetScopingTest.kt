// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.image

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.SkinBackgroundGradient
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * M-R7（旁路 2）：快照背景图旁路 `applySnapshotBackground` 把原图
 * 直接挂键盘视图，不走主背景管线（模糊／亮度／模式／玻璃全不生效）。
 * 修法：删旁路，改走主背景管线——快照背景图资产 id 在
 * `applySnapshotColors` 投影时即定为可解码的资产 id：外观文档只写
 * 裸文件名时补成 `<skinId>/assets/<文件名>`（与旁路原有的 scoped
 * 重试同口径；已含 `/` 的 id 原样不动，BDS 的已 scoped id 不受影响）。
 */
class SnapshotBackgroundAssetScopingTest {

    @Test fun bareFileName_scopedToSkinAssets() {
        val snapshot = snapshotWithStyle(SkinStyle(backgroundImage = "bg.png"))
        assertEquals(
            "f10b-test/assets/bg.png",
            KeyboardColors.applySnapshotColors(sampleScheme(), snapshot, false).backgroundImageAsset,
        )
        // 深色无专属图时跟随浅色图（同口径 scoped）。
        assertEquals(
            "f10b-test/assets/bg.png",
            KeyboardColors.applySnapshotColors(sampleScheme(), snapshot, true).backgroundImageAsset,
        )
    }

    @Test fun darkBareFileName_scopedToo() {
        val snapshot = snapshotWithStyle(
            SkinStyle(backgroundImage = "bg.png", darkBackgroundImage = "bg-dark.png"),
        )
        assertEquals(
            "f10b-test/assets/bg-dark.png",
            KeyboardColors.applySnapshotColors(sampleScheme(), snapshot, true).backgroundImageAsset,
        )
        assertEquals(
            "f10b-test/assets/bg.png",
            KeyboardColors.applySnapshotColors(sampleScheme(), snapshot, false).backgroundImageAsset,
        )
    }

    @Test fun alreadyScopedId_unchanged() {
        val snapshot = snapshotWithStyle(
            SkinStyle(backgroundImage = "f10b-test/assets/bg.png"),
        )
        assertEquals(
            "f10b-test/assets/bg.png",
            KeyboardColors.applySnapshotColors(sampleScheme(), snapshot, false).backgroundImageAsset,
        )
        val shared = snapshotWithStyle(SkinStyle(backgroundImage = "skin/native/bg.png"))
        assertEquals(
            "skin/native/bg.png",
            KeyboardColors.applySnapshotColors(sampleScheme(), shared, false).backgroundImageAsset,
        )
    }

    @Test fun noBackgroundImage_staysNull() {
        val snapshot = snapshotWithStyle(SkinStyle())
        assertNull(KeyboardColors.applySnapshotColors(sampleScheme(), snapshot, false).backgroundImageAsset)
    }

    @Test fun explicitDarkSolidClearsLightImageAndBaselineGradient() {
        val ramp = SkinBackgroundGradient(listOf("#000000", "#FFFFFF"), "horizontal")
        val base = sampleScheme().copy(backgroundImageAsset = "old.png", backgroundGradient = ramp)
        val snapshot = snapshotWithStyle(SkinStyle(
            backgroundImage = "light.png",
            backgroundImageAlign = "top",
            darkBackgroundColor = "#80112233",
            explicitBackgroundVariants = true,
        ))
        val light = KeyboardColors.applySnapshotColors(base, snapshot, false)
        assertEquals("f10b-test/assets/light.png", light.backgroundImageAsset)
        assertEquals("top", light.backgroundImageAlign)
        assertNull(light.backgroundGradient)
        val dark = KeyboardColors.applySnapshotColors(base, snapshot, true)
        assertEquals(0x80112233.toInt(), dark.background)
        assertNull(dark.backgroundImageAsset)
        assertNull(dark.backgroundImageAlign)
        assertNull(dark.backgroundGradient)
    }

    @Test fun normalizedDarkSolidClearsInheritedBaseImageAndGradient() {
        val ramp = SkinBackgroundGradient(listOf("#000000", "#FFFFFF"), "horizontal")
        val base = sampleScheme().copy(backgroundImageAsset = "old.png", backgroundGradient = ramp)
        val snapshot = snapshotWithStyle(SkinStyle(
            backgroundImage = "light.png", backgroundImageAlign = "top", darkBackgroundColor = "#112233",
        ))
        val dark = KeyboardColors.applySnapshotColors(base, snapshot, true)
        assertEquals(0xFF112233.toInt(), dark.background)
        assertNull(dark.backgroundImageAsset)
        assertNull(dark.backgroundImageAlign)
        assertNull(dark.backgroundGradient)
    }

    private fun snapshotWithStyle(style: SkinStyle): SkinSnapshot = SkinSnapshot(
        skinId = "f10b-test",
        name = "f10b-test",
        source = SkinSource.LAYOUT_JSON,
        sourceHash = "00",
        generation = 1,
        layout = LayoutModel(layoutId = "test", name = "test", rows = emptyList()),
        style = style,
        assetDir = File("skin/scenery"),
    )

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
