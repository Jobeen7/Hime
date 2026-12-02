// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** E03 诗词提示查询（纯函数，查库由假函数注入）。 */
class PoetryLookupTest {

    private fun hit(pack: String, type: Int, text: String) =
        PoetryStore.Hit(packId = pack, packTitle = "包$pack", type = type, text = text)

    private val table = mapOf(
        "静夜思" to listOf(
            hit("tangshi1000", PoetryPack.TYPE_TITLE, "静夜思｜李白\n床前明月光，疑是地上霜。\n举头望明月，低头思故乡。"),
        ),
        "床前明月光" to listOf(
            hit("mingju", PoetryPack.TYPE_LINE, "床前明月光，疑是地上霜。——李白《静夜思》"),
            // 与唐诗包同一首的另一版本：正文不同，两条都留（去重只看正文）。
            hit("tangshi1000", PoetryPack.TYPE_LINE, "静夜思｜李白\n床前明月光，疑是地上霜。\n举头望明月，低头思故乡。"),
        ),
        "水调歌头" to listOf(
            hit("songci1000", PoetryPack.TYPE_TITLE, "水调歌头｜苏轼\n明月几时有？把酒问青天。"),
        ),
    )

    @Test fun queryKeys_wholeAndLines() {
        assertEquals(listOf("静夜思"), PoetryLookup.queryKeys("静夜思"))
        assertEquals(
            listOf("床前明月光，疑是地上霜。\n举头望明月，低头思故乡。", "床前明月光，疑是地上霜。", "举头望明月，低头思故乡。"),
            PoetryLookup.queryKeys("床前明月光，疑是地上霜。\n举头望明月，低头思故乡。"),
        )
        assertEquals(emptyList<String>(), PoetryLookup.queryKeys("春"))
        assertEquals(emptyList<String>(), PoetryLookup.queryKeys("  "))
    }

    @Test fun query_title_returnsFullPoem() {
        val out = PoetryLookup.query(listOf("静夜思"), { table[it].orEmpty() })
        assertEquals(1, out.size)
        assertEquals("tangshi1000", out[0].packId)
        assertTrue(out[0].text.contains("低头思故乡"))
    }

    @Test fun query_line_returnsFullPoem() {
        val out = PoetryLookup.query(listOf("床前明月光"), { table[it].orEmpty() })
        assertEquals(2, out.size)
        // 最长的排第一：唐诗整首比名句摘录长。
        assertEquals("tangshi1000", out[0].packId)
        assertEquals("mingju", out[1].packId)
    }

    @Test fun query_dedupesSameText() {
        val dup = mapOf(
            "静夜思" to listOf(
                hit("a", PoetryPack.TYPE_TITLE, "同文"),
                hit("b", PoetryPack.TYPE_TITLE, "同文"),
            ),
        )
        val out = PoetryLookup.query(listOf("静夜思"), { dup[it].orEmpty() })
        assertEquals(1, out.size)
        assertEquals("a", out[0].packId)
    }

    @Test fun query_minTitleLen_filtersShortTitle() {
        // “春晓”2 字：门槛 3 时不提示，门槛 2 时提示。
        val t = mapOf("春晓" to listOf(hit("tangshi1000", PoetryPack.TYPE_TITLE, "春晓｜孟浩然\n春眠不觉晓。")))
        assertTrue(PoetryLookup.query(listOf("春晓"), { t[it].orEmpty() }, minTitleLen = 3).isEmpty())
        assertEquals(1, PoetryLookup.query(listOf("春晓"), { t[it].orEmpty() }, minTitleLen = 2).size)
    }

    @Test fun query_minSegLen_filtersShortLine() {
        // 分句“明月”2 字：门槛 4 时不提示，门槛 2 时提示。
        val t = mapOf("明月" to listOf(hit("mingju", PoetryPack.TYPE_LINE, "明月出天山。")))
        assertTrue(PoetryLookup.query(listOf("明月"), { t[it].orEmpty() }, minSegLen = 4).isEmpty())
        assertEquals(1, PoetryLookup.query(listOf("明月"), { t[it].orEmpty() }, minSegLen = 2).size)
    }

    @Test fun query_maxResults_caps() {
        val many = (1..5).associate { "诗$it" to listOf(hit("p", PoetryPack.TYPE_TITLE, "正文$it")) }
        val texts = (1..5).map { "诗$it" }
        val out = PoetryLookup.query(texts, { many[it].orEmpty() }, maxResults = 3)
        assertEquals(3, out.size)
    }

    @Test fun query_emptyOrNoHit_returnsEmpty() {
        assertTrue(PoetryLookup.query(emptyList(), { table[it].orEmpty() }).isEmpty())
        assertTrue(PoetryLookup.query(listOf("不存在"), { table[it].orEmpty() }).isEmpty())
        assertTrue(PoetryLookup.query(listOf("静夜思"), { table[it].orEmpty() }, maxResults = 0).isEmpty())
        assertTrue(PoetryLookup.query(listOf("静夜思"), { throw RuntimeException("boom") }).isEmpty())
    }
}
