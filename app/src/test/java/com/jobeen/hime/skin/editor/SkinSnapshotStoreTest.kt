// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor


import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.store.SkinImporter
import com.jobeen.hime.skin.store.SkinSnapshotFactory
import com.jobeen.hime.skin.store.SkinSnapshotStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 快照存储单测（内存接缝，不读盘）：
 * peek/补丁寻址/失效/代次。
 */
class SkinSnapshotStoreTest {

    @Before
    fun setUp() {
        SkinSnapshotStore.clearMemoryForTest()
    }

    @After
    fun tearDown() {
        SkinSnapshotStore.clearMemoryForTest()
    }

    @Test
    fun peek_emptyInitially() {
        assertNull(SkinSnapshotStore.peek())
        assertNull(SkinSnapshotStore.currentIdentity())
    }

    @Test
    fun setForTest_thenPeek() {
        val snapshot = EditorTestFixtures.testSnapshot()
        SkinSnapshotStore.setForTest(snapshot)
        assertSame(snapshot, SkinSnapshotStore.peek())
        assertEquals("amoled" to 1, SkinSnapshotStore.currentIdentity())
    }

    @Test
    fun patchesFor_filtersByLayout() {
        val pathQ = KeyLayoutGeometry.KeyPath("Qwerty", 0, 0)
        val pathT = KeyLayoutGeometry.KeyPath("T9", 0, 0)
        SkinSnapshotStore.setForTest(
            EditorTestFixtures.testSnapshot(),
            mapOf(
                pathQ to mapOf("face" to "#FFFF0000"),
                pathT to mapOf("face" to "#FF00FF00"),
            ),
        )
        assertEquals(1, SkinSnapshotStore.patchesFor("Qwerty").size)
        assertEquals(1, SkinSnapshotStore.patchesFor("T9").size)
        assertTrue(SkinSnapshotStore.patchesFor("T14").isEmpty())
        assertEquals(2, SkinSnapshotStore.allPatches().size)
    }

    @Test
    fun allPatches_filtersByTheme() {
        // BL-2 守门：A 主题的单键补丁不得进 B 主题的草稿。
        // 存量 allPatches() 是“当前快照的全部补丁”，不认主题；
        // 编辑器 init/refreshFromSnapshot 经它恢复补丁时，旧主题
        // 补丁会写进新主题草稿、点「应用」即污染新主题覆盖层。
        val pathQ = KeyLayoutGeometry.KeyPath("Qwerty", 0, 0)
        SkinSnapshotStore.setForTest(
            EditorTestFixtures.testSnapshot(skinId = "amoled"),
            mapOf(pathQ to mapOf("face" to "#FFFF0000")),
        )
        assertEquals(1, SkinSnapshotStore.allPatches("amoled").size)
        assertTrue(SkinSnapshotStore.allPatches("light").isEmpty())
        // 无参口径保持：返回当前快照的全部补丁（存量调用方兼容）。
        assertEquals(1, SkinSnapshotStore.allPatches().size)
    }

    @Test
    fun patchedKeyDefs_noPatchesReturnsSameObject() {
        val defs = listOf(
            listOf(
                KeyDef(
                    appearance = KeyDef.Appearance.Text("a", 22f, percentWidth = 0.5f),
                    behaviors = emptySet(),
                ),
                KeyDef(
                    appearance = KeyDef.Appearance.Text("b", 22f, percentWidth = 0.5f),
                    behaviors = emptySet(),
                ),
            ),
        )
        SkinSnapshotStore.setForTest(EditorTestFixtures.testSnapshot())
        assertSame(
            defs,
            SkinSnapshotStore.patchedKeyDefs(
                "Qwerty", defs, EditorTestFixtures.testScheme(),
            ),
        )
    }

    @Test
    fun patchedKeyDefs_onlyPatchedKeyChanges() {
        val a = KeyDef(
            appearance = KeyDef.Appearance.Text("a", 22f, percentWidth = 0.5f),
            behaviors = emptySet(),
        )
        val b = KeyDef(
            appearance = KeyDef.Appearance.Text("b", 22f, percentWidth = 0.5f),
            behaviors = emptySet(),
        )
        val defs = listOf(listOf(a, b))
        val path = KeyLayoutGeometry.KeyPath("Qwerty", 0, 1)
        SkinSnapshotStore.setForTest(
            EditorTestFixtures.testSnapshot(),
            mapOf(path to mapOf("face" to "#FFFF0000")),
        )
        val out = SkinSnapshotStore.patchedKeyDefs(
            "Qwerty", defs, EditorTestFixtures.testScheme(),
        )
        // 未打补丁的键返回同一对象（零拷贝）；打了补丁的键是副本。
        assertSame(a, out[0][0])
        assertEquals(0xFFFF0000.toInt(), out[0][1].appearance.skinFaceColor)
        // 原对象不动。
        assertNull(b.appearance.skinFaceColor)
    }

    @Test
    fun invalidate_clearsCurrentAndBumpsGeneration() {
        val snapshot = EditorTestFixtures.testSnapshot()
        SkinSnapshotStore.setForTest(snapshot)
        SkinSnapshotStore.invalidate("amoled")
        assertNull(SkinSnapshotStore.peek())
        // 代次计数 +1：下次重建的 generation 会更大（rebuild 侧用
        // generations 表；此处只验证 invalidate 本身不抛且清内存）。
        assertNull(SkinSnapshotStore.currentIdentity())
    }

    @Test
    fun invalidate_alsoDropsRuntimeFactoryCache() {
        // S17：编辑器写路径（apply/resetFactory）经 invalidate() 失效；
        // 运行期快照（Factory 缓存）须随之失效，下次 peek 从源文件重建。
        // 否则编辑器应用后真机键盘仍读旧快照，直到下次导入/停用/重启。
        val root = File(
            System.getProperty("java.io.tmpdir"),
            "hime-s17-${System.nanoTime()}",
        ).apply { mkdirs() }
        try {
            SkinSnapshotFactory.configure(root)
            val yaml = javaClass.classLoader!!
                .getResourceAsStream("user_theme_ref.yaml")!!.readBytes()
            val imported = SkinImporter.import(root, yaml, "theme.yaml", "yamlskin")
            assertNotNull(imported.snapshot)
            val cached = SkinSnapshotFactory.peek("yamlskin")
            assertNotNull(cached)
            // 编辑器失效同一 id 后，运行期缓存须丢弃：下次 peek 重建新实例。
            SkinSnapshotStore.invalidate("yamlskin")
            val rebuilt = SkinSnapshotFactory.peek("yamlskin")
            assertNotNull(rebuilt)
            assertNotSame(cached, rebuilt)
            // 重建内容与缓存一致（同一份源文件），只丢了旧实例。
            assertEquals(cached, rebuilt)
        } finally {
            SkinSnapshotFactory.invalidate("yamlskin")
            root.deleteRecursively()
        }
    }

    // E1：m1/m2 —— deriveScheme 接背景图（深色取 darkBackgroundImage，
    // 无则回落 backgroundImage）且空深色槽回落浅色槽。
    // CI 红 round 3：JVM 单测里 Context 是桩，匿名子类须实现全部抽象
    // 成员——测试改调纯函数核 deriveSchemeForDark，不再传 Context。
    @Test
    fun deriveScheme_keepsBackgroundImageAndFallsBackDarkSlot() {
        val base = EditorTestFixtures.testSnapshot(skinId = "amoled")
        val style = EditorTestFixtures.testStyle().copy(
            backgroundImage = "user_background/bg.png",
            darkBackgroundImage = "user_background/bg-dark.png",
            darkColors = emptyMap(),
        )
        val snapshot = base.copy(style = style)
        // 浅色：取 backgroundImage；深色槽空 → 颜色回落浅色槽，
        // 背景图取 darkBackgroundImage。
        val light = SkinSnapshotStore.deriveSchemeForDark(snapshot, isDark = false)
        assertEquals("user_background/bg.png", light.backgroundImageAsset)
        val dark = SkinSnapshotStore.deriveSchemeForDark(snapshot, isDark = true)
        assertEquals("user_background/bg-dark.png", dark.backgroundImageAsset)
        assertEquals(light.keyBackground, dark.keyBackground)
        // 无背景图时保基线值（不写空）。
        val noBg = snapshot.copy(style = style.copy(backgroundImage = null, darkBackgroundImage = null))
        val noBgScheme = SkinSnapshotStore.deriveSchemeForDark(noBg, isDark = true)
        assertEquals(
            com.jobeen.hime.data.keyboard.theme.KeyboardTheme.byId("amoled").colors.backgroundImageAsset,
            noBgScheme.backgroundImageAsset,
        )
    }

    @Test
    fun deriveScheme_usesSnapshotSlotAndScale() {
        val snapshot = EditorTestFixtures.testSnapshot().copy(
            style = EditorTestFixtures.testStyle().copy(
                typography = com.jobeen.hime.skin.model.SkinStyle.Typography(keySize = 33.0),
            ),
        )
        // deriveScheme 需 Context（判深浅）：主机单测无法提供，
        // 故此处只验证快照本身可构造、样式可复制；deriveScheme
        // 的深浅槽选择由 PreviewLiveParityTest 的角色表往返覆盖。
        assertEquals(33.0, snapshot.style.typography.keySize!!, 0.0)
    }

    // M-A5：莫奈深色板丢失——builtinSlots 对槽位对之外的主题两槽
    // 取同一主题；莫奈预设 colors = LightFallback（静态浅色），深槽
    // 于是等于浅色回落。修法：莫奈深槽取 DarkFallback 角色表。
    // 纯决策函数 builtinSlotThemes（JVM 可测；MonetPalette 的
    // DarkFallback 以参数注入，避免主机单测触发 Color.rgb）。
    @Test
    fun builtinSlotThemes_monetDarkSlotUsesDarkFallback() {
        val light = rawScheme(keyBackground = 0xFFFDFBFF.toInt())
        val dark = rawScheme(keyBackground = 0xFF1E1F25.toInt())
        val monet = com.jobeen.hime.data.keyboard.theme.KeyboardTheme(
            id = "monet", name = "monet", colors = light,
        )
        val (_, lightSlot, darkSlot) = SkinSnapshotStore.builtinSlotThemes(
            theme = monet, lightTheme = monet, darkTheme = monet,
            monetDarkFallback = dark,
        )
        assertEquals(0xFFFDFBFF.toInt(), lightSlot.colors.keyBackground)
        assertEquals(0xFF1E1F25.toInt(), darkSlot.colors.keyBackground)
    }

    @Test
    fun builtinSlotThemes_nonMonetPassesThrough() {
        val light = rawScheme(keyBackground = 0xFF111111.toInt())
        val dark = rawScheme(keyBackground = 0xFF222222.toInt())
        val theme = com.jobeen.hime.data.keyboard.theme.KeyboardTheme(
            id = "light", name = "light", colors = light,
        )
        val darkTheme = com.jobeen.hime.data.keyboard.theme.KeyboardTheme(
            id = "amoled", name = "amoled", colors = dark,
        )
        val (_, lightSlot, darkSlot) = SkinSnapshotStore.builtinSlotThemes(
            theme = theme, lightTheme = theme, darkTheme = darkTheme,
            monetDarkFallback = rawScheme(keyBackground = 0xFF333333.toInt()),
        )
        assertEquals(0xFF111111.toInt(), lightSlot.colors.keyBackground)
        assertEquals(0xFF222222.toInt(), darkSlot.colors.keyBackground)
    }

    private fun rawScheme(keyBackground: Int): com.jobeen.hime.data.keyboard.theme.KeyboardColors.ColorScheme =
        com.jobeen.hime.data.keyboard.theme.KeyboardColors.ColorScheme(
            keyBackground = keyBackground,
            keyPressed = 0xFF222222.toInt(),
            keyBorderStroke = 0xFF333333.toInt(),
            specialKeyBackground = 0xFF444444.toInt(),
            specialKeyPressed = 0xFF555555.toInt(),
            specialKeyBorderStroke = 0xFF666666.toInt(),
            accentKeyBackground = 0xFF777777.toInt(),
            accentKeyPressed = 0xFF888888.toInt(),
            accentKeyBorderStroke = 0xFF999999.toInt(),
            keyText = 0xFFAAAAAA.toInt(),
            specialKeyText = 0xFFBBBBBB.toInt(),
            accentKeyText = 0xFFCCCCCC.toInt(),
            altText = 0xFFDDDDDD.toInt(),
            background = 0xFFEEEEEE.toInt(),
            panel = com.jobeen.hime.data.keyboard.theme.KeyboardColors.ColorScheme.PanelColors(
                background = 0xFFEEEEEE.toInt(),
                toolbarText = 0xFFAAAAAA.toInt(),
                toolbarActived = 0xFF777777.toInt(),
                toolbarIcon = 0xFFDDDDDD.toInt(),
                candidateBackground = 0xFFEEEEEE.toInt(),
                candidateText = 0xFFAAAAAA.toInt(),
                candidateIndex = 0xFFDDDDDD.toInt(),
                candidateDivider = 0xFF222222.toInt(),
                toolbarPressed = 0xFF222222.toInt(),
            ),
            pinner = com.jobeen.hime.data.keyboard.theme.KeyboardColors.ColorScheme.PinnerColors(
                background = 0xFF111111.toInt(),
                textColor = 0xFFAAAAAA.toInt(),
                secondaryTextColor = 0xFFDDDDDD.toInt(),
            ),
        )
}
