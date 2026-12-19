// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.store.SkinCatalog
import com.jobeen.hime.testsupport.tempDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用户新建主题单测（C5 新增主题入口）：空白包取当前主题配色、
 * 落盘（ThemePack JSON + 登记表）与列表回读。
 * 全部用临时目录，不碰 Context、不碰磁盘真实库目录。
 */
class UserThemePackTest {

    private fun resourceBytes(name: String): ByteArray {
        val stream = UserThemePackTest::class.java
            .getResourceAsStream("/bundled-themes/$name")
        assertNotNull("missing test resource: $name", stream)
        return stream!!.readBytes()
    }

    /** 以随包发行的真实浅色包作配色源：空白包应完整继承其 21 个必填角色。 */
    private fun lightPack(): ThemePack {
        val result = ThemePackParser.parse(
            resourceBytes("minimal-light.json"),
            "pack:minimal-light",
            "skin/bundled/themes/minimal-light.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        return (result as ThemePackResult.Ok).pack
    }

    @Test fun blankPackFromSchemeHasAllRequiredRoles() {
        val source = lightPack()
        val blank = UserThemePack.blankPackFromScheme(
            source.toColorScheme(),
            name = "新建主题",
            skinId = "user:new-theme",
            isDark = false,
        )
        assertEquals("新建主题", blank.name)
        assertEquals("user:new-theme", blank.skinId)
        assertEquals(false, blank.isDark)
        assertTrue(blank.colors.keys.containsAll(ThemePackParser.REQUIRED_COLOR_ROLES))
    }

    @Test fun blankPackEncodeParseRoundTripKeepsColors() {
        val source = lightPack()
        val scheme = source.toColorScheme()
        val blank = UserThemePack.blankPackFromScheme(
            scheme, name = "新建主题", skinId = "user:new-theme", isDark = false,
        ).copy(
            candidateSurfaceImage = "surface/candidate.png",
            floatingSurfaceImage = "surface/floating.9.png",
            candidateBarUsesNinePatch = true,
            floatingCandidatesUseNinePatch = true,
        )
        val parsed = ThemePackParser.parse(
            UserThemePack.encode(blank), blank.skinId, "skins/${blank.skinId}/theme-pack.json",
        )
        assertTrue("expected Ok, got $parsed", parsed is ThemePackResult.Ok)
        val reparsed = (parsed as ThemePackResult.Ok).pack
        assertEquals(blank.colors, reparsed.colors)
        assertEquals(blank.name, reparsed.name)
        assertEquals(blank.isDark, reparsed.isDark)
        assertEquals(blank.backgroundImage, reparsed.backgroundImage)
        assertEquals(blank.candidateSurfaceImage, reparsed.candidateSurfaceImage)
        assertEquals(blank.floatingSurfaceImage, reparsed.floatingSurfaceImage)
        assertEquals(blank.candidateBarUsesNinePatch, reparsed.candidateBarUsesNinePatch)
        assertEquals(blank.floatingCandidatesUseNinePatch, reparsed.floatingCandidatesUseNinePatch)
    }

    @Test fun blankPackReprojectsToSamePreservedScheme() {
        val source = lightPack()
        val scheme = source.toColorScheme()
        val blank = UserThemePack.blankPackFromScheme(
            scheme, name = "新建主题", skinId = "user:new-theme", isDark = false,
        )
        val back: KeyboardColors.ColorScheme = blank.toColorScheme()
        // 投影保留的字段逐项相等（背景是合成值、描边恒透明，见实现注释）。
        assertEquals(scheme.keyBackground, back.keyBackground)
        assertEquals(scheme.keyPressed, back.keyPressed)
        assertEquals(scheme.keyText, back.keyText)
        assertEquals(scheme.specialKeyBackground, back.specialKeyBackground)
        assertEquals(scheme.specialKeyText, back.specialKeyText)
        assertEquals(scheme.accentKeyBackground, back.accentKeyBackground)
        assertEquals(scheme.accentKeyText, back.accentKeyText)
        assertEquals(scheme.background, back.background)
        assertEquals(scheme.panel.background, back.panel.background)
        assertEquals(scheme.panel.candidateText, back.panel.candidateText)
        assertEquals(scheme.panel.candidateIndex, back.panel.candidateIndex)
        assertEquals(scheme.panel.candidateComment, back.panel.candidateComment)
        assertEquals(scheme.panel.candidateBackground, back.panel.candidateBackground)
        assertEquals(scheme.panel.candidateDivider, back.panel.candidateDivider)
        assertEquals(scheme.panel.selectedCandidateText, back.panel.selectedCandidateText)
        assertEquals(scheme.toastBackground, back.toastBackground)
        assertEquals(scheme.toastText, back.toastText)
    }

    @Test fun createWritesPackFileAndCatalogEntryAndLoadAllReadsBack() {
        val dir = tempDir()
        val pack = UserThemePack.create(dir, lightPack().toColorScheme(), isDark = false)
        assertNotNull(pack)
        pack!!
        assertEquals("新建主题", pack.name)
        assertEquals("user:new-theme", pack.skinId)
        val packFile = UserThemePack.packFile(dir, pack.skinId)
        assertTrue(packFile.isFile)
        val entry = SkinCatalog.get(dir, pack.skinId)
        assertNotNull(entry)
        assertEquals(UserThemePack.SOURCE, entry!!.source)
        assertEquals(UserThemePack.PACK_FILE_NAME, entry.styleSource)
        val loaded = UserThemePack.loadAll(dir)
        assertEquals(listOf(pack.skinId), loaded.map { it.skinId })
        assertEquals(pack.colors, loaded.single().colors)
    }

    @Test fun createTwiceYieldsDistinctIdsAndNames() {
        val dir = tempDir()
        val scheme = lightPack().toColorScheme()
        val first = UserThemePack.create(dir, scheme, isDark = false)
        val second = UserThemePack.create(dir, scheme, isDark = false)
        assertNotNull(first)
        assertNotNull(second)
        assertEquals("新建主题", first!!.name)
        assertEquals("新建主题 2", second!!.name)
        assertTrue(first.skinId != second.skinId)
        assertEquals(2, UserThemePack.loadAll(dir).size)
    }

    @Test fun loadAllSkipsCorruptPackFileWithoutThrowing() {
        val dir = tempDir()
        val scheme = lightPack().toColorScheme()
        val good = UserThemePack.create(dir, scheme, isDark = false)
        assertNotNull(good)
        // 第二条登记存在，但包文件损坏：回读只返回好的那套，不抛异常。
        val badId = "user:new-theme-2"
        SkinCatalog.upsert(
            dir,
            SkinCatalog.Entry(
                id = badId,
                name = "新建主题 2",
                source = UserThemePack.SOURCE,
                hash = "b".repeat(64),
                styleSource = UserThemePack.PACK_FILE_NAME,
            ),
        )
        UserThemePack.packFile(dir, badId).apply {
            parentFile?.mkdirs()
            writeText("{ this is not a theme pack")
        }
        val loaded = UserThemePack.loadAll(dir)
        assertEquals(listOf(good!!.skinId), loaded.map { it.skinId })
    }

    @Test fun loadAllIgnoresNonUserEntries() {
        val dir = tempDir()
        SkinCatalog.upsert(
            dir,
            SkinCatalog.Entry(
                id = "pack:minimal-light",
                name = "Minimal Light",
                source = SkinCatalog.BUNDLED_SOURCE,
                hash = "c".repeat(64),
                styleSource = "skin/bundled/themes/minimal-light.json",
            ),
        )
        assertTrue(UserThemePack.loadAll(dir).isEmpty())
        // 内置登记在表不影响新建：仍应新建成功并只读回新建的那套。
        val created = UserThemePack.create(dir, lightPack().toColorScheme(), isDark = true)
        assertNotNull(created)
        assertEquals(listOf(created!!.skinId), UserThemePack.loadAll(dir).map { it.skinId })
    }
}
