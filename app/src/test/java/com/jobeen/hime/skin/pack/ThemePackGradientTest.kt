// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.model.KeyGradient
import com.jobeen.hime.skin.model.SkinBackgroundGradient
import com.jobeen.hime.skin.runtime.KeyboardSkinRuntime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class ThemePackGradientTest {
    private fun base(): ThemePack {
        val bytes = javaClass.getResourceAsStream("/bundled-themes/minimal-light.json")!!.use { it.readBytes() }
        return (ThemePackParser.parse(bytes, "test", "test.json") as ThemePackResult.Ok).pack
    }

    @Test fun gradientsPersistThroughUserSave_andNewThemeInheritsBackground() {
        val ramp = SkinBackgroundGradient(listOf("#80112233", "#445566"), "horizontal")
        val source = base().copy(backgroundGradient = ramp, keyBackgroundGradient = ramp)
        val parsed = ThemePackParser.parse(UserThemePack.encode(source), "test", "test.json") as ThemePackResult.Ok
        assertEquals(ramp, parsed.pack.backgroundGradient)
        assertEquals(ramp, parsed.pack.keyBackgroundGradient)
        assertFalse(parsed.unknownKeys.contains("backgroundGradient"))
        assertFalse(parsed.unknownKeys.contains("keyBackgroundGradient"))
        assertEquals(ramp, parsed.pack.toSkinStyle().backgroundGradient)
        val blank = UserThemePack.blankPackFromScheme(source.toColorScheme(), "new", "user:new", false)
        assertEquals(ramp, blank.backgroundGradient)
    }

    @Test fun perKeyNormalAndPressedSurfaceReferencesPersistThroughUserSave() {
        val source = base().copy(keySurfaces = mapOf(
            "key" to ThemePackKeySurface("assets/key.png", "assets/key-pressed.png"),
            "space" to ThemePackKeySurface("assets/space.webp", null),
            "id:key_q" to ThemePackKeySurface(null, "assets/q-pressed.png"),
        ))
        val parsed = ThemePackParser.parse(UserThemePack.encode(source), "test", "test.json") as ThemePackResult.Ok
        assertEquals(source.keySurfaces, parsed.pack.keySurfaces)
        assertFalse(parsed.unknownKeys.contains("keySurfaceImages"))
    }

    @Test fun malformedKeySurfaceSelectorsAndReferencesAreRejected() {
        val root = Json.parseToJsonElement(UserThemePack.encode(base()).toString(Charsets.UTF_8)).jsonObject
        for (bad in listOf(
            "[]",
            "{\"toolbar\":{\"normal\":\"assets/key.png\"}}",
            "{\"key\":{\"normal\":\"../key.png\"}}",
            "{\"key\":{\"normal\":7}}",
            "{\"key\":{}}",
            "{\"key\":{\"normal\":\"assets/key.png\",\"unknown\":true}}",
        )) {
            val result = ThemePackParser.parseObject(
                JsonObject(root + ("keySurfaceImages" to Json.parseToJsonElement(bad))), "test", "test.json",
            )
            assertTrue("Expected invalid key surfaces: $bad, got $result", result is ThemePackResult.Failed)
            assertEquals("invalid_key_surfaces", (result as ThemePackResult.Failed).reason)
        }
    }

    @Test fun malformedExplicitRampsAreRejectedRatherThanSilentlyFlattened() {
        val root = Json.parseToJsonElement(UserThemePack.encode(base()).toString(Charsets.UTF_8)).jsonObject
        for (bad in listOf(
            "42", "[]", "{\"colors\":[\"#112233\"]}",
            "{\"colors\":[\"#112233\",7]}",
            "{\"colors\":[\"#112233\",\"invalid\"]}",
            "{\"colors\":[\"#112233\",\"#445566\"],\"direction\":\"upside-down\"}",
            "{\"colors\":[\"#112233\",\"#445566\"],\"direction\":90}",
        )) {
            val result = ThemePackParser.parseObject(
                JsonObject(root + ("backgroundGradient" to Json.parseToJsonElement(bad))), "test", "test.json",
            )
            assertTrue("Expected invalid gradient: $bad, got $result", result is ThemePackResult.Failed)
            assertEquals("invalid_gradient", (result as ThemePackResult.Failed).reason)
        }
    }

    private fun key(variant: KeyDef.Appearance.Variant = KeyDef.Appearance.Variant.Normal) =
        KeyDef(KeyDef.Appearance.Text("q", 18f, percentWidth = .25f, variant = variant), emptySet(), id = "q")

    @Test fun runtimeLeavesExistingFacesAndSolidPacksUntouched_andCopiesMetadata() {
        val solid = base()
        val normal = key().apply { skinIconSlot = "custom-slot"; skinSoundAssetId = "sound" }
        val rows = listOf(listOf(normal))
        assertSame(rows, KeyboardSkinRuntime.applyThemePackStyles(rows, solid))
        val ramp = solid.copy(keyBackgroundGradient = SkinBackgroundGradient(listOf("#112233", "#445566")))
        val explicit = key().also { it.appearance.skinGradient = KeyGradient(listOf(1, 2)) }
        val colored = key().also { it.appearance.skinFaceColor = 0xff123456.toInt() }
        val image = key().also { it.appearance.skinImageAssetId = "image" }
        val special = key(KeyDef.Appearance.Variant.Alternative)
        val result = KeyboardSkinRuntime.applyThemePackStyles(listOf(listOf(normal, explicit, colored, image, special)), ramp).single()
        assertNotSame(normal, result[0])
        assertEquals(.25f, result[0].appearance.percentWidth)
        assertEquals("custom-slot", result[0].skinIconSlot)
        assertEquals("sound", result[0].skinSoundAssetId)
        assertSame(normal.behaviors, result[0].behaviors)
        assertNull(normal.appearance.skinGradient)
        assertSame(explicit, result[1])
        assertSame(colored, result[2])
        assertSame(image, result[3])
        assertSame(special, result[4])
        assertEquals(.5f, result[0].appearance.skinGradient!!.startPoint!!.x)
        assertEquals(1f, result[0].appearance.skinGradient!!.endPoint!!.y)
    }
}
