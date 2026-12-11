// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.library.BuiltinPreviewLayout
import com.jobeen.hime.skin.store.SkinSnapshotStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 预览/真机一致性单测（施工方案 §2.3 第 2/7 条，决议层 0 差）：
 * 同主题/键盘/宽高下，预览路径与真机路径算出的几何与键面决议
 * 必须逐项相等；真 Bitmap 0 像素差由真机像素测试覆盖。
 */
class PreviewLiveParityTest {

    @Before
    fun setUp() {
        SkinSnapshotStore.clearMemoryForTest()
    }

    @After
    fun tearDown() {
        SkinSnapshotStore.clearMemoryForTest()
    }

    private fun faces(
        scheme: KeyboardColors.ColorScheme,
        defs: List<List<com.jobeen.hime.input.keyboard.key.KeyDef>>,
    ) = defs.flatten().map { KeyFacePainter.resolveFace(scheme, it) }

    private fun geometry(
        layoutId: String,
        defs: List<List<com.jobeen.hime.input.keyboard.key.KeyDef>>,
        scheme: KeyboardColors.ColorScheme,
    ) = KeyLayoutGeometry.layout(
        layoutId, defs, 1080f, 400f,
        scheme.keyHMargin, scheme.keyVMargin, 2.625f,
    )

    @Test
    fun schemeRoleMap_roundTripIdentity() {
        for (dark in listOf(false, true)) {
            val scheme = EditorTestFixtures.testScheme(dark)
            val roles = SkinColorRoles.schemeToRoleMap(scheme)
            val back = SkinColorRoles.roleMapToScheme(scheme, roles)
            assertEquals(scheme, back)
        }
    }

    @Test
    fun wireRoles_pinnerTextFollowsTextNotAccentText() {
        // 2026-12-08 真机重影：悬浮条主文字须取 text（普通键文字色，
        // 与 key 底深浅配套），不用 accentText（彩色重音键白字，
        // 浅色底上白字 on 白底几乎不可见）。wire → 编辑器角色翻译
        // 须与 PinnerColors.from / AppearanceStyleMapping 的 text
        // 口径一致，否则预览与真机分叉。
        val roles = SkinColorRoles.wireRolesToEditorRoles(
            mapOf("text" to "#FF778899", "accentText" to "#FF667788"),
            null,
        )
        assertEquals("#FF778899", roles[SkinColorRoles.PINNER_TEXT])
        assertEquals("#FF667788", roles[SkinColorRoles.ACCENT_KEY_TEXT])
        // 只有 text 时 pinner 仍取 text；只有 accentText 时不设 pinner。
        assertEquals(
            "#FF778899",
            SkinColorRoles.wireRolesToEditorRoles(mapOf("text" to "#FF778899"), null)[SkinColorRoles.PINNER_TEXT],
        )
        assertEquals(
            null,
            SkinColorRoles.wireRolesToEditorRoles(mapOf("accentText" to "#FF667788"), null)[SkinColorRoles.PINNER_TEXT],
        )
    }

    @Test
    fun allLayouts_geometryAndFacesDeterministic() {
        val base = EditorTestFixtures.testScheme()
        for (layout in EditorKeyboards.ALL) {
            val (layoutId, defs) = EditorKeyboards.defs(layout)
            val g1 = geometry(layoutId, defs, base)
            val g2 = geometry(layoutId, defs, base)
            assertEquals(g1, g2)
            // 每行无问题（出厂布局行宽和恒为 1.0）。
            assertTrue("layout $layoutId has issues: ${g1.issues}", g1.issues.isEmpty())
            val f1 = faces(base, defs)
            val f2 = faces(base, defs)
            assertEquals(f1, f2)
            assertTrue(f1.isNotEmpty())
        }
    }

    @Test
    fun allLayouts_lightDarkFacesDifferOnlyBySlot() {
        val light = EditorTestFixtures.testScheme(dark = false)
        val dark = EditorTestFixtures.testScheme(dark = true)
        for (layout in EditorKeyboards.ALL) {
            val (layoutId, defs) = EditorKeyboards.defs(layout)
            val lightFaces = faces(light, defs)
            val darkFaces = faces(dark, defs)
            // 深浅两槽面色不同（夹具深浅值各不相同）。
            assertTrue(lightFaces != darkFaces)
            // 但几何与键数完全相同。
            assertEquals(
                geometry(layoutId, defs, light).rects.size,
                geometry(layoutId, defs, dark).rects.size,
            )
        }
    }

    @Test
    fun returnKeyVariant_matchesLiveSkinActiveVariant() {
        // m-23：预览回车变体默认 Accent（真机皮肤生效时 EnterKeyVariant
        // 即 Accent）；旧口径 Normal 把回车画成普通键，accent 槽色在
        // 预览里永远看不到。回车键以 viewId（button_return）识别。
        for (layout in EditorKeyboards.ALL) {
            val (layoutId, defs) = EditorKeyboards.defs(layout)
            val returns = defs.flatten().filter {
                it.appearance.viewId == com.jobeen.hime.input.keyboard.key.KeyView.button_return
            }
            assertTrue("layout $layoutId 无回车键", returns.isNotEmpty())
            returns.forEach {
                assertEquals(
                    "layout $layoutId 回车变体",
                    com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant.Accent,
                    it.appearance.variant,
                )
            }
        }
        // 显式传参仍生效（内置默认主题的 Normal 口径）。
        val (_, qwerty) = EditorKeyboards.defs(
            BuiltinPreviewLayout.QWERTY,
            com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant.Normal,
        )
        qwerty.flatten()
            .filter { it.appearance.viewId == com.jobeen.hime.input.keyboard.key.KeyView.button_return }
            .forEach {
                assertEquals(
                    com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant.Normal,
                    it.appearance.variant,
                )
            }
    }

    @Test
    fun previewAndLivePaths_agreeOnPatchedKey() {
        // 预览路径：ThemeEditorState.previewKeyDefs（草稿补丁）。
        // 真机路径：SkinSnapshotStore.patchedKeyDefs（快照补丁）。
        // 同一份补丁、同一份出发布局，两边算出的键面决议必须相等。
        val base = EditorTestFixtures.testScheme()
        val layoutId = "Qwerty"
        val (_, defs) = EditorKeyboards.defs(BuiltinPreviewLayout.QWERTY)
        val path = KeyLayoutGeometry.KeyPath(layoutId, 0, 0)
        val patch = mapOf(path to mapOf("face" to "#FFFF0000"))

        val state = ThemeEditorState(EditorTestFixtures.testSnapshot())
        state.setKeyField(path, "face", "#FFFF0000")
        val previewDefs = state.previewKeyDefs(state.previewScheme(base))
        val previewFaces = faces(state.previewScheme(base), previewDefs)

        val snapshot = EditorTestFixtures.testSnapshot()
        SkinSnapshotStore.setForTest(snapshot, patch)
        val liveDefs = SkinSnapshotStore.patchedKeyDefs(layoutId, defs, base)
        val liveFaces = faces(base, liveDefs)
        assertEquals(previewFaces, liveFaces)
        // 且只有 (0,0) 键变了。
        val plainFaces = faces(base, defs)
        for (i in previewFaces.indices) {
            if (i == 0) {
                assertEquals(0xFFFF0000.toInt(), previewFaces[i].fillColor)
            } else {
                assertEquals(plainFaces[i], previewFaces[i])
            }
        }
    }

    @Test
    fun draftContext_matchesPreviewScheme() {
        // 草稿上下文解析出的配色 = 预览方案的同槽颜色。
        val state = ThemeEditorState(EditorTestFixtures.testSnapshot())
        state.setColor(SkinColorRoles.KEY_BACK, "#FF00FF00")
        val ctx = state.draftContext()
        assertEquals(0xFF00FF00.toInt(), ctx.color(SkinColorRoles.KEY_BACK))
        assertEquals(
            state.previewScheme(EditorTestFixtures.testScheme()).keyBackground,
            ctx.colorOr(SkinColorRoles.KEY_BACK, 0),
        )
    }
}
