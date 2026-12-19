// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.pack.KeyboardSkinDocument
import com.jobeen.hime.skin.pack.KeyboardSkinPage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalSkinFontsTest {
    @Test fun declaredCskinFontsBecomeSkinScopedAssetsAndAliases() {
        val bytes = minimalSfnt()
        val config = LayoutImport.parseTree("""
            fontFace:
              - url: PingFang-Regular.ttf
              - url: TumanPUA.otf
        """.trimIndent()) as LayoutImport.MapNode
        val fontNode = config.entries.toMap().getValue("fontFace")
        val issues = mutableListOf<String>()
        val parsed = ExternalSkinFonts.parse(fontNode, { path ->
            mapOf("fonts/PingFang-Regular.ttf" to bytes, "fonts/TumanPUA.otf" to bytes)[path]
        }, issues::add)

        assertEquals(listOf("PingFang-Regular", "TumanPUA"), parsed.faces.map { it.name })
        assertEquals(2, parsed.assets.size)
        assertTrue(parsed.faces.all { it.assetId.startsWith("fonts/") })
        assertTrue(issues.any { it.contains("已导入 2 个皮肤字体") })
    }

    @Test fun unsafeMissingAndInvalidFontsFallBackWithoutBecomingAssets() {
        val config = LayoutImport.parseTree("""
            fontFace:
              - url: ../escape.ttf
              - url: missing.ttf
              - url: invalid.ttf
        """.trimIndent()) as LayoutImport.MapNode
        val issues = mutableListOf<String>()
        val parsed = ExternalSkinFonts.parse(config.entries.toMap().getValue("fontFace"), { path ->
            if (path == "fonts/invalid.ttf") byteArrayOf(1, 2, 3) else null
        }, issues::add)

        assertTrue(parsed.faces.isEmpty())
        assertTrue(parsed.assets.isEmpty())
        assertEquals(3, issues.size)
    }

    @Test fun keyboardSkinDocumentValidatesFontSignatureAndAssetOwnership() {
        val fontPath = "fonts/demo.ttf"
        val document = KeyboardSkinDocument(
            defaultPage = "p",
            pages = mapOf("p" to KeyboardSkinPage(
                layout = Json.parseToJsonElement(LayoutModelJson.encode(model())).jsonObject,
            )),
            fontFaces = listOf(com.jobeen.hime.skin.model.SkinFontFace("Demo", fontPath)),
        )
        val font = minimalSfnt()

        assertTrue(document.validateAssets(mapOf(fontPath to font)))
        assertFalse(document.validateAssets(mapOf(fontPath to byteArrayOf(1, 2, 3))))
        assertFalse(document.validateAssets(emptyMap()))
        assertEquals(setOf(fontPath), document.assetReferences())
    }

    private fun model() = LayoutModel(
        layoutId = "fixture", name = "fixture",
        rows = listOf(listOf(LayoutKeyModel(
            stableId = "q", label = "q", widthWeight = 1.0, rowSpan = 1,
            alignSpanEnd = false, tap = SkinAction.Text("q"), swipeUp = null,
            swipeDown = null, longPress = null,
        ))),
    )

    private fun minimalSfnt(): ByteArray = ByteArray(28).also { bytes ->
        bytes[1] = 1 // 0x00010000 sfnt signature
        bytes[5] = 1 // one table record
        bytes[23] = 28 // table offset = end of directory; zero-length fixture table
    }
}
