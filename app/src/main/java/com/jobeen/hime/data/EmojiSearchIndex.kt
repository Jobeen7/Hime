// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * §3.1-2 表情搜索：关键词索引（懒加载）+ 匹配纯函数。
 *
 * 索引是静态 JSON（`assets/emoji-search.json`，emoji -> 关键词列表），
 * 由 `tools/gen-emoji-search-index.py` 按 Hime `EmojiTable` 子集从
 * CLDR 注释 + 领土名派生，不搬全量。加载失败回落为空表，搜索退化
 * 为组名 + 字面匹配，不崩。
 *
 * 匹配规则（与机制笔记的 `emojiSearchMatches` 同义）：不区分大小写
 * 的子串包含，三者任一成立即命中——组名 / 符号本身 / 任一关键词。
 * 无评分、无排序：结果按目录顺序（组序 → 组内符号序）收集并去重。
 */
object EmojiSearchIndex {

    private const val ASSET_PATH = "emoji-search.json"

    @Volatile
    private var cached: Map<String, List<String>>? = null

    /** 纯函数：解析索引 JSON；非法内容回落为空表。 */
    fun parse(jsonText: String): Map<String, List<String>> = runCatching {
        Json.parseToJsonElement(jsonText).jsonObject.entries.mapNotNull { (key, value) ->
            val words = (value as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
                .orEmpty()
            if (words.isEmpty()) null else key to words
        }.toMap()
    }.getOrDefault(emptyMap())

    /**
     * 懒加载索引（仅首次调用读 assets，之后复用缓存）。
     * 读失败记空表回落——调用方不需处理异常。
     */
    fun load(context: Context): Map<String, List<String>> {
        cached?.let { return it }
        val loaded = runCatching {
            context.assets.open(ASSET_PATH).bufferedReader().use { parse(it.readText()) }
        }.getOrDefault(emptyMap())
        cached = loaded
        return loaded
    }

    /** 匹配三条件；空查询不命中（空查询由 [search] 处理为分组浏览）。 */
    fun matches(
        groupName: String,
        symbol: String,
        query: String,
        terms: Map<String, List<String>>,
    ): Boolean {
        if (query.isBlank()) return false
        if (groupName.contains(query, ignoreCase = true)) return true
        if (symbol.contains(query, ignoreCase = true)) return true
        return terms[symbol].orEmpty().any { it.contains(query, ignoreCase = true) }
    }

    /**
     * 全目录线性扫描：空查询返回分组浏览（目录顺序、去重后全部符号）；
     * 非空返回命中符号（目录顺序、去重）。每击键一次调用方重新算，
     * 子集仅 1,920 条，无缓存、无防抖（待实测输入延迟，见施工报告）。
     */
    fun search(
        table: List<Pair<Symbol.Category, Array<String>>>,
        groupNames: Map<String, String>,
        query: String,
        terms: Map<String, List<String>>,
    ): List<String> {
        val seen = LinkedHashSet<String>()
        for ((category, symbols) in table) {
            val groupName = groupNames[category.label].orEmpty()
            for (symbol in symbols) {
                if (query.isBlank() || matches(groupName, symbol, query, terms)) {
                    seen.add(symbol)
                }
            }
        }
        return seen.toList()
    }
}
