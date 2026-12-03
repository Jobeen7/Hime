// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard

import java.io.File
import java.net.URLEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F13b 链接清洗单测（纯 JVM：引擎与规则解析不碰 Android 框架）。
 * 覆盖：追踪参数剥离、片段参数、非链接/超长原样返回、跳转展开、
 * 循环与超预算保护、例外与 rawRules、规则解析容错、百分号解码、
 * 以及随应用内置的规则资产（206 家提供商）。
 */
class ClearUrlsFilterTest {

    private val engine = ClearUrlsFilter.defaultEngine()

    @Test
    fun utmAndFbclidStripped_keepsRealParams() {
        val cleaned = engine.clean(
            "https://example.com/p?utm_source=google&utm_medium=cpc&x=1&fbclid=abc",
        )
        assertEquals("https://example.com/p?x=1", cleaned)
    }

    @Test
    fun gclidAndFriendsStripped_allParamsRemoved_dropsQuery() {
        assertEquals(
            "https://example.com/p",
            engine.clean("https://example.com/p?gclid=1&msclkid=2&_ga=3"),
        )
    }

    @Test
    fun fragmentParamsStripped() {
        assertEquals(
            "https://example.com/p?x=1#y=2",
            engine.clean("https://example.com/p?x=1#utm_source=a&y=2"),
        )
    }

    @Test
    fun fragmentBeforeQuestionMark_notTreatedAsQuery() {
        // '#' 在 '?' 之前：'?' 后是片段的一部分，不按查询串剥离。
        val url = "https://example.com/#f?utm_source=a"
        assertEquals(url, engine.clean(url))
    }

    @Test
    fun nonUrlTextUnchanged() {
        assertEquals("hello world", engine.clean("hello world"))
        assertEquals("example.com/?utm_source=x", engine.clean("example.com/?utm_source=x"))
        assertEquals("", engine.clean(""))
    }

    @Test
    fun overlongUrlUnchanged() {
        val url = "https://example.com/" + "a".repeat(65 * 1024) + "?utm_source=x"
        assertEquals(url, engine.clean(url))
    }

    @Test
    fun googleRedirectUnwrapped() {
        val cleaned = engine.clean(
            "https://www.google.com/url?q=https%3A%2F%2Fexample.com%2Fp%3Fx%3D1&sa=D&source=editors",
        )
        assertEquals("https://example.com/p?x=1", cleaned)
    }

    @Test
    fun redirectTargetPlusPreserved() {
        // 跳转目标里的 '+' 是加号不是空格（不用 URLDecoder 的原因）。
        val cleaned = engine.clean(
            "https://www.google.com/url?q=https%3A%2F%2Fexample.com%2Fp%3Fx%3Da%2Bb",
        )
        assertEquals("https://example.com/p?x=a+b", cleaned)
    }

    @Test
    fun redirectCycle_returnsOriginal() {
        val redirector = { host: String ->
            ClearUrlsFilter.Provider(
                urlPattern = Regex("^https?://$host\\.example/", RegexOption.IGNORE_CASE),
                redirections = listOf(Regex("[?&]u=([^&]+)", RegexOption.IGNORE_CASE)),
            )
        }
        val loopEngine = ClearUrlsFilter.Engine(
            listOf(redirector("a"), redirector("b")),
            ClearUrlsFilter.RuleSource.BUILTIN,
        )
        // 10 层嵌套跳转：每轮只剥一层，8 跳预算耗尽后必须原样返回。
        var inner = "https://a.example/"
        repeat(10) { i ->
            val host = if (i % 2 == 0) "b" else "a"
            inner = "https://$host.example/?u=" + URLEncoder.encode(inner, "UTF-8")
        }
        assertEquals(inner, loopEngine.clean(inner))
    }

    @Test
    fun cleanIsIdempotent() {
        val url = "https://example.com/p?utm_source=x&x=1&fbclid=y"
        val once = engine.clean(url)
        assertEquals(once, engine.clean(once))
    }

    @Test
    fun cleanDetailed_reportsRemovedParamsAndUnwrap() {
        val stripped = engine.cleanDetailed("https://example.com/p?utm_source=x&x=1")
        assertTrue(stripped.changed)
        assertEquals(listOf("utm_source"), stripped.removedParams)
        assertFalse(stripped.unwrapped)

        val unwrapped = engine.cleanDetailed(
            "https://www.google.com/url?q=https%3A%2F%2Fexample.com%2F",
        )
        assertTrue(unwrapped.changed)
        assertTrue(unwrapped.unwrapped)
        assertEquals("https://example.com/", unwrapped.cleaned)

        val untouched = engine.cleanDetailed("https://example.com/p?x=1")
        assertFalse(untouched.changed)
        assertTrue(untouched.removedParams.isEmpty())
    }

    @Test
    fun parseProviders_smallDataset() {
        val json = """
            {"providers": {
              "demo": {
                "urlPattern": "^https?://(www\\.)?demo\\.example/",
                "rules": ["utm_source", "fbclid"],
                "referralMarketing": ["ref_?"],
                "rawRules": ["/amp$"],
                "exceptions": ["^https?://(www\\.)?demo\\.example/keep"],
                "redirections": ["[?&]u=([^&]+)"]
              },
              "broken": {"urlPattern": "([", "rules": ["x"]},
              "noPattern": {"rules": ["x"]}
            }}
        """.trimIndent()
        val providers = ClearUrlsFilter.parseProviders(json)
        assertEquals(1, providers.size)
        val parsed = ClearUrlsFilter.Engine(providers, ClearUrlsFilter.RuleSource.BUILTIN)
        assertEquals(
            "https://demo.example/p?x=1",
            parsed.clean("https://demo.example/p?utm_source=a&ref_=b&x=1"),
        )
        assertEquals(
            "https://demo.example/p",
            parsed.clean("https://demo.example/p/amp"),
        )
        // 例外命中：整条不洗。
        assertEquals(
            "https://demo.example/keep?utm_source=a",
            parsed.clean("https://demo.example/keep?utm_source=a"),
        )
    }

    @Test
    fun parseProviders_invalidInput_returnsEmpty() {
        assertTrue(ClearUrlsFilter.parseProviders("not json").isEmpty())
        assertTrue(ClearUrlsFilter.parseProviders("{}").isEmpty())
        assertTrue(ClearUrlsFilter.parseProviders("""{"providers": {}}""").isEmpty())
        // 某条规则正则非法只跳过该条，不拖垮整表。
        val providers = ClearUrlsFilter.parseProviders(
            """{"providers": {"p": {
                "urlPattern": "^https?://example\\.com/",
                "rules": ["([", "utm_source"]
            }}}""",
        )
        assertEquals(1, providers.size)
        assertEquals(1, providers[0].rules.size)
    }

    @Test
    fun percentDecode_keepsPlus_decodesUtf8_keepsBadSequences() {
        assertEquals("a+b c中", ClearUrlsFilter.percentDecode("a+b%20c%E4%B8%AD"))
        assertEquals("100%", ClearUrlsFilter.percentDecode("100%"))
        assertEquals("%zz", ClearUrlsFilter.percentDecode("%zz"))
        assertEquals("a%2", ClearUrlsFilter.percentDecode("a%2"))
    }

    @Test
    fun bundledAsset_parses206Providers_andStripsTracking() {
        val file = File("src/main/assets/clearurls/data.min.json")
        assertTrue("bundled clearurls asset missing", file.exists())
        val providers = ClearUrlsFilter.parseProviders(file.readText())
        assertEquals(206, providers.size)
        val assetEngine = ClearUrlsFilter.Engine(
            providers,
            ClearUrlsFilter.RuleSource.BUNDLED_ASSET,
        )
        assertEquals(
            "https://example.com/?keep=1",
            assetEngine.clean("https://example.com/?utm_source=x&fbclid=y&keep=1"),
        )
    }

    @Test
    fun planInsertTexts_unchanged_storesOriginalOnly() {
        assertEquals(
            listOf("hello"),
            ClearUrlsFilter.planInsertTexts("hello", "hello"),
        )
        assertEquals(
            listOf("https://example.com/?keep=1"),
            ClearUrlsFilter.planInsertTexts(
                "https://example.com/?keep=1",
                "https://example.com/?keep=1",
            ),
        )
    }

    @Test
    fun planInsertTexts_changed_storesOriginalFirstAndCleanedLast() {
        val original = "https://example.com/?utm_source=x&keep=1"
        val cleaned = "https://example.com/?keep=1"
        val planned = ClearUrlsFilter.planInsertTexts(original, cleaned)
        // 原文原样保留在主行，清洗结果另存一行在后（即最新）；
        // 粘贴默认仍取清洗后文本，原文可在历史里找到。
        assertEquals(listOf(original, cleaned), planned)
        assertEquals(original, planned.first())
        assertEquals(cleaned, planned.last())
    }
}
