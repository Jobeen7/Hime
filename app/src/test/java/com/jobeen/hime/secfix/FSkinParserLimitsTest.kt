// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.secfix

import com.jobeen.hime.data.theme.CompactTheme
import com.jobeen.hime.skin.ai.AiThemeAssist
import com.jobeen.hime.skin.compat.BdsIni
import com.jobeen.hime.skin.compat.CrossDeviceJson
import com.jobeen.hime.skin.compat.CustomLayoutReader
import com.jobeen.hime.skin.editor.SkinOverrides
import com.jobeen.hime.skin.editor.ThemeDraft
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.KeyAnimationDef
import com.jobeen.hime.skin.model.parseKeyAnimationDef
import com.jobeen.hime.skin.pack.ThemeBindingParser
import com.jobeen.hime.skin.pack.ThemeBindingResult
import com.jobeen.hime.skin.pack.isSafeRelativeSoundPath
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FSkinParserLimitsTest {

    @Test fun aiPatchRejectsBadHexAndCapsWarnings() {
        val obj = Json.parseToJsonElement(
            """{"backgroundColor":"not-a-color","unknown1":1,"unknown2":2,""" +
                """"keyPatches":{"L":{"0:0":{"face":"red"}}}}""",
        ) as JsonObject
        val parsed = AiThemeAssist.parseThemePatch(obj)
        assertNull(parsed.patch["backgroundColor"])
        assertNull(parsed.patch["keyPatches"])
        assertTrue(parsed.warnings.size <= AiThemeAssist.MAX_WARNINGS)
    }

    @Test fun compactThemeSanitizesIdAndAsset() {
        assertEquals("abc", CompactTheme.sanitizeId("../abc!!"))
        assertNull(CompactTheme.sanitizeAssetId("../../etc/passwd"))
        assertEquals("bg/a.png", CompactTheme.sanitizeAssetId("bg/a.png"))
    }

    @Test fun bdsIniCapsSections() {
        val text = buildString {
            for (i in 0..3000) append("[S$i]\nKEY=1\n")
        }
        assertTrue(BdsIni(text).sections.size <= BdsIni.MAX_SECTIONS)
    }

    @Test fun crossDeviceRejectsTooManyRows() {
        val row = """{"keys":[{"label":"a","action":{"type":"literal","value":"a"}}]}"""
        val rows = (1..65).joinToString(",") { row }
        val text = """{"id":"x","name":"x","input":{"schemaID":"s"},"rows":[$rows]}"""
        assertNull(CrossDeviceJson.decodeLayout(text))
    }

    @Test fun customLayoutRejectsTooManyKeys() {
        val key = """{"label":"a"}"""
        val keys = (1..200).joinToString(",") { key }
        val tree = Json.parseToJsonElement(
            """{"name":"x","rows":[{"keys":[$keys]}]}""",
        ) as JsonObject
        assertNull(CustomLayoutReader.parse(tree, "x"))
    }

    @Test fun overlayMergeDepthBounded() {
        var deep: JsonObject = buildJsonObject { put("v", 1) }
        repeat(64) {
            val inner = deep
            deep = buildJsonObject { put("a", inner) }
        }
        val base = buildJsonObject { put("a", buildJsonObject { put("keep", true) }) }
        val merged = SkinOverrides.merge(base, deep)
        assertTrue(merged.toString().length < deep.toString().length + 64)
        assertTrue(SkinOverrides.exceedsDepth(deep))
    }

    @Test fun themeDraftClampsNonFiniteAndExtremeNumbers() {
        val draft = ThemeDraft("t", "t", SkinStyle())
        draft.applyPatchJson(
            Json.parseToJsonElement(
                """{"cornerRadiusDp":1e30,"keySizeSp":999,"keyHMarginDp":-5}""",
            ) as JsonObject,
        )
        assertEquals(40.0, draft.style.keycap.cornerRadius!!, 0.001)
        assertEquals(40.0, draft.style.typography.keySize!!, 0.001)
        assertEquals(0.0, draft.style.spacing.visualInsetX!!, 0.001)
    }

    @Test fun soundPathMustBePackRelative() {
        assertTrue(isSafeRelativeSoundPath("sounds/click.ogg"))
        assertTrue(!isSafeRelativeSoundPath("/sdcard/voice.m4a"))
        assertTrue(!isSafeRelativeSoundPath("../voice.m4a"))
        val root = Json.parseToJsonElement(
            """{"bindSound":{"customSoundPath":"/etc/passwd"}}""",
        ) as JsonObject
        assertTrue(ThemeBindingParser.parse(root) is ThemeBindingResult.Failed)
    }

    @Test fun cartoonImagesAndFloatsCapped() {
        val images = (1..100).joinToString(",") { "\"img$it.png\"" }
        val def = parseKeyAnimationDef(
            Json.parseToJsonElement(
                """{"type":"cartoon","images":[$images],"targetScale":1e30}""",
            ) as JsonObject,
        ) as KeyAnimationDef.Cartoon
        assertEquals(32, def.images.size)
        assertEquals(4f, def.targetScale)
    }
}
