// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.engine

import com.jobeen.hime.data.merge.IdsIndex
import com.jobeen.hime.data.merge.IdsLookup
import com.jobeen.hime.data.merge.PoetryPack
import com.jobeen.hime.data.merge.PoetryStore
import com.jobeen.hime.engine.data.EngineMessage.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-P-1/P-2：native 分页帧定帧（[frameNativeCandidatePage]）。
 *
 * 覆盖：确切总数的末页判定、总数未知时按本页条数判定、页内偏移
 * 还原全局下标、第 0 页不偏移。
 */
class NativeCandidateFrameTest {

    private fun candidates(n: Int, from: Int = 0): List<Candidate> =
        (0 until n).map { Candidate(index = from + it, text = "词$it") }

    @Test
    fun calculatorPrefix_arithmetic_returnsResult() {
        val out = calculatorPrefixCandidates("12*3", "")
        assertEquals(1, out.size)
        assertEquals("36", out[0].text)
        assertEquals(Candidate.TYPE_CALCULATOR, out[0].type)
        assertEquals(Candidate.CALCULATOR_INDEX_BASE, out[0].index)
        assertEquals("12*3", out[0].comment)
    }

    @Test
    fun calculatorPrefix_nonArithmetic_returnsEmpty() {
        assertTrue(calculatorPrefixCandidates("nihao", "nihao").isEmpty())
        assertTrue(calculatorPrefixCandidates("", "").isEmpty())
        assertTrue(calculatorPrefixCandidates("1/0", "1/0").isEmpty())
    }

    @Test
    fun calculatorPrefix_fallsBackToPreedit() {
        val out = calculatorPrefixCandidates("", "(2+3)*4")
        assertEquals(1, out.size)
        assertEquals("20", out[0].text)
    }

    // ---- E08 部件反查 IDS 前缀候选 ----

    private fun idsLoaded(): IdsIndex.Loaded {
        val entries = listOf(
            "林\t⿰木木",
            "杏\t⿱木口",
            "森\t⿱木林",
            "句\t⿰口勹",
            "明\t⿰日月",
            "木\t木",
            "口\t口",
        ).mapNotNull { IdsLookup.parseIdsLine(it) }
        return IdsIndex.Loaded(
            IdsLookup.buildIndex(entries),
            entries.associate { it.char to it.ids },
        )
    }

    @Test
    fun idsPrefix_components_returnsChars() {
        val out = idsLookupPrefixCandidates("I木木", idsLoaded())
        assertEquals(1, out.size)
        assertEquals("林", out[0].text)
        assertEquals(Candidate.TYPE_IDS_LOOKUP, out[0].type)
        assertEquals(Candidate.IDS_LOOKUP_INDEX_BASE, out[0].index)
        assertEquals("⿰木木", out[0].comment)
    }

    @Test
    fun idsPrefix_muKou_returnsXing() {
        val out = idsLookupPrefixCandidates("I木口", idsLoaded())
        assertEquals(listOf("杏"), out.map { it.text })
        assertEquals("⿱木口", out[0].comment)
    }

    @Test
    fun idsPrefix_mixedPinyin_returnsLin() {
        val out = idsLookupPrefixCandidates("Imumu", idsLoaded())
        assertEquals(listOf("林"), out.map { it.text })
    }

    @Test
    fun idsPrefix_nonQueryOrNoData_returnsEmpty() {
        val loaded = idsLoaded()
        assertTrue(idsLookupPrefixCandidates("lin", loaded).isEmpty())
        assertTrue(idsLookupPrefixCandidates("I", loaded).isEmpty())
        assertTrue(idsLookupPrefixCandidates("I木木", null).isEmpty())
        assertTrue(idsLookupPrefixCandidates("I日日", loaded).isEmpty())
    }

    // ---- E03 诗词提示前缀候选 ----

    private fun poetryLookup(): (String) -> List<PoetryStore.Hit> = { key ->
        when (key) {
            "静夜思" -> listOf(
                PoetryStore.Hit(
                    "tangshi1000", "唐诗1000首", PoetryPack.TYPE_TITLE,
                    "静夜思｜李白\n床前明月光，疑是地上霜。\n举头望明月，低头思故乡。",
                ),
            )
            "床前明月光" -> listOf(
                PoetryStore.Hit(
                    "mingju", "名句全集8767", PoetryPack.TYPE_LINE,
                    "床前明月光，疑是地上霜。——李白《静夜思》",
                ),
            )
            else -> emptyList()
        }
    }

    @Test
    fun poetryPrefix_title_returnsFullPoem() {
        val out = poetryPrefixCandidates(listOf("静夜思", "静夜"), poetryLookup())
        assertEquals(1, out.size)
        assertEquals(Candidate.TYPE_POETRY, out[0].type)
        assertEquals(Candidate.POETRY_INDEX_BASE, out[0].index)
        assertEquals("唐诗1000首", out[0].comment)
        assertTrue(out[0].text.contains("低头思故乡"))
    }

    @Test
    fun poetryPrefix_line_returnsFullPoem() {
        val out = poetryPrefixCandidates(listOf("床前明月光"), poetryLookup())
        assertEquals(1, out.size)
        assertEquals("名句全集8767", out[0].comment)
        assertTrue(out[0].text.contains("疑是地上霜"))
    }

    @Test
    fun poetryPrefix_noHitOrEmpty_returnsEmpty() {
        assertTrue(poetryPrefixCandidates(listOf("不存在的诗"), poetryLookup()).isEmpty())
        assertTrue(poetryPrefixCandidates(emptyList(), poetryLookup()).isEmpty())
        assertTrue(poetryPrefixCandidates(listOf("静夜思"), poetryLookup(), maxResults = 0).isEmpty())
    }

    @Test
    fun firstPage_knownTotal_notLast_noOffset() {
        val (list, page, isLast) = frameNativeCandidatePage(
            candidates = candidates(6),
            total = 30,
            pageSize = 6,
            pageNo = 0,
            bulkLimit = 24,
        )
        assertEquals(0, page)
        assertFalse(isLast)
        assertEquals((0 until 6).toList(), list.map { it.index })
    }

    @Test
    fun lastPage_knownTotal_isLast_withOffset() {
        val (list, page, isLast) = frameNativeCandidatePage(
            candidates = candidates(6),
            total = 30,
            pageSize = 6,
            pageNo = 4,
            bulkLimit = 24,
        )
        assertEquals(4, page)
        assertTrue(isLast)
        // 第 4 页起于全局 24：窗口内下标 0..5 还原为 24..29。
        assertEquals((24 until 30).toList(), list.map { it.index })
    }

    @Test
    fun unknownTotal_fullBulk_notLast() {
        val (_, _, isLast) = frameNativeCandidatePage(
            candidates = candidates(24),
            total = -1,
            pageSize = 6,
            pageNo = 1,
            bulkLimit = 24,
        )
        assertFalse(isLast)
    }

    @Test
    fun unknownTotal_shortPage_isLast() {
        val (list, page, isLast) = frameNativeCandidatePage(
            candidates = candidates(10),
            total = -1,
            pageSize = 6,
            pageNo = 1,
            bulkLimit = 24,
        )
        assertEquals(1, page)
        assertTrue(isLast)
        assertEquals((6 until 16).toList(), list.map { it.index })
    }

    @Test
    fun unknownPageSize_noOffset_notLastWhenFull() {
        val (list, _, isLast) = frameNativeCandidatePage(
            candidates = candidates(24),
            total = -1,
            pageSize = 0,
            pageNo = 0,
            bulkLimit = 24,
        )
        assertFalse(isLast)
        assertEquals((0 until 24).toList(), list.map { it.index })
    }

    // 1.8：生僻字补字帧沿用入帧的页号／末页。旧实现硬编码页号 0、
    // 末页 false，翻页后的补字帧会把面板打回首屏、末页判定也丢了。
    @Test
    fun supplementedFrame_keepsPageAndLastPage() {
        val frame = supplementedCandidateFrame(
            list = candidates(10),
            highlighted = 0,
            total = 30,
            spellings = listOf("qu"),
            firstRawInput = "qu",
            page = 2,
            isLastPage = true,
            isDeleted = { false },
        )
        assertTrue(frame != null)
        assertEquals(2, frame!!.page)
        assertTrue(frame.isLastPage)
        // 补字本身口径不变：佢插到第 10 位，总数 +1。
        assertEquals(11, frame.list.size)
        assertEquals("佢", frame.list[9].text)
        assertEquals(31, frame.total)
    }

    @Test
    fun supplementedFrame_noSupplement_returnsNull() {
        assertEquals(
            null,
            supplementedCandidateFrame(
                list = candidates(10),
                highlighted = 0,
                total = 30,
                spellings = listOf("zzz"),
                firstRawInput = "zzz",
                page = 2,
                isLastPage = true,
                isDeleted = { false },
            ),
        )
    }
}
