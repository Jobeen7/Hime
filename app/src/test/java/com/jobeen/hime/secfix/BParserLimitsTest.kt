// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.secfix

import com.jobeen.hime.data.merge.ClipboardSync
import com.jobeen.hime.data.merge.ContactIndex
import com.jobeen.hime.data.merge.DictLiveImport
import com.jobeen.hime.data.merge.FuzzyPatch
import com.jobeen.hime.data.merge.GlossaryPack
import com.jobeen.hime.data.merge.LayoutConvert
import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.data.merge.NeighborCorrection
import com.jobeen.hime.data.merge.PoetryLookup
import com.jobeen.hime.data.merge.PoetryPack
import com.jobeen.hime.data.merge.PoetryStore
import com.jobeen.hime.data.merge.SentenceLearnStore
import com.jobeen.hime.data.merge.SentenceLearner
import com.jobeen.hime.data.merge.SyllableSegmenter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B 组：解析器/词包/导入的资源上限与数据完整性。 */
class BParserLimitsTest {

    @Test
    fun yaml_deepFlow_doesNotCrash() {
        val deep = "a: " + "[".repeat(5000) + "]".repeat(5000)
        // 不抛 StackOverflowError 即通过（结果可为空/标量兜底）。
        LayoutImport.parseYaml(deep)
        LayoutImport.parseTree(deep)
    }

    @Test
    fun yaml_deepBlock_doesNotCrash() {
        val text = buildString {
            for (i in 0 until 500) append(" ".repeat(i)).append("k$i:\n")
            append(" ".repeat(500)).append("v: 1\n")
        }
        LayoutImport.parseYaml(text)
    }

    @Test
    fun yaml_aliasBudget_sharedAcrossListItems() {
        val anchor = (0 until 100).joinToString("\n") { "  k$it: v$it" }
        val items = (0 until 50).joinToString("\n") { "- key: *big" }
        val text = "big: &big\n$anchor\nlist:\n$items\n"
        val tree = LayoutImport.parseTree(text)
        val rendered = tree.toString()
        // 预算 1000、每份展开约 101 节点：至多约 9 份完整展开。
        val expansions = rendered.split("v0").size - 1
        assertTrue("expansions=$expansions", expansions <= 12)
    }

    @Test
    fun syllable_noSegmentation_isFast() {
        val input = "xian".repeat(15) + "xib"
        val start = System.nanoTime()
        val out = SyllableSegmenter.segment(input)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertEquals(input, out.joinToString(""))
        assertTrue("elapsed=${elapsedMs}ms", elapsedMs < 2000)
    }

    @Test
    fun clipboardSync_examinesBoundedPrefix() {
        val dup = (0 until 5000).map { ClipboardSync.Entry("same", "t", 1) }
        val late = ClipboardSync.Entry("late", "late-text", 1)
        val diff = ClipboardSync.diff(emptyList(), dup + late)
        assertFalse(diff.add.any { it.id == "late" })
        assertTrue(diff.add.size <= ClipboardSync.MAX_ENTRIES)
    }

    @Test
    fun contactGuard_bracketAndLongNames_blocked() {
        val longName = "张".repeat(50)
        val index = ContactIndex.build(
            listOf(
                ContactIndex.RawContact("张三(公司)", listOf("13800000000")),
                ContactIndex.RawContact(longName, emptyList()),
            ),
        ) { null }
        assertTrue(index.containsText("张三(公司)"))
        assertTrue(index.containsText(longName))
    }

    @Test
    fun dictImport_oversized_rejectedBeforeParse() {
        val parsed = DictLiveImport.parseImportText("词 1\n".repeat(200_000))
        assertTrue(parsed.entries.isEmpty())
    }

    @Test
    fun fuzzy_unterminatedMarker_keepsRest() {
        val yaml = "patch:\n  # BEGIN hime-fuzzy\n  keep: me\n"
        val out = FuzzyPatch.applyToCustomYaml(yaml, emptySet())
        assertTrue(out.contains("keep: me"))
    }

    @Test
    fun neighbor_restoreRejectsNonNeighbor() {
        NeighborCorrection.clearAll()
        try {
            NeighborCorrection.restore(mapOf(('q' to 'p') to 99, ('q' to 'w') to 99))
            assertEquals('w', NeighborCorrection.correct('q'))
            NeighborCorrection.clearAll()
            NeighborCorrection.restore(mapOf(('q' to 'p') to 99))
            assertEquals('q', NeighborCorrection.correct('q'))
        } finally {
            NeighborCorrection.clearAll()
        }
    }

    @Test
    fun sentence_longRejected() {
        val learner = SentenceLearner()
        assertFalse(learner.record("句".repeat(5000), 1L, false, true))
        assertTrue(SentenceLearnStore.decode("x".repeat(600_000)).isEmpty())
        val key = "句".repeat(600)
        assertTrue(SentenceLearnStore.decode("$key=1").isEmpty())
    }

    @Test
    fun layoutConvert_roundTrip_noInjection() {
        val keys = listOf(LayoutImport.KeyDef("a\nb: c", "x\ny: z"))
        val back = LayoutImport.parseYaml(LayoutConvert.toYaml(keys))
        assertEquals(1, back.size)
        assertEquals("x\ny: z", back[0].value)
        val ini = LayoutImport.parseIni(LayoutConvert.toIni(keys))
        assertEquals(1, ini.size)
    }

    @Test
    fun poetryPack_badHeader_rejected() {
        val dir = Files.createTempDirectory("b-poetry").toFile()
        try {
            fun pack(name: String, mutate: (ByteBuffer) -> Unit): File {
                val buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
                buf.put("BWX1".toByteArray(Charsets.US_ASCII))
                buf.putShort(4, 1); buf.putShort(6, 0)
                buf.putInt(8, 1) // keyCount
                buf.putInt(12, 1) // recCount
                buf.putInt(16, 1) // contentCount
                buf.putInt(20, 16) // arenaSize
                buf.putInt(24, 2) // hashCap
                buf.putInt(28, 48); buf.putInt(32, 56); buf.putInt(36, 68)
                buf.putInt(40, 72); buf.putInt(44, 80)
                mutate(buf)
                return File(dir, name).apply { writeBytes(buf.array()) }
            }
            // hashCap 非 2 的幂
            assertNull(PoetryPack.open(pack("a.bwx") { it.putInt(24, 3) }))
            // 偏移越界
            assertNull(PoetryPack.open(pack("b.bwx") { it.putInt(28, 100_000) }))
            // arena 越界
            assertNull(PoetryPack.open(pack("c.bwx") { it.putInt(20, 100_000) }))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun poetryStore_copyCapped_stopsAtLimit() {
        val infinite = object : InputStream() {
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b.fill(0, off, off + len)
                return len
            }
        }
        val sink = object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) = Unit
        }
        assertFalse(PoetryStore.copyCapped(infinite, sink))
    }

    @Test
    fun poetryLookup_capsKeysAndHits() {
        val texts = (0 until 500).map { "标题$it\n分句$it" }
        var lookups = 0
        val hits = PoetryLookup.query(texts, { lookups++; emptyList() })
        assertTrue(hits.isEmpty())
        assertTrue("lookups=$lookups", lookups <= 32)
    }

    @Test
    fun glossaryPack_badHeader_rejected() {
        val dir = Files.createTempDirectory("b-glossary").toFile()
        try {
            val buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
            buf.put("BGE1".toByteArray(Charsets.US_ASCII))
            buf.putInt(12, 10) // entryCount
            buf.putInt(16, 10) // senseCount
            buf.putInt(20, 100_000) // offKeys 越界
            buf.putInt(24, 48); buf.putInt(28, 148); buf.putInt(32, 16)
            val file = File(dir, "x.bge").apply { writeBytes(buf.array()) }
            assertNull(GlossaryPack.open(file))
        } finally {
            dir.deleteRecursively()
        }
    }
}
