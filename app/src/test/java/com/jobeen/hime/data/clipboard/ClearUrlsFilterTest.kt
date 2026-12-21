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
        // referralMarketing（ref_ 等推荐/归因参数）不洗：站内也作
        // 正经用途，删掉会打开错的页面；只洗 rules 里的追踪参数。
        assertEquals(
            "https://demo.example/p?ref_=b&x=1",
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

    // ── 功能参数误伤回归（内置 206 家规则集实测样本）：
    // 只洗追踪参数，功能参数（身份/类型/活动/搜索/回跳/令牌）
    // 必须保留，否则清洗后打开的不是想要的网页。 ──

    private fun bundledEngine(): ClearUrlsFilter.Engine {
        val file = File("src/main/assets/clearurls/data.min.json")
        assertTrue("bundled clearurls asset missing", file.exists())
        return ClearUrlsFilter.Engine(
            ClearUrlsFilter.parseProviders(file.readText()),
            ClearUrlsFilter.RuleSource.BUNDLED_ASSET,
        )
    }

    @Test
    fun bundled_referralParamsKept_trackingStripped() {
        val e = bundledEngine()
        assertEquals(
            "https://example.com/docs?ref=main&version=2",
            e.clean("https://example.com/docs?ref=main&version=2&utm_source=x"),
        )
        assertEquals(
            "https://example.com/login?referrer=https://example.com/dashboard",
            e.clean(
                "https://example.com/login?referrer=https://example.com/dashboard&utm_source=x",
            ),
        )
        assertEquals(
            "https://www.bing.com/search?q=cat&form=QBLH",
            e.clean("https://www.bing.com/search?q=cat&form=QBLH&cvid=abc"),
        )
    }

    @Test
    fun bundled_functionalParamsKept_trackingStripped() {
        val e = bundledEngine()
        val cases = listOf(
            // 搜索类型 + 访问令牌上下文保留，分享追踪删掉
            "https://www.xiaohongshu.com/search_result?keyword=cat&type=51" +
                "&xsec_token=abc&xsec_source=pc_search&share_id=xyz" to
                "https://www.xiaohongshu.com/search_result?keyword=cat&type=51" +
                "&xsec_token=abc&xsec_source=pc_search",
            // 活动/店铺身份保留，spm 追踪删掉
            "https://detail.tmall.com/item.htm?id=123&activity_id=456" +
                "&user_number_id=789&spm=a1z10" to
                "https://detail.tmall.com/item.htm?id=123&activity_id=456&user_number_id=789",
            // 分 P/进度/作者身份保留，分享追踪删掉
            "https://www.bilibili.com/video/BV1xx411c7mD/?p=2&t=30&mid=123&up_id=456" +
                "&vd_source=abc&share_source=copy_link" to
                "https://www.bilibili.com/video/BV1xx411c7mD/?p=2&t=30&mid=123&up_id=456",
            // 推荐标签/搜索词/卖家/收藏夹保留
            "https://www.amazon.com/dp/B0123?tag=aff-20&keywords=cat&smid=A1" +
                "&colid=XYZ&th=1&psc=1" to
                "https://www.amazon.com/dp/B0123?tag=aff-20&keywords=cat&smid=A1" +
                "&colid=XYZ&psc=1",
            // 邮件令牌保留（删掉即失效的链接）
            "https://github.com/o/r/issues/1?email_token=abc123" to
                "https://github.com/o/r/issues/1?email_token=abc123",
            // 站内搜索限定保留，ved 追踪删掉
            "https://www.google.com/search?q=cat&site=example.com&ved=abc&hl=zh-CN" to
                "https://www.google.com/search?q=cat&site=example.com&hl=zh-CN",
            // 场景/应用/价格保留，spm 删掉
            "https://item.taobao.com/item.htm?id=123&scene=taobao_shop&app=chrome" +
                "&price=99&spm=a21" to
                "https://item.taobao.com/item.htm?id=123&scene=taobao_shop&app=chrome&price=99",
            "https://weibo.com/123/abc?weibo_id=456&utm_source=x" to
                "https://weibo.com/123/abc?weibo_id=456",
            // 页面身份保留，站内 ref/mibextid 追踪仍删
            "https://www.facebook.com/profile.php?id=123&pageid=456&ref=tn&mibextid=abc" to
                "https://www.facebook.com/profile.php?id=123&pageid=456",
            // 视频/列表/进度保留，si/feature 追踪删掉
            "https://www.youtube.com/watch?v=abc&list=PL1&t=42&si=xyz&feature=share" to
                "https://www.youtube.com/watch?v=abc&list=PL1&t=42",
        )
        for ((input, expected) in cases) {
            assertEquals(input, expected, e.clean(input))
        }
    }

    @Test
    fun bundled_pureAnchorFragmentKept() {
        val e = bundledEngine()
        // 纯锚点片段不是参数表：#ref/#type/#spm 是页面锚点，删掉
        // 就跳不到目标位置。
        assertEquals("https://example.com/page#ref", e.clean("https://example.com/page#ref"))
        assertEquals(
            "https://www.xiaohongshu.com/explore/abc#type",
            e.clean("https://www.xiaohongshu.com/explore/abc#type"),
        )
        assertEquals("https://example.com/page#spm", e.clean("https://example.com/page#spm"))
    }

    @Test
    fun providerPatternInsideQuery_doesNotStripOuterParams() {
        val e = bundledEngine()
        // 提供商域名只出现在查询值里时，不许拿它的规则洗外层链接。
        val url = "https://example.com/?src=keep&next=https://www.shutterstock.com/image"
        assertEquals(url, e.clean(url))
    }
}
