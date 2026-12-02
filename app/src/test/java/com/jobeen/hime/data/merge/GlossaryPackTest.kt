// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.io.File
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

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

    // 合成包按真实数据形态：中文 key → 英文义项（CC-CEDICT 形态）。
    private val sample = listOf(
        "学习" to listOf(GlossaryPack.Sense("learn; to study", 2, 0, 0)),
        "你好" to listOf(
            GlossaryPack.Sense("hello; hi", 0, 0, 0),
            GlossaryPack.Sense("hi", 9, 0, 0),
        ),
        "世界" to listOf(GlossaryPack.Sense("world", 0, 0, 0)),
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
        val senses = pack.lookup("你好")!!
        assertEquals(2, senses.size)
        assertEquals("hello; hi", senses[0].text)
        assertEquals(0, senses[0].pos)
        assertEquals("hi", senses[1].text)
        assertEquals(9, senses[1].pos)
    }

    @Test
    fun lookup_missReturnsNull() {
        val pack = GlossaryPack.open(tempPack(buildPack(sample)))!!
        assertNull(pack.lookup("你"))
        assertNull(pack.lookup("你好好"))
        assertNull(pack.lookup("HELLO"))
        assertNull(pack.lookup(""))
    }

    @Test
    fun lookup_singleSenseEntry() {
        val pack = GlossaryPack.open(tempPack(buildPack(sample)))!!
        val senses = pack.lookup("学习")!!
        assertEquals(1, senses.size)
        assertEquals("learn; to study", senses[0].text)
        assertEquals(2, senses[0].pos)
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
        assertEquals(1, pack.lookup("学习")!!.size)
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
        // key 是中文词、义项是英文（CC-CEDICT 形态，与 Python 独立解析一致）。
        val study = pack.lookup("学习")
        assertTrue(study != null && study.isNotEmpty())
        assertEquals("learn; to study", study.first().text)
        assertEquals(2, study.first().pos)
        val hello = pack.lookup("你好")
        assertTrue(hello != null && hello.isNotEmpty())
        assertEquals("hello; hi", hello.first().text)
        assertNull(pack.lookup("zzzqqqx"))
        assertNull(pack.lookup("hello"))
    }
}
