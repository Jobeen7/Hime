// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.pack

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.appearance.AppearanceStyleMapping
import com.jobeen.hime.skin.editor.ThemeDraft
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.layout.LayoutModel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 皮肤第一批 D 组：候选字号进主题（编辑器滑杆 8–28sp、随主题走）
 * 与点九表面图链（包字段 → 样式 → 方案投影）。
 *
 * 链路逐环：主题包 JSON 解析 → toColorScheme/toSkinStyle 投影 →
 * 快照/外观/编辑器草稿三层决议保留 → 编辑器补丁 JSON 往返。
 * 渲染消费（横条/网格/预览字号与表面图绘制）在 Android 视图层，
 * 本文件只钉纯逻辑环。
 */
class CandidateSizeSurfaceChainTest {

    private fun packJson(extra: String): ByteArray = buildString {
        append("""{"name": "X", "isDark": false""")
        for (role in ThemePackParser.REQUIRED_COLOR_ROLES) append(""", "$role": -1""")
        append(extra)
        append("}")
    }.toByteArray(Charsets.UTF_8)

    private fun parseOk(extra: String): ThemePack {
        val result = ThemePackParser.parse(
            packJson(extra), "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        return (result as ThemePackResult.Ok).pack
    }

    @Test fun packCandidateTextSizeParsesAndProjects() {
        val pack = parseOk(""", "candidateTextSize": 21""")
        assertEquals(21f, pack.candidateTextSize!!, 0.001f)
        assertEquals(21f, pack.toColorScheme().candidateTextSizeSp!!, 0.001f)
        assertEquals(21.0, pack.toSkinStyle().typography.candidateSize!!, 0.001)
    }

    @Test fun packCandidateTextSizeClampedToSliderRange() {
        assertEquals(28f, parseOk(""", "candidateTextSize": 99""").candidateTextSize!!, 0.001f)
        assertEquals(8f, parseOk(""", "candidateTextSize": 2""").candidateTextSize!!, 0.001f)
    }

    @Test fun packWithoutCandidateTextSizeStaysUnspecified() {
        val pack = parseOk("")
        assertNull(pack.candidateTextSize)
        assertNull(pack.toColorScheme().candidateTextSizeSp)
        assertNull(pack.toSkinStyle().typography.candidateSize)
    }

    @Test fun packSurfaceImagesParseAndProject() {
        val pack = parseOk(
            """, "candidateBarUsesNinePatch": true, "floatingCandidatesUseNinePatch": true""" +
                """, "surfaceImages": {"candidate": "assets/cand.9.png", "floating": "assets/float.9.png"}""",
        )
        val scheme = pack.toColorScheme()
        assertTrue(scheme.panel.candidateBarUsesNinePatch)
        assertTrue(scheme.panel.floatingCandidatesUseNinePatch)
        assertEquals("assets/cand.9.png", scheme.panel.candidateSurfaceImageAsset)
        assertEquals("assets/float.9.png", scheme.panel.floatingSurfaceImageAsset)
        val style = pack.toSkinStyle()
        assertEquals(true, style.candidateBarUsesNinePatch)
        assertEquals(true, style.floatingCandidatesUseNinePatch)
        assertEquals("assets/cand.9.png", style.candidateSurfaceImage)
        assertEquals("assets/float.9.png", style.floatingSurfaceImage)
    }

    @Test fun packSurfaceImageUnsafePathFailsWholePack() {
        val result = ThemePackParser.parse(
            packJson(""", "surfaceImages": {"candidate": "../escape.9.png"}"""),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Failed, got $result", result is ThemePackResult.Failed)
    }

    private fun baseScheme() = KeyboardColors.ColorScheme(
        keyBackground = 0xFFFFFFFF.toInt(),
        keyPressed = 0xFFEEEEEE.toInt(),
        keyBorderStroke = 0xFFCCCCCC.toInt(),
        specialKeyBackground = 0xFFEEEEEE.toInt(),
        specialKeyPressed = 0xFFDDDDDD.toInt(),
        specialKeyBorderStroke = 0xFFCCCCCC.toInt(),
        accentKeyBackground = 0xFFE91E63.toInt(),
        accentKeyPressed = 0xFFD81B60.toInt(),
        accentKeyBorderStroke = 0xFFE91E63.toInt(),
        keyText = 0xFF000000.toInt(),
        specialKeyText = 0xFF333333.toInt(),
        accentKeyText = 0xFFFFFFFF.toInt(),
        altText = 0xFF787878.toInt(),
        background = 0xFFF5F5F5.toInt(),
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = 0xFFF5F5F5.toInt(),
            toolbarText = 0xFF000000.toInt(),
            toolbarActived = 0xFFE91E63.toInt(),
            toolbarIcon = 0xFF000000.toInt(),
            candidateBackground = 0xFFFFFFFF.toInt(),
            candidateText = 0xFF000000.toInt(),
            candidateIndex = 0xFF787878.toInt(),
            candidateDivider = 0xFFCCCCCC.toInt(),
            toolbarPressed = 0xFFEEEEEE.toInt(),
        ),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = 0xFFFFFFFF.toInt(),
            textColor = 0xFF000000.toInt(),
            secondaryTextColor = 0xFF787878.toInt(),
        ),
    )

    private fun styledSnapshot() = SkinSnapshot(
        skinId = "x",
        name = "X",
        source = SkinSource.APPEARANCE_JSON,
        sourceHash = "00",
        generation = 1,
        layout = LayoutModel("x", "X", emptyList()),
        assetDir = File("skin-test"),
        style = SkinStyle(
            typography = SkinStyle.Typography(candidateSize = 20.0),
            candidateBarUsesNinePatch = true,
            floatingCandidatesUseNinePatch = false,
            candidateSurfaceImage = "x/assets/cand.9.png",
            floatingSurfaceImage = "x/assets/float.9.png",
        ),
    )

    @Test fun snapshotProjectionCarriesCandidateSizeAndSurface() {
        val scheme = KeyboardColors.applySnapshotColors(baseScheme(), styledSnapshot(), false)
        assertEquals(20f, scheme.candidateTextSizeSp!!, 0.001f)
        assertTrue(scheme.panel.candidateBarUsesNinePatch)
        assertEquals("x/assets/cand.9.png", scheme.panel.candidateSurfaceImageAsset)
        assertEquals("x/assets/float.9.png", scheme.panel.floatingSurfaceImageAsset)
    }

    @Test fun appearanceMappingCarriesCandidateSizeAndSurface() {
        val scheme = AppearanceStyleMapping.applyToScheme(
            baseScheme(), styledSnapshot().style, false,
        )
        assertEquals(20f, scheme.candidateTextSizeSp!!, 0.001f)
        assertTrue(scheme.panel.candidateBarUsesNinePatch)
        assertEquals("x/assets/cand.9.png", scheme.panel.candidateSurfaceImageAsset)
    }

    @Test fun unspecifiedStyleKeepsBaseCandidateSizeAndSurface() {
        val base = baseScheme().copy(candidateTextSizeSp = 19f)
        val snapshot = styledSnapshot().copy(style = SkinStyle())
        val scheme = KeyboardColors.applySnapshotColors(base, snapshot, false)
        assertEquals(19f, scheme.candidateTextSizeSp!!, 0.001f)
        assertNull(scheme.panel.candidateSurfaceImageAsset)
    }

    @Test fun editorDraftPatchRoundTripsCandidateSizeAndNinePatch() {
        val draft = ThemeDraft(
            themeId = "amoled",
            themeName = "暗夜",
            baseStyle = SkinStyle(),
            schemeId = ThemeDraft.LIGHT,
            layoutId = "qwerty",
        )
        draft.updateStyle {
            it.copy(
                typography = it.typography.copy(candidateSize = 24.0),
                candidateBarUsesNinePatch = true,
                floatingCandidatesUseNinePatch = true,
            )
        }
        val patch = draft.toPatchJson()
        val restored = ThemeDraft(
            themeId = "amoled",
            themeName = "暗夜",
            baseStyle = SkinStyle(),
            schemeId = ThemeDraft.LIGHT,
            layoutId = "qwerty",
        )
        restored.applyPatchJson(patch)
        assertEquals(24.0, restored.style.typography.candidateSize!!, 0.001)
        assertEquals(true, restored.style.candidateBarUsesNinePatch)
        assertEquals(true, restored.style.floatingCandidatesUseNinePatch)
    }

    @Test fun styleMergedOverKeepsCandidateSizeAndSurface() {
        val base = styledSnapshot().style
        val merged = SkinStyle().mergedOver(base)
        assertEquals(20.0, merged.typography.candidateSize!!, 0.001)
        assertEquals(true, merged.candidateBarUsesNinePatch)
        assertEquals("x/assets/cand.9.png", merged.candidateSurfaceImage)
    }
}
