// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.SkinFontFace
import com.jobeen.hime.skin.model.SkinFontRange
import com.jobeen.hime.skin.model.SkinFontRanges
import com.jobeen.hime.skin.pack.KeyboardSkinDocument
import com.jobeen.hime.skin.pack.KeyboardSkinPage
import com.jobeen.hime.skin.pack.KeyboardSkinStore
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.data.merge.LayoutImport
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class SkinFontRangesTest {
    private val latin = SkinFontFace("Latin", "fonts/latin.ttf", ranges = listOf(SkinFontRange(0x20, 0x7E)))
    private val pua = SkinFontFace("Icons", "fonts/icons.ttf", ranges = listOf(SkinFontRange(0xE000, 0xF8FF)))

    @Test fun validatesUnicodeScalarsWithoutOverlapsAndWithBoundedCount() {
        assertTrue(SkinFontRanges.valid(listOf(SkinFontRange(0, 0xD7FF), SkinFontRange(0xE000, 0x10FFFF))))
        assertTrue(SkinFontRanges.valid(List(SkinFontRanges.MAX_RANGES) { SkinFontRange(it) }))
        val invalid = listOf(
            listOf(SkinFontRange(-1, 2)), listOf(SkinFontRange(2, 1)),
            listOf(SkinFontRange(0x10FFFF, 0x110000)), listOf(SkinFontRange(0xD800)),
            listOf(SkinFontRange(0xD7FF, 0xE000)),
            listOf(SkinFontRange(5, 10), SkinFontRange(1, 5)),
            listOf(SkinFontRange(5), SkinFontRange(5)),
            List(SkinFontRanges.MAX_RANGES + 1) { SkinFontRange(it) },
        )
        invalid.forEach { assertFalse(it.toString(), SkinFontRanges.valid(it)) }
    }

    @Test fun fontSelectionSeparatesPuaAndOrdinaryLabelsInBothDirections() {
        val faces = listOf(latin, pua)
        assertEquals(listOf(latin), SkinFontRanges.orderedFaces(faces, "Icons", 400, "ABC"))
        assertEquals(listOf(pua), SkinFontRanges.orderedFaces(faces, "Latin", 400, "\uE001"))
        assertTrue(SkinFontRanges.orderedFaces(faces, "Icons", 400, "A\uE001").isEmpty())
        assertTrue(SkinFontRanges.orderedFaces(faces, "Icons", 400, null).isEmpty())
        assertTrue(SkinFontRanges.orderedFaces(faces, "Icons", 400, "").isEmpty())
    }

    @Test fun emptyCoverageKeepsLegacySelectionOrderAndWeightChoice() {
        val light = SkinFontFace("General", "fonts/light.ttf", 300)
        val heavy = SkinFontFace("General", "fonts/heavy.ttf", 700)
        assertEquals(listOf(heavy, light), SkinFontRanges.orderedFaces(listOf(light, heavy), "General", 600, "\uE001a"))
        assertTrue(SkinFontRanges.coversText(emptyList(), null))
        assertEquals(listOf(latin, light), SkinFontRanges.orderedFaces(listOf(light, latin, pua), "Latin", 400, "ABC"))
    }

    @Test fun supplementaryAndJoinedEmojiStayACompleteLabel() {
        val astronaut = "\uD83D\uDC69\u200D\uD83D\uDE80\uFE0F"
        val emoji = listOf(SkinFontRange(0x200D), SkinFontRange(0xFE0F), SkinFontRange(0x1F000, 0x1FAFF))
        assertTrue(SkinFontRanges.coversText(emoji, astronaut))
        assertFalse(SkinFontRanges.coversText(listOf(SkinFontRange(0x1F000, 0x1FAFF)), astronaut))
        assertFalse(SkinFontRanges.coversText(emoji, "\uD83D"))
        assertFalse(SkinFontRanges.coversText(emoji, "\uDC69"))
        assertTrue(SkinFontRanges.coversText(listOf(SkinFontRange(0xF0000, 0xFFFFD)), "\uDB80\uDC00"))
    }

    @Test fun invalidCoverageIsRejectedAtDocumentBoundary() {
        val badFaces = listOf(
            pua.copy(ranges = listOf(SkinFontRange(0xD800, 0xDFFF))),
            pua.copy(ranges = listOf(SkinFontRange(3, 8), SkinFontRange(7, 10))),
        )
        badFaces.forEach { face ->
            assertNull(KeyboardSkinDocument.decode(document(listOf(face)).encode()))
            assertFalse(SkinFontRanges.coversText(face.ranges, "\uE001"))
        }
    }

    @Test fun archiveAndDiskReloadKeepCoverageAndWeight() {
        val document = document(listOf(latin.copy(weight = 500), pua))
        val fonts = document.fontFaces.associate { it.assetId to fontBytes() }
        val bytes = SkinBundleArchive.export(SkinBundleArchive.Components(
            name = "Range fixture", keyboardSkinJson = document.encode(), keyboardSkinAssets = fonts,
        ))!!
        val imported = SkinBundleArchive.import(bytes)!!
        assertEquals(document.fontFaces, imported.keyboardSkin!!.fontFaces)
        val root = Files.createTempDirectory("hime-font-ranges").toFile()
        try {
            assertTrue(KeyboardSkinStore.save(root, "ranges", imported.keyboardSkin!!, imported.keyboardSkinAssets))
            KeyboardSkinStore.invalidate(root, "ranges")
            val reloaded = KeyboardSkinStore.load(root, "ranges")!!
            assertEquals(document.fontFaces, reloaded.fontFaces)
            assertEquals(listOf(pua), SkinFontRanges.orderedFaces(reloaded.fontFaces, "Latin", 400, "\uE001"))
            assertEquals(fonts.keys, KeyboardSkinStore.assets(root, "ranges", reloaded)!!.keys)
        } finally { root.deleteRecursively() }
    }

    @Test fun unverifiedExternalRangeWireCannotSilentlyBroadenFontCoverage() {
        val node = LayoutImport.parseTree("""
            fontFace:
              - url: icons.ttf
                ranges:
                  - E000-F8FF
        """.trimIndent()) as LayoutImport.MapNode
        val issues = mutableListOf<String>()
        val parsed = ExternalSkinFonts.parse(node.entries.toMap().getValue("fontFace"), { fontBytes() }, issues::add)
        assertTrue(parsed.faces.isEmpty())
        assertTrue(parsed.assets.isEmpty())
        assertTrue(issues.any { it.contains("字体范围语法尚未确认") })
    }

    private fun document(faces: List<SkinFontFace>) = KeyboardSkinDocument(
        defaultPage = "p", fontFaces = faces,
        pages = mapOf("p" to KeyboardSkinPage(Json.parseToJsonElement(LayoutModelJson.encode(LayoutModel(
            layoutId = "test", name = "test", rows = listOf(listOf(LayoutKeyModel(
                stableId = "q", label = "q", widthWeight = 1.0, rowSpan = 1, alignSpanEnd = false,
                tap = SkinAction.Text("q"), swipeUp = null, swipeDown = null, longPress = null,
            ))),
        ))).jsonObject)),
    )

    private fun fontBytes() = ByteArray(28).also {
        it[1] = 1; it[5] = 1; it[23] = 28
    }
}
