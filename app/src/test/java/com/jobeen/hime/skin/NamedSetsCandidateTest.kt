// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin

import com.jobeen.hime.data.keyboard.theme.FontRole
import com.jobeen.hime.data.keyboard.theme.NamedSets
import com.jobeen.hime.data.theme.CompactTheme
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.ThemePackResult
import com.jobeen.hime.skin.pack.UserThemePack
import com.jobeen.hime.skin.pack.toColorScheme
import com.jobeen.hime.ui.screen.catalogRows
import com.jobeen.hime.ui.screen.parentPageKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 皮肤再核查 C 组：命名字体集／音效集编解码、候选字号写出往返、字体目录落点。 */
class NamedSetsCandidateTest {

    @Test fun fontSetEncodeDecodeRoundTrip() {
        val sets = mapOf("我的字体集" to mapOf("key" to "serif", "candidate" to "mono"))
        assertEquals(sets, NamedSets.decodeFontSets(NamedSets.encodeFontSets(sets)))
    }

    @Test fun fontSetDecodeDropsUnknownRoleAndCorrupt() {
        assertTrue(NamedSets.decodeFontSets("not json").isEmpty())
        val decoded = NamedSets.decodeFontSets("""{"A":{"bogus":"serif","key":"sans"}}""")
        assertEquals(mapOf("key" to "sans"), decoded["A"])
        assertTrue(FontRole.KEY.stored == "key")
    }

    @Test fun soundSetEncodeDecodeRoundTripAndClamp() {
        val sets = mapOf(
            "夜间" to NamedSets.SoundSet(
                enabled = true, volume = 150, customEnabled = true,
                customPath = "custom_key_sound.mp3",
            ),
        )
        val decoded = NamedSets.decodeSoundSets(NamedSets.encodeSoundSets(sets))
        assertEquals(100, decoded["夜间"]!!.volume)
        assertEquals("custom_key_sound.mp3", decoded["夜间"]!!.customPath)
        assertTrue(NamedSets.decodeSoundSets("{").isEmpty())
    }

    @Test fun candidateTextSizeSurvivesUserPackEncodeAndBlankPack() {
        val json = buildString {
            append("""{"name": "X", "isDark": false""")
            for (role in ThemePackParser.REQUIRED_COLOR_ROLES) {
                append(""", "$role": -1""")
            }
            append(""", "candidateTextSize": 22}""")
        }.toByteArray(Charsets.UTF_8)
        val parsed = ThemePackParser.parse(json, "pack:x", "x.json")
        assertTrue(parsed is ThemePackResult.Ok)
        val pack = (parsed as ThemePackResult.Ok).pack
        val reparsed = ThemePackParser.parse(
            UserThemePack.encode(pack), "pack:x", "x.json",
        )
        assertTrue(reparsed is ThemePackResult.Ok)
        assertEquals(
            22f,
            (reparsed as ThemePackResult.Ok).pack.candidateTextSize!!,
            0.001f,
        )
        val blank = UserThemePack.blankPackFromScheme(
            pack.toColorScheme(), "Y", "user:y", false,
        )
        assertEquals(22f, blank.candidateTextSize!!, 0.001f)
    }

    @Test fun candidateTextSizeSurvivesCompactTheme() {
        val json = buildString {
            append("""{"name": "X", "isDark": false""")
            for (role in ThemePackParser.REQUIRED_COLOR_ROLES) {
                append(""", "$role": -1""")
            }
            append(""", "candidateTextSize": 20}""")
        }.toByteArray(Charsets.UTF_8)
        val pack = (ThemePackParser.parse(json, "pack:x", "x.json")
            as ThemePackResult.Ok).pack
        val compact = CompactTheme.fromPack(pack)
        assertEquals(20f, compact.colors.candidateTextSizeSp!!, 0.001f)
        assertEquals(
            20f,
            compact.toKeyboardTheme().colors.candidateTextSizeSp!!,
            0.001f,
        )
    }

    @Test fun fontsCatalogRowLandsOnFontsPage() {
        val row = catalogRows().first { it.pageKey == "fonts" }
        assertEquals("appearance", parentPageKey(row.pageKey))
    }
}
