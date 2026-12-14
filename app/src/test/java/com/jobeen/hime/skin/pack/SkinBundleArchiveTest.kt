// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 整套皮肤包归档行为测试：双模主题＋图标主题＋布局＋字体一包
 * 导出→导入往返，及路径穿越／解压炸弹／未知条目拒收。
 */
class SkinBundleArchiveTest {

    private fun themeJson(name: String, isDark: Boolean): ByteArray {
        val stream = SkinBundleArchiveTest::class.java
            .getResourceAsStream("/bundled-themes/minimal-light.json")
        assertNotNull(stream)
        val text = stream!!.readBytes().toString(Charsets.UTF_8)
            .replace("\"Minimal Light\"", "\"$name\"")
            .replace("\"isDark\": false", "\"isDark\": $isDark")
        return text.toByteArray(Charsets.UTF_8)
    }

    private fun iconJson(): ByteArray = JsonUtil.lenient.encodeToString(
        HimeIconTheme(
            name = "测试图标",
            icons = mapOf("keys.backspace" to "backspace"),
            toolbarIconScale = 1.2f,
            disabledCategories = setOf(HimeIconTheme.CATEGORY_LETTERS),
        ),
    ).toByteArray(Charsets.UTF_8)

    private fun layoutJson(): ByteArray {
        val key = LayoutKeyModel(
            stableId = "k1", label = "q", widthWeight = 1.0, rowSpan = 1,
            alignSpanEnd = false, tap = SkinAction.Text("q"),
            swipeUp = null, swipeDown = null, longPress = null,
        )
        val model = LayoutModel(
            layoutId = "layout-test", name = "测试布局",
            rows = listOf(listOf(key)),
        )
        return LayoutModelJson.encode(model).toByteArray(Charsets.UTF_8)
    }

    private fun fullComponents() = SkinBundleArchive.Components(
        name = "测试整套",
        lightThemeJson = themeJson("测试整套 Light", false),
        darkThemeJson = themeJson("测试整套 Dark", true),
        iconThemeJson = iconJson(),
        layoutJson = layoutJson(),
        font = SkinBundleArchive.FontComponent(
            choice = FontChoice.Imported("abc123.ttf"),
            fileName = "abc123.ttf",
            fileBytes = byteArrayOf(0, 1, 0, 0, 1, 2, 3),
        ),
    )

    @Test fun fullBundleRoundTripKeepsAllComponents() {
        val bytes = SkinBundleArchive.export(fullComponents())
        assertNotNull(bytes)
        assertTrue(SkinBundleArchive.isBundle(bytes!!))
        val bundle = SkinBundleArchive.import(bytes)
        assertNotNull(bundle)
        bundle!!
        assertEquals("测试整套", bundle.name)
        assertEquals("测试整套 Light", bundle.lightTheme?.name)
        assertEquals(false, bundle.lightTheme?.isDark)
        assertEquals("测试整套 Dark", bundle.darkTheme?.name)
        assertEquals(true, bundle.darkTheme?.isDark)
        assertEquals("测试图标", bundle.iconTheme?.name)
        assertEquals(1.2f, bundle.iconTheme?.toolbarIconScale)
        assertEquals(
            setOf(HimeIconTheme.CATEGORY_LETTERS),
            bundle.iconTheme?.disabledCategories,
        )
        assertEquals("测试布局", bundle.layout?.model?.name)
        assertEquals(FontChoice.Imported("abc123.ttf"), bundle.font?.choice)
        assertArrayEquals(
            byteArrayOf(0, 1, 0, 0, 1, 2, 3), bundle.font?.fileBytes,
        )
    }

    @Test fun singleThemeOnlyBundleRoundTrips() {
        val bytes = SkinBundleArchive.export(
            SkinBundleArchive.Components(
                name = "单套",
                lightThemeJson = themeJson("单套", false),
            ),
        )
        val bundle = SkinBundleArchive.import(bytes!!)
        assertNotNull(bundle)
        assertEquals("单套", bundle!!.lightTheme?.name)
        assertNull(bundle.darkTheme)
        assertNull(bundle.iconTheme)
        assertNull(bundle.layout)
        assertNull(bundle.font)
    }

    @Test fun exportRejectsDarkJsonInLightSlot() {
        val bytes = SkinBundleArchive.export(
            SkinBundleArchive.Components(
                name = "错位",
                lightThemeJson = themeJson("错位", true),
            ),
        )
        assertNull(bytes)
    }

    @Test fun exportRejectsNoTheme() {
        assertNull(
            SkinBundleArchive.export(
                SkinBundleArchive.Components(name = "空", iconThemeJson = iconJson()),
            ),
        )
    }

    private fun zipOf(entries: Map<String, ByteArray>): ByteArray =
        ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zos ->
                for ((name, data) in entries) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(data)
                    zos.closeEntry()
                }
            }
        }.toByteArray()

    private fun exportedEntries(): MutableMap<String, ByteArray> {
        val bytes = SkinBundleArchive.export(fullComponents())!!
        val map = LinkedHashMap<String, ByteArray>()
        java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                map[entry.name] = zip.readBytes()
                entry = zip.nextEntry
            }
        }
        return map
    }

    @Test fun importRejectsPathTraversalEntry() {
        val entries = exportedEntries()
        entries["../evil.json"] = "{}".toByteArray()
        assertNull(SkinBundleArchive.import(zipOf(entries)))
    }

    @Test fun importRejectsBackslashTraversalEntry() {
        val entries = exportedEntries()
        entries["..\\evil.json"] = "{}".toByteArray()
        assertNull(SkinBundleArchive.import(zipOf(entries)))
    }

    @Test fun importRejectsUnknownEntry() {
        val entries = exportedEntries()
        entries["extra.txt"] = "x".toByteArray()
        assertNull(SkinBundleArchive.import(zipOf(entries)))
    }

    @Test fun importRejectsManifestComponentMismatch() {
        val entries = exportedEntries()
        entries.remove("layout.json")
        assertNull(SkinBundleArchive.import(zipOf(entries)))
    }

    @Test fun importRejectsOversizedEntryZipBomb() {
        val entries = exportedEntries()
        // 主题条目上限 256KiB：压入 300KiB 高压缩比内容须拒收。
        entries["theme-light.json"] = ByteArray(300 * 1024)
        assertNull(SkinBundleArchive.import(zipOf(entries)))
    }

    @Test fun importRejectsFontFileWithoutReference() {
        val entries = exportedEntries()
        entries["fonts/orphan.ttf"] = byteArrayOf(1, 2, 3)
        assertNull(SkinBundleArchive.import(zipOf(entries)))
    }

    @Test fun userPackEncodeRoundTripKeepsBindingAndExtras() {
        val parsed = ThemePackParser.parse(
            themeJson("绑定往返", false), "user:bind", "skins/user:bind/theme-pack.json",
        ) as ThemePackResult.Ok
        val pack = parsed.pack.copy(
            binding = ThemeBinding(
                font = FontChoice.System("serif"),
                fontSet = "测试字体集",
                iconThemeId = "测试图标",
                layoutId = "layout-test",
                sound = ThemeSoundBinding(enabled = true, volume = 40, setName = "音效集"),
            ),
            candidateBarUsesNinePatch = true,
            keySounds = ThemeKeySounds(click = "sounds/click.wav"),
            keyboardHeight = com.jobeen.hime.skin.model.KeyboardHeightTiers(
                portrait = 110.0, landscape = 90.0,
            ),
        )
        val back = ThemePackParser.parse(
            UserThemePack.encode(pack), pack.skinId, pack.assetPath,
        ) as ThemePackResult.Ok
        assertEquals(pack.binding, back.pack.binding)
        assertEquals(true, back.pack.candidateBarUsesNinePatch)
        assertEquals(pack.keySounds, back.pack.keySounds)
        assertEquals(pack.keyboardHeight, back.pack.keyboardHeight)
    }

    @Test fun isBundleFalseForSingleThemeArchiveShape() {
        val bytes = zipOf(
            mapOf(
                "theme.json" to "{}".toByteArray(),
                "manifest.json" to
                    """{"format":"hime-theme-archive","version":2,"themeId":"x","themeName":"x"}"""
                        .toByteArray(),
            ),
        )
        assertFalse(SkinBundleArchive.isBundle(bytes))
        assertNull(SkinBundleArchive.import(bytes))
    }
}
