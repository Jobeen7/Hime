// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** 皮肤包装配与布局 JSON 往返。 */
class BdsAssemblyTest {

    /** 本地解包助手（旧 BdsSkinReader.entriesWithBytes 已随假布局删除）。 */
    private fun entriesWithBytes(bytes: ByteArray): List<Pair<String, ByteArray>> {
        val out = mutableListOf<Pair<String, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) out += entry.name to zip.readBytes()
                entry = zip.nextEntry
            }
        }
        return out
    }

    private fun zip(files: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { z ->
            for ((name, content) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(content.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test fun assembleWhitespaceAndMeta() {
        val bytes = zip(
            mapOf(
                "Info.txt" to "name=TestSkin\n",
                "keys.txt" to "q w e r\nt y u i o\n",
                "bg.png" to "not-a-png-but-bytes",
            ),
        )
        val entries = entriesWithBytes(bytes)
        val layout = BdsAssembly.assemble(entries, "fallback")!!
        assertEquals("TestSkin", layout.name)
        assertEquals(2, layout.rows.size)
        assertEquals(4, layout.rows[0].size)
        assertEquals("bg.png", layout.style.backgroundPath)
    }

    @Test fun assembleIniPairs() {
        val bytes = zip(mapOf("layout.ini" to "Q=q\nA=a\n"))
        val layout = BdsAssembly.assemble(entriesWithBytes(bytes), "x")!!
        assertEquals(2, layout.rows.size)
        assertEquals("q", layout.rows[0][0].text)
    }

    @Test fun imageOnlyReturnsNullHonest() {
        val bytes = zip(mapOf("a.png" to "x", "b.jpg" to "y"))
        assertNull(BdsAssembly.assemble(entriesWithBytes(bytes), "x"))
        assertNull(BdsAssembly.assemble(emptyList(), "x"))
        assertNull(BdsAssembly.assemble(listOf("keys.txt" to "".toByteArray()), "x"))
    }

    @Test fun jsonRoundTrip() {
        val layout = CompatLayout(
            layoutId = "mine",
            name = "Mine",
            rows = listOf(
                listOf(CompatKey(label = "Q", text = "q", widthWeight = 1.5)),
                listOf(CompatKey(label = "Space", text = " ", widthWeight = 2.0)),
            ),
            style = CompatStyleSnapshot(backgroundPath = "bg.png"),
        )
        val json = CustomLayoutJson.toJson(layout)
        val back = CustomLayoutJson.fromJson(json, "mine")!!
        assertEquals("Mine", back.name)
        assertEquals(2, back.rows.size)
        assertEquals("q", back.rows[0][0].text)
        assertEquals(1.5, back.rows[0][0].widthWeight, 0.001)
        assertNotNull(CustomLayoutJson.toJson(layout).length)
        assertTrue(json.contains("\"rows\""))
    }

    @Test fun jsonInvalidReturnsNull() {
        assertNull(CustomLayoutJson.fromJson("not json", "x"))
        assertNull(CustomLayoutJson.fromJson("", "x"))
        assertNull(CustomLayoutJson.fromJson("{\"rows\":[]}", "x"))
    }
}
