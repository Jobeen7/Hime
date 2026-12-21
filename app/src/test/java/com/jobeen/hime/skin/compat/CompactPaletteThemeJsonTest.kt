// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.theme.CompactTheme
import com.jobeen.hime.data.theme.ReadableTheme
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.ThemePackResult
import com.jobeen.hime.skin.pack.UserThemePack
import com.jobeen.hime.skin.pack.familyIdFor
import com.jobeen.hime.skin.store.SkinCatalog
import com.jobeen.hime.testsupport.tempDir
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactPaletteThemeJsonTest {
    private fun compactFixture(extra: String = ""): ByteArray = """
        {
          "i":"jime-demo","n":"Jime Demo","c":{
            "kb":-15654349,"kp":-12345678,"kbs":0,
            "skb":-15654349,"skp":-12345678,"skbs":0,
            "akb":-5592406,"akp":-12345678,"akbs":-5592406,
            "kt":-2236962,"skt":-15654349,"akt":-15654349,
            "alt":-15654349,"bg":-6710887,
            "p":{"bg":-6710887,"tt":-2236962,"ta":-5592406,"ti":-15654349,
              "cb":-15654349,"ct":-2236962,"ci":-15654349,"cd":-15654349,"tp":-12345678},
            "pn":{"bg":-15654349,"tc":-2236962,"stc":-15654349}
          }$extra
        }
    """.trimIndent().toByteArray()

    @Test fun jimeCompactFixture_usesSharedColorProjectionAndGeometry() {
        val bytes = compactFixture()
        assertTrue(CompactPaletteThemeJson.isThemeJson(bytes))
        val pack = CompactPaletteThemeJson.parse(bytes) ?: error("compact Jime fixture rejected")
        assertEquals("Jime Demo", pack.name)
        assertTrue(pack.skinId.startsWith("user:palette-"))
        assertTrue(pack.colors.keys.containsAll(ThemePackParser.REQUIRED_COLOR_ROLES))
        assertEquals(5f, pack.cornerRadiusDp!!, 0.001f)
        assertEquals(3f, pack.keyHMarginDp!!, 0.001f)
        assertEquals(4f, pack.keyVMarginDp!!, 0.001f)
        assertFalse(pack.isDark)
        val validated = ThemePackParser.parse(
            com.jobeen.hime.skin.pack.UserThemePack.encode(pack), pack.skinId, pack.assetPath,
        )
        assertTrue(validated is ThemePackResult.Ok)
    }

    @Test fun jimeReadableHexFixture_decodesThroughExistingReadableModel() {
        val compact = JsonUtil.lenient.decodeFromString<CompactTheme>(compactFixture().decodeToString())
        val readable = ReadableTheme.from(compact.toKeyboardTheme())
        val bytes = JsonUtil.lenient.encodeToString(readable).toByteArray()
        assertTrue(CompactPaletteThemeJson.isThemeJson(bytes))
        val pack = CompactPaletteThemeJson.parse(bytes) ?: error("readable Jime fixture rejected")
        assertEquals(readable.name, pack.name)
        assertEquals(
            readable.colors.keyBackground,
            pack.colors["keyBackgroundColor"],
        )
    }

    @Test fun compactExtensionSoundsAndBindings_surviveValidatedPackConversion() {
        val bytes = compactFixture(
            ",\"ks\":{\"c\":\"sounds/click.wav\",\"a\":{\"space\":\"sounds/space.wav\"}}," +
                "\"bd\":{\"fs\":\"fengchuihe\",\"i\":\"icon:test\",\"l\":\"layout:test\",\"se\":true,\"sv\":35,\"ss\":\"clicks\"}",
        )
        val pack = CompactPaletteThemeJson.parse(bytes) ?: error("Jime extensions rejected")
        assertEquals("sounds/click.wav", pack.keySounds.click)
        assertEquals(mapOf("space" to "sounds/space.wav"), pack.keySounds.actions)
        assertEquals("fengchuihe", pack.binding.fontSet)
        assertEquals("icon:test", pack.binding.iconThemeId)
        assertEquals("layout:test", pack.binding.layoutId)
        assertEquals(true, pack.binding.sound?.enabled)
        assertEquals(35, pack.binding.sound?.volume)
        assertEquals("clicks", pack.binding.sound?.setName)
        val roundTrip = ThemePackParser.parse(
            com.jobeen.hime.skin.pack.UserThemePack.encode(pack), pack.skinId, pack.assetPath,
        )
        assertTrue(roundTrip is ThemePackResult.Ok)
        assertEquals(
            pack.keySounds,
            (roundTrip as ThemePackResult.Ok).pack.keySounds,
        )
    }

    @Test fun malformedAndForeignDocuments_areNotAcceptedAsJimeThemes() {
        val incomplete = """{"i":"jime","n":"missing colors"}""".toByteArray()
        assertTrue(CompactPaletteThemeJson.isThemeJson(incomplete))
        assertNull(CompactPaletteThemeJson.parse(incomplete))
        assertFalse(CompactPaletteThemeJson.isThemeJson("""{"id":"外观","name":"skin","variants":{}}""".toByteArray()))
        assertNull(CompactPaletteThemeJson.parse(compactFixture(extra = ",\"ks\":{\"c\":\"sounds/click.caf\"}")))
    }

    @Test fun importingIsRepeatableAndMissingAssetsAreReported() {
        val root = tempDir("jime-theme-import")
        val bytes = compactFixture(
            ",\"ks\":{\"c\":\"sounds/click.wav\"},\"bd\":{\"sp\":\"custom/my.wav\"}",
        )
        val first = CompactPaletteThemeJson.importInto(root, bytes) ?: error("first import failed")
        assertEquals(setOf("sounds/click.wav", "custom/my.wav"), first.missingAudioRefs)
        assertTrue(SkinCatalog.load(root).entries.any { it.id == first.pack.skinId })

        val second = CompactPaletteThemeJson.importInto(root, bytes) ?: error("repeat import failed")
        assertEquals(first.pack.skinId, second.pack.skinId)
        assertEquals(1, SkinCatalog.load(root).entries.count { it.id == first.pack.skinId })
        val loaded = UserThemePack.loadAll(root).single()
        assertEquals(first.pack.keySounds, loaded.keySounds)
        assertEquals(first.pack.binding, loaded.binding)

        val conflictingName = CompactPaletteThemeJson.importInto(
            root,
            compactFixture(extra = ",\"x\":\"changes-hash\""),
            existingPacks = listOf(first.pack),
        )
        assertNotNull(conflictingName)
        assertTrue(familyIdFor(conflictingName!!.pack.name) != familyIdFor(first.pack.name))
    }
}
