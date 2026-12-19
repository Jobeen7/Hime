// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.secfix

import com.jobeen.hime.base.speech.cloud.Base64Codec
import com.jobeen.hime.skin.icon.AndroidIconBitmapDecoder
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.icon.KeyIconLoadOptions
import com.jobeen.hime.skin.icon.KeyIconLoader
import com.jobeen.hime.skin.icon.KeyIconValueParser
import com.jobeen.hime.skin.icon.PngIconRenderer
import com.jobeen.hime.skin.image.UserBackgroundStore
import com.jobeen.hime.skin.image.UserBackgroundStoreLogic
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.library.layoutPreviewRows
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.perf.PerfMonitor
import com.jobeen.hime.skin.store.SkinCatalog
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FSkinStoreLimitsTest {

    @Test fun iconThemeFileNamesDoNotCollide() {
        assertTrue(IconThemeStore.safeFileName("a b") != IconThemeStore.safeFileName("a-b"))
        assertTrue(IconThemeStore.safeFileName("Theme") != IconThemeStore.safeFileName("theme"))
        val longA = "x".repeat(60) + "a"
        val longB = "x".repeat(60) + "b"
        assertTrue(IconThemeStore.safeFileName(longA) != IconThemeStore.safeFileName(longB))
    }

    @Test fun pngBudgetRejectsHugeDeclaredDimensions() {
        val bytes = ByteArray(24)
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            .copyInto(bytes)
        // IHDR width/height = 50000 x 50000
        bytes[18] = 0xC3.toByte(); bytes[19] = 0x50
        bytes[22] = 0xC3.toByte(); bytes[23] = 0x50
        assertFalse(KeyIconValueParser.pngWithinBudget(bytes))
        assertEquals(2, AndroidIconBitmapDecoder.sampleSizeFor(2048, 512, 1024))
        assertEquals(1, AndroidIconBitmapDecoder.sampleSizeFor(512, 512, 1024))
        assertTrue(AndroidIconBitmapDecoder.dimensionsWithinBudget(2048, 2048))
        assertFalse(AndroidIconBitmapDecoder.dimensionsWithinBudget(2049, 1024))
        assertFalse(AndroidIconBitmapDecoder.dimensionsWithinBudget(3000, 1500))
        assertFalse(AndroidIconBitmapDecoder.dimensionsWithinBudget(0, 1))
    }

    @Test fun iconLoaderNegativeCacheAvoidsReparse() {
        var decodes = 0
        val codec = object : Base64Codec {
            override fun decode(input: String): ByteArray {
                decodes++
                return byteArrayOf(1, 2, 3)
            }
            override fun encodeToString(bytes: ByteArray): String = ""
        }
        val loader = KeyIconLoader(
            codec = codec,
            pngRenderer = object : PngIconRenderer {
                override fun render(
                    pngBytes: ByteArray,
                    widthPx: Int,
                    heightPx: Int,
                    tintColor: Int?,
                ): android.graphics.drawable.Drawable? = null
            },
        )
        val value = "data:image/png;base64,AAAA"
        assertNull(loader.load(value, "keys.a", KeyIconLoadOptions()))
        assertNull(loader.load(value, "keys.a", KeyIconLoadOptions()))
        assertEquals(1, decodes)
    }

    @Test fun webpOverflowChunkRejectedNotCrash() {
        val bytes = ByteArray(32)
        "RIFF".toByteArray().copyInto(bytes, 0)
        "WEBP".toByteArray().copyInto(bytes, 8)
        "VP8X".toByteArray().copyInto(bytes, 12)
        // chunk size near Int.MAX_VALUE (little-endian)
        bytes[16] = 0xFF.toByte(); bytes[17] = 0xFF.toByte()
        bytes[18] = 0xFF.toByte(); bytes[19] = 0x7F
        assertFalse(UserBackgroundStoreLogic.isValidImage(bytes))
    }

    @Test fun deleteStoredAssetRefusesTraversal() {
        val root = Files.createTempDirectory("fskin").toFile()
        val outside = File(root, "outside.txt").apply { writeText("x") }
        assertFalse(UserBackgroundStore.deleteStoredAsset(root, "../outside.txt"))
        assertTrue(outside.isFile)
        val inside = File(root, "assets/user_background/a.png")
        inside.parentFile.mkdirs()
        inside.writeText("x")
        assertTrue(
            UserBackgroundStore.deleteStoredAsset(root, "user_background/a.png"),
        )
        assertFalse(inside.exists())
    }

    @Test fun catalogRejectsTraversalIdsAndSources() {
        assertFalse(SkinCatalog.isSafeSkinId("../evil"))
        assertFalse(SkinCatalog.isSafeSkinId("a/b"))
        assertTrue(SkinCatalog.isSafeSkinId("user:new-theme"))
        assertFalse(SkinCatalog.isSafeSourceName("../../x.json"))
        assertTrue(SkinCatalog.isSafeSourceName("layout.json"))
        val root = Files.createTempDirectory("fcat").toFile()
        File(root, SkinCatalog.FILE_NAME).writeText(
            """{"entries":[{"id":"../evil","name":"e","source":"LAYOUT_JSON",""" +
                """"hash":"h","hasLayout":true,"layoutSource":"../../x.json"}]}""",
        )
        assertTrue(SkinCatalog.load(root).entries.isEmpty())
    }

    @Test fun builderAndPreviewCapKeyCounts() {
        val key = LayoutKeyModel(
            stableId = "k", label = "a", widthWeight = 0.1, rowSpan = 1,
            alignSpanEnd = false, tap = SkinAction.Text("a"),
            swipeUp = null, swipeDown = null,
            longPress = List(40) { SkinAction.Text("x") },
        )
        val model = LayoutModel(
            layoutId = "x", name = "x",
            rows = List(100) { List(50) { key.copy(stableId = "k$it") } },
        )
        val defs = LayoutKeyDefBuilder.toKeyDefs(model)
        assertTrue(defs.size <= LayoutKeyDefBuilder.MAX_ROWS)
        assertTrue(defs.sumOf { it.size } <= LayoutKeyDefBuilder.MAX_KEYS_TOTAL)
        val preview = layoutPreviewRows(defs)!!
        assertTrue(preview.size <= 8)
        assertTrue(preview.all { it.size <= 24 })
    }

    @Test fun perfPruneRemovesExpiredFiles() {
        val dir = Files.createTempDirectory("fperf").toFile()
        val old = File(dir, "perf-2000-01-01.jsonl").apply { writeText("x\n") }
        old.setLastModified(0L)
        val fresh = File(dir, "perf-2999-01-01.jsonl").apply { writeText("x\n") }
        PerfMonitor.prunePerfFiles(dir, System.currentTimeMillis())
        assertFalse(old.exists())
        assertTrue(fresh.exists())
    }
}
