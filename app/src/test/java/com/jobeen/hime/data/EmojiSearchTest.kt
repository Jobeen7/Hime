// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.1-2 表情搜索（机制笔记测试计划 5 组，先 RED 后 GREEN）。
 *
 * 核查级别：本文件为 JVM 单测级；Gradle 本轮因内存不足未执行
 * （见施工报告），测试由协调器后补执行，此处不报成已通过。
 */
class EmojiSearchTest {

    @After
    fun resetSession() {
        // 会话是进程内单例：每个用例后复位，免用例间互相污染。
        EmojiSearchSession.clear()
    }

    // ---------- 1. 匹配纯函数 ----------

    private val terms = mapOf(
        "🐶" to listOf("狗脸", "宠物", "狗", "dog face", "dog", "pet"),
        "🐱" to listOf("猫脸", "猫", "cat face", "cat"),
        "🇨🇳" to listOf("CN", "中国", "China"),
    )
    private val smallTable = listOf(
        Symbol.Category("😀") to arrayOf("😀", "🐶"),
        Symbol.Category("🌸") to arrayOf("🐶", "🐱"),
    )

    @Test
    fun chineseKeywordMatches() {
        assertTrue(EmojiSearchIndex.matches("动物与自然", "🐶", "狗", terms))
    }

    @Test
    fun englishSubstringIgnoresCase() {
        assertTrue(EmojiSearchIndex.matches("动物与自然", "🐶", "DOG", terms))
        assertTrue(EmojiSearchIndex.matches("动物与自然", "🐶", "pup", mapOf("🐶" to listOf("puppy"))))
    }

    @Test
    fun groupNameMatchesWholeGroup() {
        assertTrue(EmojiSearchIndex.matches("动物与自然", "🐶", "动物", terms))
        assertTrue(EmojiSearchIndex.matches("动物与自然", "🐱", "自然", terms))
    }

    @Test
    fun literalEmojiMatches() {
        assertTrue(EmojiSearchIndex.matches("动物与自然", "🐶", "🐶", terms))
    }

    @Test
    fun unrelatedQueryDoesNotMatch() {
        assertFalse(EmojiSearchIndex.matches("动物与自然", "🐶", "汽车", terms))
        assertFalse(EmojiSearchIndex.matches("动物与自然", "🐱", "狗", terms))
    }

    @Test
    fun blankQueryMatchesNothing() {
        assertFalse(EmojiSearchIndex.matches("动物与自然", "🐶", "", terms))
        assertFalse(EmojiSearchIndex.matches("动物与自然", "🐶", "   ", terms))
    }

    @Test
    fun blankQuerySearchReturnsBrowseOrderDistinct() {
        val names = mapOf("😀" to "表情符号", "🌸" to "动物与自然")
        assertEquals(
            listOf("😀", "🐶", "🐱"),
            EmojiSearchIndex.search(smallTable, names, "", terms),
        )
    }

    @Test
    fun searchFiltersInTableOrderAndDedupes() {
        val names = mapOf("😀" to "表情符号", "🌸" to "动物与自然")
        // 🐶 在两组都出现：结果只留一次，按目录首次出现顺序。
        assertEquals(listOf("🐶"), EmojiSearchIndex.search(smallTable, names, "狗", terms))
        assertEquals(listOf("🐱"), EmojiSearchIndex.search(smallTable, names, "猫", terms))
    }

    @Test
    fun searchWithRealIndexFindsDogAndChina() {
        val index = loadRealIndex()
        val names = mapOf("🌸" to "动物与自然", "🏁" to "旗子")
        val table = listOf(
            Symbol.Category("🌸") to arrayOf("🐶", "🐱"),
            Symbol.Category("🏁") to arrayOf("🇨🇳", "🇺🇸"),
        )
        assertTrue(EmojiSearchIndex.search(table, names, "狗", index).contains("🐶"))
        assertTrue(EmojiSearchIndex.search(table, names, "DOG", index).contains("🐶"))
        assertTrue(EmojiSearchIndex.search(table, names, "中国", index).contains("🇨🇳"))
        assertTrue(EmojiSearchIndex.search(table, names, "China", index).contains("🇨🇳"))
    }

    // ---------- 2. 索引覆盖（双向零差集） ----------

    @Test
    fun indexKeysEqualEmojiTableBothWays() {
        val index = loadRealIndex()
        val tableSymbols = EmojiTable.flatMap { (_, symbols) -> symbols.toList() }.toSet()
        val missing = tableSymbols - index.keys
        val extra = index.keys - tableSymbols
        assertTrue("index missing table symbols: ${missing.take(5)}", missing.isEmpty())
        assertTrue("index has symbols outside table: ${extra.take(5)}", extra.isEmpty())
    }

    @Test
    fun everyIndexEntryNonEmptyAndDeduped() {
        val index = loadRealIndex()
        val empty = index.filter { (_, words) -> words.isEmpty() }.keys
        val dupes = index.filter { (_, words) -> words.size != words.toSet().size }.keys
        assertTrue("empty keyword lists: ${empty.take(5)}", empty.isEmpty())
        assertTrue("duplicate keywords within entry: ${dupes.take(5)}", dupes.isEmpty())
    }

    @Test
    fun flagEntriesHaveRegionCodeAndNames() {
        val index = loadRealIndex()
        val china = index["🇨🇳"].orEmpty()
        assertTrue(china.contains("CN"))
        assertTrue(china.contains("中国"))
        assertTrue(china.contains("China"))
    }

    // ---------- 3. 最近使用分段 ----------

    @Test
    fun recordRecentMovesToFrontAndDedupes() {
        val after = recordRecent(listOf("😀", "🐶"), "🐱")
        assertEquals(listOf("🐱", "😀", "🐶"), after)
        val again = recordRecent(after, "😀")
        assertEquals(listOf("😀", "🐱", "🐶"), again)
    }

    @Test
    fun recordRecentCapsAtMax() {
        var list = emptyList<String>()
        for (i in 0 until 60) list = recordRecent(list, "e$i")
        assertEquals(EmojiSearchSession.RECENT_MAX, list.size)
        assertEquals("e59", list.first())
        assertEquals("e10", list.last())
    }

    @Test
    fun recentSectionsEmptyShowsSmileyOnly() {
        val smiley = (0 until 40).map { "s$it" }
        assertEquals(smiley.take(25), buildRecentSections(emptyList(), smiley))
    }

    @Test
    fun recentSectionsFullHidesSmiley() {
        val recent = (0 until 25).map { "r$it" }
        val smiley = (0 until 40).map { "s$it" }
        assertEquals(recent, buildRecentSections(recent, smiley))
    }

    @Test
    fun recentSectionsPartialFillsToViewport() {
        val recent = (0 until 10).map { "r$it" }
        val smiley = (0 until 40).map { "s$it" }
        assertEquals(recent + smiley.take(15), buildRecentSections(recent, smiley))
    }

    @Test
    fun recentSectionsOverViewportShowsAllRecentNoSmiley() {
        val recent = (0 until 30).map { "r$it" }
        val smiley = (0 until 40).map { "s$it" }
        assertEquals(recent, buildRecentSections(recent, smiley))
    }

    // ---------- 4. 输入路由（纯函数，Hime 实际接线点：提交截获 + 退格） ----------

    @Test
    fun commitWhenInactiveIsNotConsumed() {
        val (state, consumed) = EmojiSearchRouting.applyCommit(
            EmojiSearchState(query = "", active = false), "狗",
        )
        assertFalse(consumed)
        assertEquals("", state.query)
    }

    @Test
    fun commitWhenActiveAppendsToQuery() {
        val (state, consumed) = EmojiSearchRouting.applyCommit(
            EmojiSearchState(query = "狗", active = true), "猫",
        )
        assertTrue(consumed)
        assertEquals("狗猫", state.query)
        assertTrue(state.active)
    }

    @Test
    fun commitNewlineExitsCaptureKeepsQuery() {
        // 回车退出搜索（查询保留，回板仍显示结果）。
        val (state, consumed) = EmojiSearchRouting.applyCommit(
            EmojiSearchState(query = "狗", active = true), "\n",
        )
        assertTrue(consumed)
        assertEquals("狗", state.query)
        assertFalse(state.active)
    }

    @Test
    fun commitStripsNewlinesFromAppendedText() {
        val (state, consumed) = EmojiSearchRouting.applyCommit(
            EmojiSearchState(query = "", active = true), "狗\n",
        )
        assertTrue(consumed)
        assertEquals("狗", state.query)
        assertTrue(state.active)
    }

    @Test
    fun backspaceWhenComposingPassesToEngine() {
        // 组字中退格归引擎删拼音，查询不变。
        val (state, consumed) = EmojiSearchRouting.applyBackspace(
            EmojiSearchState(query = "狗", active = true), isComposing = true,
        )
        assertFalse(consumed)
        assertEquals("狗", state.query)
    }

    @Test
    fun backspaceWhenNotComposingEditsQuery() {
        val (state, consumed) = EmojiSearchRouting.applyBackspace(
            EmojiSearchState(query = "狗猫", active = true), isComposing = false,
        )
        assertTrue(consumed)
        assertEquals("狗", state.query)
    }

    @Test
    fun backspaceDropsWholeCodePoint() {
        // 末尾是代理对（emoji）时两个 UTF-16 单元一起删。
        val (state, consumed) = EmojiSearchRouting.applyBackspace(
            EmojiSearchState(query = "狗🐶", active = true), isComposing = false,
        )
        assertTrue(consumed)
        assertEquals("狗", state.query)
    }

    @Test
    fun backspaceEmptyQueryExitsCaptureAndPassesThrough() {
        // F5 修法①：查询已空时退格退出捕获并放行（首下只退出、不删字；
        // 第二下恢复正常删字）。旧行为是截获吞掉，主键盘上无退出路径。
        val (state, consumed) = EmojiSearchRouting.applyBackspace(
            EmojiSearchState(query = "", active = true), isComposing = false,
        )
        assertFalse(consumed)
        assertFalse(state.active)
        assertEquals("", state.query)
    }

    @Test
    fun commitNewlineWithEmptyQueryExitsCaptureAndPassesThrough() {
        // F5 修法①同口径：查询已空时回车退出捕获并放行，不丢换行。
        val (state, consumed) = EmojiSearchRouting.applyCommit(
            EmojiSearchState(query = "", active = true), "\n",
        )
        assertFalse(consumed)
        assertFalse(state.active)
        assertEquals("", state.query)
    }

    @Test
    fun backspaceWhenInactivePassesToEngine() {
        val (state, consumed) = EmojiSearchRouting.applyBackspace(
            EmojiSearchState(query = "狗", active = false), isComposing = false,
        )
        assertFalse(consumed)
        assertEquals("狗", state.query)
    }

    // ---------- 5. 回归锚点：浏览态不受搜索影响 ----------

    @Test
    fun parseMalformedIndexFallsBackToEmpty() {
        assertEquals(emptyMap<String, List<String>>(), EmojiSearchIndex.parse("{not json"))
        assertEquals(emptyMap<String, List<String>>(), EmojiSearchIndex.parse(""))
    }

    @Test
    fun matchesWithEmptyTermsStillMatchesGroupAndLiteral() {
        // 索引加载失败时搜索退化为组名 + 字面匹配，不崩。
        assertTrue(EmojiSearchIndex.matches("动物与自然", "🐶", "动物", emptyMap()))
        assertTrue(EmojiSearchIndex.matches("动物与自然", "🐶", "🐶", emptyMap()))
        assertFalse(EmojiSearchIndex.matches("动物与自然", "🐶", "狗", emptyMap()))
    }

    // ---------- 辅助 ----------

    /** 读真实索引产物：单测工作目录可能是模块目录或仓库根，两者都试（既有先例）。 */
    private fun loadRealIndex(): Map<String, List<String>> {
        val candidates = listOf(
            File("src/main/assets/emoji-search.json"),
            File("app/src/main/assets/emoji-search.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("emoji-search.json not found at ${candidates.map { it.path }}")
        return EmojiSearchIndex.parse(file.readText())
    }
}
