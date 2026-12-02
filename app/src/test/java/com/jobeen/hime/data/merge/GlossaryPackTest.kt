// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * GlossaryPack（.bge 读取器）单测：用测试内小 Builder 现场拼一个最小合法包，
 * 再对真实随包文件（`assets/glossary/glossary-en-cedict-1.0.bge`）做头校验。
 * 真实大包只读头、不 mmap 全量比对（单测不依赖 8MB 资产是否已拷贝）。
 */
class GlossaryPackTest {

    /** 最小合法 .bge 生成器：见 [TestGlossaryPack]。 */
    private fun buildPack(
        entries: List<Pair<String, List<GlossaryPack.Sense>>>,
        lang: Int = GlossaryPack.LANG_EN,
    ): ByteArray = TestGlossaryPack.build(entries, lang)

    private fun tempPack(bytes: ByteArray): File {
        val f = File.createTempFile("glossary-test-", ".bge")
        f.writeBytes(bytes)
        f.deleteOnExit()
        return f
    }

    private val sample = listOf(
        "apple" to listOf(GlossaryPack.Sense("苹果", 1, 0, 0)),
        "hello" to listOf(
            GlossaryPack.Sense("你好", 0, 0, 0),
            GlossaryPack.Sense("喂", 9, 0, 0),
        ),
        "world" to listOf(GlossaryPack.Sense("世界", 1, 0, 0)),
    )

    @Test
    fun open_readsHeader() {
        val pack = GlossaryPack.open(tempPack(buildPack(sample)))!!
        assertEquals(3, pack.entryCount)
        assertEquals(4, pack.senseCount)
        assertEquals(GlossaryPack.LANG_EN, pack.lang)
    }

    @Test
    fun lookup_hitReturnsAllSensesInOrder() {
        val pack = GlossaryPack.open(tempPack(buildPack(sample)))!!
        val senses = pack.lookup("hello")!!
        assertEquals(2, senses.size)
        assertEquals("你好", senses[0].text)
        assertEquals(0, senses[0].pos)
        assertEquals("喂", senses[1].text)
        assertEquals(9, senses[1].pos)
    }

    @Test
    fun lookup_missReturnsNull() {
        val pack = GlossaryPack.open(tempPack(buildPack(sample)))!!
        assertNull(pack.lookup("hell"))
        assertNull(pack.lookup("helloo"))
        assertNull(pack.lookup("HELLO"))
        assertNull(pack.lookup(""))
    }

    @Test
    fun lookup_singleSenseEntry() {
        val pack = GlossaryPack.open(tempPack(buildPack(sample)))!!
        val senses = pack.lookup("apple")!!
        assertEquals(1, senses.size)
        assertEquals("苹果", senses[0].text)
        assertEquals(1, senses[0].pos)
    }

    @Test
    fun open_badMagic_returnsNull() {
        val bytes = buildPack(sample)
        bytes[0] = 0x00
        assertNull(GlossaryPack.open(tempPack(bytes)))
    }

    @Test
    fun open_truncated_returnsNull() {
        assertNull(GlossaryPack.open(tempPack(ByteArray(20))))
        assertNull(GlossaryPack.open(tempPack(ByteArray(0))))
    }

    @Test
    fun open_missingFile_returnsNull() {
        assertNull(GlossaryPack.open(File("/nonexistent/glossary-en-cedict-1.0.bge")))
    }

    @Test
    fun header_langJa_readsAsJa() {
        val pack = GlossaryPack.open(tempPack(buildPack(sample, lang = 0x00006A61)))!!
        assertEquals(0x00006A61, pack.lang)
        // 读取器本身不拦语言；拦语言是 GlossaryStore 的职责（Q35）。
        assertEquals(1, pack.lookup("apple")!!.size)
    }

    @Test
    fun bundledAsset_headerMatchesLicenseClaim() {
        // 随包真实文件只做头校验：114,891 词 / 187,420 义项，与
        // LICENSE-CC-CEDICT.txt 一致；文件缺失时跳过不断言（worktree 未拷资产时）。
        val asset = File("src/main/assets/glossary/glossary-en-cedict-1.0.bge")
        if (!asset.isFile) return
        val pack = GlossaryPack.open(asset)!!
        assertEquals(GlossaryPack.LANG_EN, pack.lang)
        assertEquals(114891, pack.entryCount)
        assertEquals(187420, pack.senseCount)
        val hello = pack.lookup("hello")
        assertTrue(hello != null && hello.isNotEmpty())
        val study = pack.lookup("study")
        assertTrue(study != null && study.isNotEmpty())
        assertNull(pack.lookup("zzzqqqx"))
    }
}
