// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.model.ImageContentMode
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.store.SkinSnapshotStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * 预览画全链路（皮肤第一批 C 组）：草稿背景进预览方案、keyStyles
 * 逐键贴图进预览键定义、预览贴图请求与背景模式决议与真机同口径。
 */
class PreviewImageChainTest {

    @Before fun setUp() = SkinSnapshotStore.clearMemoryForTest()
    @After fun tearDown() = SkinSnapshotStore.clearMemoryForTest()

    @Test
    fun previewScheme_projectsDraftBackgroundLikeLive() {
        val snapshot = EditorTestFixtures.testSnapshot(skinId = "amoled").let {
            it.copy(
                style = it.style.copy(
                    backgroundImage = "bg.png",
                    darkBackgroundImage = "bg-dark.png",
                    backgroundBlurRadius = 30.0,
                    backgroundBrightness = 0.5,
                ),
            )
        }
        val base = EditorTestFixtures.testScheme()
        val light = ThemeEditorState(snapshot).previewScheme(base)
        // 裸文件名补皮肤内资产 id、模糊钳制 0–25：与真机 applySnapshotColors 同口径。
        assertEquals("amoled/assets/bg.png", light.backgroundImageAsset)
        assertEquals(25f, light.backgroundBlurRadiusDp)
        assertEquals(0.5f, light.backgroundBrightness)
        val dark = ThemeEditorState(
            snapshot,
            initialSchemeId = ThemeDraft.DARK,
        ).previewScheme(base)
        assertEquals("amoled/assets/bg-dark.png", dark.backgroundImageAsset)
    }

    @Test
    fun previewScheme_noDraftBackground_keepsBaseAsset() {
        val base = EditorTestFixtures.testScheme().copy(backgroundImageAsset = "scenic")
        val scheme = ThemeEditorState(EditorTestFixtures.testSnapshot()).previewScheme(base)
        assertEquals("scenic", scheme.backgroundImageAsset)
    }

    @Test
    fun layoutPreviewKeyDefs_appliesKeyStyleFaceImages() {
        // 真机链：布局键 styleRef → 快照 keyStyles → KeyFaceImageResolver
        // 写精灵槽 → KeyView 面层。布局编辑器整页预览走同一装配。
        val normal = SkinImageRef("sheet.png", "key_a")
        val pressed = SkinImageRef("sheet.png", "key_a_pressed")
        val model = com.jobeen.hime.skin.layout.LayoutModel(
            layoutId = "custom1",
            name = "测试",
            rows = listOf(
                listOf(
                    com.jobeen.hime.skin.layout.LayoutKeyModel(
                        stableId = "k1", label = "a", widthWeight = 1.0,
                        rowSpan = 1, alignSpanEnd = false,
                        tap = com.jobeen.hime.skin.model.SkinAction.Text("a"),
                        swipeUp = null, swipeDown = null, longPress = null,
                        styleRef = "a",
                    ),
                ),
            ),
        )
        val defs = PreviewFaceImages.layoutKeyDefs(
            model,
            mapOf(
                "a" to SkinStyle.KeyFaceStyle(
                    normalImage = normal,
                    pressedImage = pressed,
                ),
            ),
        )
        assertEquals(normal, defs[0][0].appearance.skinFaceSpriteRef)
        assertEquals(pressed, defs[0][0].appearance.skinPressedFaceSpriteRef)
    }

    @Test
    fun faceImageRequests_collectsSpriteAndAssetSlots() {
        val sprite = SkinImageRef("sheet.png", "key_a")
        val def = KeyDef(
            appearance = KeyDef.Appearance.Text(
                displayText = "a", textSize = 20f, percentWidth = 0.1f,
            ).apply {
                skinFaceSpriteRef = sprite
                skinPressedImageAssetId = "pressed.png"
                skinPressedFaceContentMode = ImageContentMode.SCALE_ASPECT_FIT
            },
            behaviors = emptySet(),
        )
        val plain = KeyDef(
            appearance = KeyDef.Appearance.Text(
                displayText = "b", textSize = 20f, percentWidth = 0.1f,
            ),
            behaviors = emptySet(),
        )
        val requests = PreviewFaceImages.requests(listOf(listOf(def, plain)))
        assertEquals(2, requests.size)
        val normal = requests.first { !it.pressed }
        assertEquals(0, normal.row)
        assertEquals(0, normal.column)
        assertEquals(sprite, normal.spriteRef)
        assertNull(normal.assetId)
        val pressed = requests.first { it.pressed }
        assertEquals("pressed.png", pressed.assetId)
        assertEquals(ImageContentMode.SCALE_ASPECT_FIT, pressed.mode)
    }

    @Test
    fun backgroundMode_matchesWindowDrawing() {
        // 玻璃层：center→CENTER、fit→FIT_CENTER、其余 CENTER_CROP（窗口同口径）。
        assertEquals(
            ImageContentMode.CENTER,
            PreviewFaceImages.backgroundMode("center", glassEnabled = true),
        )
        assertEquals(
            ImageContentMode.SCALE_ASPECT_FIT,
            PreviewFaceImages.backgroundMode("fit", glassEnabled = true),
        )
        assertEquals(
            ImageContentMode.SCALE_ASPECT_FILL,
            PreviewFaceImages.backgroundMode("fill", glassEnabled = true),
        )
        // 非玻璃：BitmapDrawable 作视图背景即拉伸铺满，模式不参与。
        assertEquals(
            ImageContentMode.SCALE_TO_FILL,
            PreviewFaceImages.backgroundMode("center", glassEnabled = false),
        )
    }

    @Test
    fun candidateSurfaceRequest_readsPreviewSchemeSurface() {
        // 真机链：方案 panel 表面资产+点九开关 → requestSurfaceDrawable
        // → 常态药丸底。预览方案已投影两字段，预览须同口径取请求。
        val base = EditorTestFixtures.testScheme()
        val scheme = base.copy(
            panel = base.panel.copy(
                candidateSurfaceImageAsset = "skin/assets/cand.9.png",
                candidateBarUsesNinePatch = true,
            ),
        )
        assertEquals(
            "skin/assets/cand.9.png" to true,
            PreviewFaceImages.candidateSurfaceRequest(scheme),
        )
        assertNull(PreviewFaceImages.candidateSurfaceRequest(base))
        val blank = base.copy(
            panel = base.panel.copy(candidateSurfaceImageAsset = "  "),
        )
        assertNull(PreviewFaceImages.candidateSurfaceRequest(blank))
    }

    @Test
    fun backgroundPlacementDecision_matchesWindow() {
        // 窗口 currentPlacement：登记摆放优先；用户图默认铺满；
        // 主题图无登记走旧 mode（null）。预览须同决议。
        val placed = com.jobeen.hime.skin.image.BackgroundStudioLogic
            .Placement(fit = "contain", zoom = 0.5f, alignX = 0.1f, alignY = 0f)
        val placements = mapOf("user.png" to placed)
        assertEquals(
            placed,
            PreviewFaceImages.placementDecision("user.png", placements, isUserAsset = true),
        )
        assertEquals(
            com.jobeen.hime.skin.image.BackgroundStudioLogic.Placement.DEFAULT,
            PreviewFaceImages.placementDecision("other.png", placements, isUserAsset = true),
        )
        assertNull(
            PreviewFaceImages.placementDecision("theme.png", placements, isUserAsset = false),
        )
        assertNull(
            PreviewFaceImages.placementDecision(null, placements, isUserAsset = true),
        )
    }
}
