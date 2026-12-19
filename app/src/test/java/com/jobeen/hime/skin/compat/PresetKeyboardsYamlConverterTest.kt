// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.pack.KeyboardSkinDocument
import com.jobeen.hime.skin.pack.KeyboardSkinStore
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.runtime.KeyboardSkinRuntime
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class PresetKeyboardsYamlConverterTest {
    private fun realTheme() = javaClass.classLoader!!
        .getResourceAsStream("source-fixtures/preset-keyboards-29721ce.yaml")!!.readBytes()

    @Test fun fixedUpstreamFixtureKeepsAllExplicitStaticKeyboardsAndRealSwitches() {
        val result = PresetKeyboardsYamlConverter.convert(realTheme())!!
        val skin = KeyboardSkinDocument.decode(result.components.keyboardSkinJson!!)!!
        // Independent source inventory: 18 preset entries, letter/scj6 have only
        // __include, and all other 16 entries have explicit keys. Default has 47.
        assertEquals(16, skin.pages.size)
        assertEquals(PresetKeyboardsYamlConverter.pageId("default"), skin.defaultPage)
        val main = skin.layoutModel(skin.defaultPage)!!
        assertEquals(47, main.keyCount)
        assertEquals(listOf(10, 10, 10, 10, 7), main.rows.map { it.size })
        val symbols = main.rows.flatten().single { it.label == "符號" }
        assertEquals(SkinAction.KeyboardType(PresetKeyboardsYamlConverter.pageId("symbols")), symbols.tap)
        assertEquals(listOf(SkinAction.KeyboardType(PresetKeyboardsYamlConverter.pageId("number"))), symbols.longPress)
        val symbolPage = skin.layoutModel(PresetKeyboardsYamlConverter.pageId("symbols"))!!
        assertTrue(symbolPage.rows.flatten().any { it.tap == SkinAction.KeyboardType("pinyin") })
        assertEquals("#FFFFFF", skin.pages.getValue(skin.defaultPage).lightStyle.colors["panel"])
        assertTrue(result.issues.any { it.contains("letter") && it.contains("scj6") })
        assertNotNull(SkinBundleArchive.export(result.components))
    }

    @Test fun onlyEvidencedSendAndSelectResolveInsideRetainedPages() {
        val result = PresetKeyboardsYamlConverter.convert(minimal().toByteArray())!!
        val document = KeyboardSkinDocument.decode(result.components.keyboardSkinJson!!)!!
        val keys = document.layoutModel(document.defaultPage)!!.rows.flatten()
        val number = PresetKeyboardsYamlConverter.pageId("number")
        assertEquals(SkinAction.KeyboardType(number), keys[0].tap)
        assertEquals(SkinAction.KeyboardType(number), keys[0].swipeUp)
        assertEquals(listOf(SkinAction.KeyboardType("pinyin")), keys[0].longPress)
        assertEquals(SkinAction.Command(WhitelistAction.NONE), keys[1].tap)
        assertEquals(SkinAction.Command(WhitelistAction.NONE), keys[2].tap)
        assertEquals(SkinAction.Command(WhitelistAction.NONE), keys[3].tap)
        assertTrue(result.issues.any { it.contains("unknown_page_target") && it.contains(".next") })
        assertTrue(result.issues.any { it.contains("unknown_page_target") && it.contains("missing") })
        assertTrue(result.issues.any { it.contains("action_unsupported") && it.contains("Script") })
    }

    @Test fun realPresetDefinitionsOverrideReservedTokensAndUnsafeScriptIsDiagnosed() {
        val yaml = """
            name: Reserved tokens
            preset_keys:
              Return: {label: Number page, send: Eisu_toggle, select: number}
              BackSpace: {label: Unsafe, send: FUNCTION, command: lua, option: hidden.lua}
            preset_keyboards:
              default:
                keys: [{click: Return}, {click: BackSpace}, {click: space}]
              number:
                keys: [{click: Return}]
        """.trimIndent()
        val converted = PresetKeyboardsYamlConverter.convert(yaml.toByteArray())!!
        val document = KeyboardSkinDocument.decode(converted.components.keyboardSkinJson!!)!!
        val keys = document.layoutModel(document.defaultPage)!!.rows.single()
        assertEquals(SkinAction.KeyboardType(PresetKeyboardsYamlConverter.pageId("number")), keys[0].tap)
        assertEquals(SkinAction.Command(WhitelistAction.NONE), keys[1].tap)
        assertEquals(SkinAction.Command(WhitelistAction.SPACE), keys[2].tap)
        assertTrue(converted.issues.any { it.contains("action_unsupported") && it.contains("BackSpace") })
        val number = document.layoutModel(PresetKeyboardsYamlConverter.pageId("number"))!!.rows.single()
        assertEquals(SkinAction.KeyboardType(PresetKeyboardsYamlConverter.pageId("number")), number[0].tap)
    }

    @Test fun documentRoutesUseExistingRuntimeAndSurviveArchiveAndDiskReload() {
        val result = PresetKeyboardsYamlConverter.convert(minimal().toByteArray())!!
        val bundle = SkinBundleArchive.import(SkinBundleArchive.export(result.components)!!)!!
        val root = Files.createTempDirectory("preset-static-pages").toFile()
        try {
            assertTrue(KeyboardSkinStore.save(root, "fixture-pack", bundle.keyboardSkin!!, emptyMap()))
            KeyboardSkinStore.invalidate(root, "fixture-pack")
            val document = KeyboardSkinStore.load(root, "fixture-pack")!!
            val active = KeyboardSkinRuntime.ActiveSkin("fixture-pack", "Test", "main", document, false)
            val target = (document.layoutModel(document.defaultPage)!!.rows.first().first().tap as SkinAction.KeyboardType).type
            val runtimeName = KeyboardSkinRuntime.resolveType(active, target)!!
            assertEquals(target, KeyboardSkinRuntime.pageIdForName(active, runtimeName))
            assertEquals(target, KeyboardSkinRuntime.typeForPageName(active, runtimeName))
            assertEquals("custom:main", KeyboardSkinRuntime.resolveType(active, "pinyin"))
            assertEquals(target, KeyboardSkinRuntime.pageIdForName(active.copy(landscape = true, device = "tablet"), runtimeName))
            assertNotNull(KeyboardSkinRuntime.snapshotFor(active, target, root))
        } finally { root.deleteRecursively() }
    }

    @Test fun unknownOrSkippedPagesNeverBecomeExternalLayoutTargets() {
        val oversized = (0..256).joinToString(",") { "{click: a}" }
        val yaml = """
            name: Bounds
            preset_keys:
              ToBig: {send: Eisu_toggle, select: big}
              ToInclude: {send: Eisu_toggle, select: inherited}
              K_missing: {label: Fake}
            preset_keyboards:
              default:
                keys: [{click: ToBig}, {click: ToInclude}, {click: K_missing}]
              big:
                keys: [$oversized]
              inherited:
                __include: /preset_keyboards/default
        """.trimIndent()
        val result = PresetKeyboardsYamlConverter.convert(yaml.toByteArray())!!
        val document = KeyboardSkinDocument.decode(result.components.keyboardSkinJson!!)!!
        assertEquals(1, document.pages.size)
        assertTrue(document.layoutModel(document.defaultPage)!!.rows.flatten().all {
            it.tap == SkinAction.Command(WhitelistAction.NONE)
        })
        assertTrue(result.issues.any { it.contains("unknown_page_target") })
        assertTrue(result.issues.any { it.contains("page_switch_unsupported") })
    }

    @Test fun sourcePageNamesAreNotPathsAndSpacersKeepDeclaredWidth() {
        val yaml = """
            name: Safe names
            preset_keys:
              Switch: {send: Eisu_toggle, select: "../outside"}
            preset_keyboards:
              default:
                width: 25
                keys: [{width: 50}, {click: Switch}, {click: BackSpace}]
              "../outside":
                keys: [{click: '1'}]
        """.trimIndent()
        val result = PresetKeyboardsYamlConverter.convert(yaml.toByteArray())!!
        val document = KeyboardSkinDocument.decode(result.components.keyboardSkinJson!!)!!
        assertTrue(document.pages.keys.all { Regex("preset_[0-9a-f]{20}").matches(it) })
        val keys = document.layoutModel(document.defaultPage)!!.rows.single()
        assertEquals(listOf(.5, .25, .25), keys.map { it.widthWeight })
        assertEquals(SkinAction.Command(WhitelistAction.NONE), keys[0].tap)
        assertEquals(SkinAction.KeyboardType(PresetKeyboardsYamlConverter.pageId("../outside")), keys[1].tap)
    }

    @Test fun legacyDirectBuilderRetainsItsSinglePageBehavior() {
        val parsed = ThemeModelBuilder.parseTheme(minimal(), "legacy")!!
        assertTrue(parsed.keyboards.isEmpty())
        assertTrue(parsed.issues.any { it.code == "extra_keyboards_skipped" })
        assertEquals(SkinAction.Command(WhitelistAction.NONE), parsed.layout.rows.first().first().tap)
    }

    @Test fun malformedOrExecutableYamlDoesNotBecomeSkin() {
        assertFalse(PresetKeyboardsYamlConverter.isCandidate("name: Only colors".toByteArray()))
        assertNull(PresetKeyboardsYamlConverter.convert("preset_keyboards: !!java/object {}".toByteArray()))
        assertNull(PresetKeyboardsYamlConverter.convert(byteArrayOf(0xFF.toByte(), 0xFE.toByte())))
        assertNull(PresetKeyboardsYamlConverter.convert(ByteArray(2 * 1024 * 1024 + 1)))
        assertNull(PresetKeyboardsYamlConverter.convert("preset_keyboards: {default: {__include: /missing}}".toByteArray()))
    }

    private fun minimal() = """
        name: Static pages
        preset_keys:
          K_digits: {label: Digits, send: Eisu_toggle, select: number}
          Back: {label: Back, send: Eisu_toggle, select: .default}
          Next: {send: Eisu_toggle, select: .next}
          Missing: {send: Eisu_toggle, select: missing}
          Script: {send: FUNCTION, command: lua, option: dangerous.lua}
        preset_keyboards:
          default:
            keys: [{click: K_digits, swipe_up: K_digits, long_click: Back}, {click: Next}, {click: Missing}, {click: Script}]
          number:
            keys: [{click: '1'}, {click: Back}]
    """.trimIndent()
}
