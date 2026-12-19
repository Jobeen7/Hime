// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.base.feedback.ThemeSoundActions
import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.SkinStyle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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

    private fun keyboardSkin(jsonLayout: ByteArray = layoutJson()): KeyboardSkinDocument =
        KeyboardSkinDocument(
            defaultPage = "letters",
            pages = mapOf(
                "letters" to KeyboardSkinPage(
                    layout = Json.parseToJsonElement(jsonLayout.toString(Charsets.UTF_8)).jsonObject,
                    lightStyle = SkinStyle(backgroundImage = "resources/bg.png"),
                    sprites = Json.parseToJsonElement("""{"resources/sheet.png":{"base":{"rect":{"x":0,"y":0,"width":1,"height":1}}}}""").jsonObject,
                ),
            ),
            routes = mapOf("phone:portrait:pinyin" to "letters"),
        )

    private fun tinyPng(): ByteArray = ByteArray(33).apply {
        byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a).copyInto(this)
        this[11] = 13
        "IHDR".toByteArray().copyInto(this, 12)
        this[19] = 1
        this[23] = 1
    }

    @Test fun keyboardSkinComponentRoundTripsWithoutLegacyThemeComponents() {
        val skin = keyboardSkin()
        val bytes = SkinBundleArchive.export(
            SkinBundleArchive.Components(
                name = "纯键盘皮肤",
                keyboardSkinJson = skin.encode(),
                keyboardSkinAssets = mapOf("resources/bg.png" to tinyPng(), "resources/sheet.png" to tinyPng()),
            ),
        )
        assertNotNull(bytes)
        val bundle = SkinBundleArchive.import(bytes!!)
        assertNotNull(bundle)
        assertEquals("测试布局", bundle?.keyboardSkin?.layoutModel("letters")?.name)
        assertArrayEquals(tinyPng(), bundle?.keyboardSkinAssets?.get("resources/bg.png"))
    }

    @Test fun keyboardSkinArchiveRejectsOrphanImageAndSupportsMoreThanLegacyEntryCount() {
        val base = keyboardSkin()
        val refs = (0 until 30).associate { index ->
            "image$index" to SkinStyle.KeyFaceStyle(
                normalImage = com.jobeen.hime.skin.model.SkinImageRef("resources/$index.png", "base"),
            )
        }
        val many = base.copy(
            pages = base.pages + ("letters" to base.pages.getValue("letters").copy(
                lightStyle = SkinStyle(keyStyles = refs),
            )),
        )
        val components = SkinBundleArchive.Components(
            name = "多图皮肤",
            keyboardSkinJson = many.encode(),
            keyboardSkinAssets = (0 until 30).associate { "resources/$it.png" to tinyPng() } +
                ("resources/sheet.png" to tinyPng()),
        )
        val archive = SkinBundleArchive.export(components)
        assertNotNull(archive)
        assertEquals(31, SkinBundleArchive.import(archive!!)?.keyboardSkinAssets?.size)
        assertNull(SkinBundleArchive.export(components.copy(
            keyboardSkinAssets = components.keyboardSkinAssets + ("resources/orphan.png" to tinyPng()),
        )))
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
            keySounds = ThemeKeySounds(
                click = "sounds/click.wav",
                actions = mapOf("space" to "sounds/space.wav"),
            ),
            keyboardHeight = com.jobeen.hime.skin.model.KeyboardHeightTiers(
                portrait = 45.0, landscape = 65.0,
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

    @Test fun actionOnlySoundSurvivesBundleRoundTripAndMissingFileIsRejected() {
        val base = ThemePackParser.parse(
            themeJson("动作音", false), "user:sound", "skins/user:sound/theme-pack.json",
        ) as ThemePackResult.Ok
        val pack = base.pack.copy(
            keySounds = ThemeKeySounds(actions = mapOf("enter" to "sounds/enter.wav")),
        )
        val components = SkinBundleArchive.Components(
            name = "动作音", lightThemeJson = UserThemePack.encode(pack),
            sounds = mapOf("sounds/enter.wav" to byteArrayOf(1, 2, 3)),
        )
        val archive = SkinBundleArchive.export(components)
        assertNotNull(archive)
        val imported = SkinBundleArchive.import(archive!!)
        assertEquals(pack.keySounds, imported?.lightTheme?.keySounds)
        assertArrayEquals(byteArrayOf(1, 2, 3), imported?.sounds?.get("sounds/enter.wav"))
        assertNull(SkinBundleArchive.export(components.copy(sounds = emptyMap())))
    }

    @Test fun exportRejectsNonNormalizedSoundReference() {
        val base = ThemePackParser.parse(
            themeJson("非法路径音", false), "user:bad-sound", "skins/user:bad-sound/theme-pack.json",
        ) as ThemePackResult.Ok
        val pack = base.pack.copy(
            keySounds = ThemeKeySounds(actions = mapOf("enter" to "sounds\\enter.wav")),
        )
        val components = SkinBundleArchive.Components(
            name = "非法路径音",
            lightThemeJson = UserThemePack.encode(pack),
            sounds = mapOf("sounds\\enter.wav" to byteArrayOf(1, 2, 3)),
        )
        assertNull(SkinBundleArchive.export(components))
    }

    @Test fun maximumKeyboardAssetsAndSoundReferencesFitArchiveEntryLimit() {
        val baseSkin = keyboardSkin()
        val imageStyles = (0 until KeyboardSkinDocument.MAX_ASSETS).associate { index ->
            "image$index" to SkinStyle.KeyFaceStyle(
                normalImage = com.jobeen.hime.skin.model.SkinImageRef("resources/$index.png", "base"),
            )
        }
        val skin = baseSkin.copy(
            pages = baseSkin.pages + ("letters" to baseSkin.pages.getValue("letters").copy(
                lightStyle = SkinStyle(keyStyles = imageStyles),
                sprites = Json.parseToJsonElement("{}").jsonObject,
            )),
        )
        val lightBaseTheme = ThemePackParser.parse(
            themeJson("最大资产", false), "user:max-assets", "skins/user:max-assets/theme-pack.json",
        ) as ThemePackResult.Ok
        val darkBaseTheme = ThemePackParser.parse(
            themeJson("最大资产 Dark", true), "user:max-assets-dark", "skins/user:max-assets-dark/theme-pack.json",
        ) as ThemePackResult.Ok
        val lightActions = (0 until ThemeSoundActions.MAX_ACTIONS).associate { index ->
            ThemeSoundActions.character("action-$index")!! to "sounds/action-$index.wav"
        }
        val darkActions = (0 until ThemeSoundActions.MAX_ACTIONS).associate { index ->
            ThemeSoundActions.character("dark-action-$index")!! to "sounds/dark-action-$index.wav"
        }
        val lightSoundRefs = mapOf(
            "click" to "sounds/tier-click.wav",
            "delete" to "sounds/tier-delete.wav",
            "modifier" to "sounds/tier-modifier.wav",
        )
        val darkSoundRefs = mapOf(
            "click" to "sounds/dark-tier-click.wav",
            "delete" to "sounds/dark-tier-delete.wav",
            "modifier" to "sounds/dark-tier-modifier.wav",
        )
        val lightTheme = lightBaseTheme.pack.copy(
            backgroundImage = "max-assets.png",
            keySounds = ThemeKeySounds(
                click = lightSoundRefs.getValue("click"),
                delete = lightSoundRefs.getValue("delete"),
                modifier = lightSoundRefs.getValue("modifier"),
                actions = lightActions,
            ),
        )
        val darkTheme = darkBaseTheme.pack.copy(
            keySounds = ThemeKeySounds(
                click = darkSoundRefs.getValue("click"),
                delete = darkSoundRefs.getValue("delete"),
                modifier = darkSoundRefs.getValue("modifier"),
                actions = darkActions,
            ),
        )
        val soundFiles = (lightActions.values + darkActions.values +
            lightSoundRefs.values + darkSoundRefs.values).associateWith { byteArrayOf(1) }
        val components = fullComponents().copy(
            lightThemeJson = UserThemePack.encode(lightTheme),
            darkThemeJson = UserThemePack.encode(darkTheme),
            keyboardSkinJson = skin.encode(),
            background = com.jobeen.hime.data.keyboard.theme.ThemeArchive.BackgroundAsset(
                "max-assets.png", tinyPng(),
            ),
            keyboardSkinAssets = (0 until KeyboardSkinDocument.MAX_ASSETS)
                .associate { "resources/$it.png" to tinyPng() },
            sounds = soundFiles,
        )
        val archive = SkinBundleArchive.export(components)
        assertNotNull("maximum declared components should fit the entry cap", archive)
        val bundle = SkinBundleArchive.import(archive!!)
        assertNotNull(bundle)
        assertEquals(KeyboardSkinDocument.MAX_ASSETS, bundle?.keyboardSkinAssets?.size)
        assertEquals(ThemeSoundActions.MAX_ACTIONS * 2 + 6, bundle?.sounds?.size)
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
