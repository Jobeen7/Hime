// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F12 翻译服务：协议纯函数（分块／请求构造／回包解析）、在线翻译（假 HTTP）、离线翻译、路由。 */
class TranslationServiceTest {

    // ── 协议：分块 ──────────────────────────────────────────────

    @Test
    fun `chunks split at sentence boundary`() {
        val text = "你好世界。这是一个很长的句子，用于测试分块逻辑是否正确处理。"
        val parts = TranslationProtocol.chunks(text, 10)
        assertEquals(text, parts.joinToString(""))
        assertTrue(parts.size > 1)
        for (p in parts.dropLast(1)) assertTrue(p.length <= 10)
    }

    @Test
    fun `chunks never split surrogate pairs`() {
        val text = "a".repeat(999) + "\uD83D\uDE00" + "b".repeat(999)
        val parts = TranslationProtocol.chunks(text, 1000)
        assertEquals(text, parts.joinToString(""))
        for (p in parts) {
            // 每段不以孤代理项开头或结尾
            assertTrue(p.firstOrNull()?.let { !it.isLowSurrogate() } ?: true)
            assertTrue(p.lastOrNull()?.let { !it.isHighSurrogate() } ?: true)
        }
    }

    @Test
    fun `chunks single short text is one part`() {
        assertEquals(listOf("你好"), TranslationProtocol.chunks("你好", 1000))
    }

    // ── 协议：校验 ──────────────────────────────────────────────

    @Test
    fun `validate rejects blank oversize and auto target`() {
        assertEquals("没有可翻译的文字", TranslationProtocol.validate("  ", "auto", "en"))
        assertEquals("最多翻译 12000 字", TranslationProtocol.validate("a".repeat(12001), "auto", "en"))
        assertEquals("请选择目标语言", TranslationProtocol.validate("hi", "auto", "auto"))
        assertEquals("原文语言不支持", TranslationProtocol.validate("hi", "xx", "en"))
        assertNull(TranslationProtocol.validate("hi", "auto", "en"))
    }

    // ── 协议：请求构造 ──────────────────────────────────────────

    @Test
    fun `microsoft request url and body`() {
        val req = TranslationProtocol.buildRequest(TranslationVendor.MICROSOFT, "你好", "auto", "en")
        assertTrue(req.url.startsWith("https://edge.microsoft.com/translate/translatetext"))
        assertTrue(req.url.contains("to=en"))
        assertEquals("[\"你好\"]", req.jsonBody)
    }

    @Test
    fun `tencent request body has source and target`() {
        val req = TranslationProtocol.buildRequest(TranslationVendor.TENCENT, "你好", "zh-Hans", "en")
        assertEquals("https://transmart.qq.com/api/imt", req.url)
        assertTrue(req.jsonBody!!.contains("\"lang\":\"zh\""))
        assertTrue(req.jsonBody!!.contains("\"lang\":\"en\""))
        assertTrue(req.jsonBody!!.contains("你好"))
    }

    @Test
    fun `volcengine request omits source when auto`() {
        val auto = TranslationProtocol.buildRequest(TranslationVendor.VOLCENGINE, "hi", "auto", "zh-Hans")
        assertTrue(!auto.jsonBody!!.contains("source_language"))
        val zh = TranslationProtocol.buildRequest(TranslationVendor.VOLCENGINE, "hi", "en", "zh-Hans")
        assertTrue(zh.jsonBody!!.contains("\"source_language\":\"en\""))
    }

    @Test
    fun `bilibili request uses chat completions model`() {
        val req = TranslationProtocol.buildRequest(TranslationVendor.BILIBILI, "你好", "zh-Hans", "en")
        assertTrue(req.url.endsWith("/v1/chat/completions"))
        assertTrue(req.jsonBody!!.contains("Index-Translate-35B-A3B"))
    }

    @Test
    fun `google request uses form param`() {
        val req = TranslationProtocol.buildRequest(TranslationVendor.GOOGLE, "你好", "zh-Hans", "en")
        assertTrue(req.url.contains("translate.googleapis.com"))
        assertTrue(req.url.contains("tl=zh-CN").not())
        assertTrue(req.url.contains("sl=zh-CN"))
        assertEquals(mapOf("q" to "你好"), req.formParams)
    }

    @Test
    fun `language mapping per vendor`() {
        assertEquals("zh-CN", TranslationProtocol.language(TranslationVendor.GOOGLE, "zh-Hans"))
        assertEquals("zh-TW", TranslationProtocol.language(TranslationVendor.GOOGLE, "zh-Hant"))
        assertEquals("zh", TranslationProtocol.language(TranslationVendor.TENCENT, "zh-Hans"))
        assertEquals("zh-tw", TranslationProtocol.language(TranslationVendor.TENCENT, "zh-Hant"))
        assertEquals("en", TranslationProtocol.language(TranslationVendor.MICROSOFT, "en"))
    }

    // ── 协议：回包解析 ──────────────────────────────────────────

    @Test
    fun `parse microsoft reply`() {
        val body = """[{"translations":[{"text":"Hello"}]}]"""
        assertEquals("Hello", TranslationProtocol.parseReply(TranslationVendor.MICROSOFT, body, "auto"))
    }

    @Test
    fun `parse microsoft reply decodes html entities`() {
        val body = """[{"translations":[{"text":"Tom &amp; Jerry"}]}]"""
        assertEquals("Tom & Jerry", TranslationProtocol.parseReply(TranslationVendor.MICROSOFT, body, "auto"))
    }

    @Test
    fun `parse tencent reply joins segments`() {
        val body = """{"header":{"ret_code":"succ"},"auto_translation":["Hel","lo"]}"""
        assertEquals("Hello", TranslationProtocol.parseReply(TranslationVendor.TENCENT, body, "zh-Hans"))
    }

    @Test
    fun `parse tencent error code returns null`() {
        val body = """{"header":{"ret_code":"fail"},"auto_translation":[]}"""
        assertNull(TranslationProtocol.parseReply(TranslationVendor.TENCENT, body, "zh-Hans"))
    }

    @Test
    fun `parse volcengine reply`() {
        val body = """{"base_resp":{"status_code":0},"translation":"Hello"}"""
        assertEquals("Hello", TranslationProtocol.parseReply(TranslationVendor.VOLCENGINE, body, "zh-Hans"))
    }

    @Test
    fun `parse bilibili chat reply`() {
        val body = """{"choices":[{"message":{"content":"Hello"}}]}"""
        assertEquals("Hello", TranslationProtocol.parseReply(TranslationVendor.BILIBILI, body, "zh-Hans"))
    }

    @Test
    fun `parse google reply auto and fixed source`() {
        val auto = """[[["Hello","你好",null,null,1]],null,"zh-CN"]"""
        assertEquals("Hello", TranslationProtocol.parseReply(TranslationVendor.GOOGLE, auto, "auto"))
        val fixed = """[[["Hello","你好",null,null,1]],null,"zh-CN"]"""
        assertEquals("Hello", TranslationProtocol.parseReply(TranslationVendor.GOOGLE, fixed, "zh-Hans"))
        // 容错单层回包
        assertEquals("Hello", TranslationProtocol.parseReply(TranslationVendor.GOOGLE, """["Hello"]""", "zh-Hans"))
    }

    @Test
    fun `parse invalid json returns null`() {
        assertNull(TranslationProtocol.parseReply(TranslationVendor.MICROSOFT, "not json", "auto"))
        assertNull(TranslationProtocol.parseReply(TranslationVendor.VOLCENGINE, "", "auto"))
    }

    // ── 在线翻译 ────────────────────────────────────────────────

    private class FakeHttp(private val bodies: Map<String, String>) : TranslationHttp {
        var calls = 0
        val seenUrls = mutableListOf<String>()
        override fun execute(request: TranslationProtocol.BuiltRequest): String {
            calls++
            seenUrls.add(request.url)
            return bodies[request.url] ?: error("no fixture for ${request.url}")
        }
    }

    private fun microsoftBody(text: String) = """[{"translations":[{"text":"$text"}]}]"""

    @Test
    fun `online translate same language passes through without network`() = runBlocking {
        val http = FakeHttp(emptyMap())
        val result = OnlineTranslator(http).translate("microsoft", "你好", "zh-Hans", "zh-Hans")
        assertEquals(TranslationResult.Ok("你好"), result)
        assertEquals(0, http.calls)
    }

    @Test
    fun `online translate microsoft round trip`() = runBlocking {
        val req = TranslationProtocol.buildRequest(TranslationVendor.MICROSOFT, "你好", "auto", "en")
        val http = FakeHttp(mapOf(req.url to microsoftBody("Hello")))
        val result = OnlineTranslator(http).translate("microsoft", "你好", "auto", "en")
        assertEquals(TranslationResult.Ok("Hello"), result)
        assertEquals(1, http.calls)
    }

    @Test
    fun `online translate unknown vendor`() = runBlocking {
        val http = FakeHttp(emptyMap())
        val result = OnlineTranslator(http).translate("nope", "你好", "auto", "en")
        assertEquals(TranslationResult.Fail("unknown_vendor", "请选择翻译服务"), result)
        assertEquals(0, http.calls)
    }

    @Test
    fun `online translate preserves surrounding whitespace`() = runBlocking {
        val req = TranslationProtocol.buildRequest(TranslationVendor.MICROSOFT, "你好", "auto", "en")
        val http = FakeHttp(mapOf(req.url to microsoftBody("Hello")))
        val result = OnlineTranslator(http).translate("microsoft", "  你好  ", "auto", "en")
        assertEquals(TranslationResult.Ok("  Hello  "), result)
    }

    @Test
    fun `online translate network failure is Fail not throw`() = runBlocking {
        val http = object : TranslationHttp {
            override fun execute(request: TranslationProtocol.BuiltRequest): String = error("boom")
        }
        val result = OnlineTranslator(http).translate("microsoft", "你好", "auto", "en")
        assertTrue(result is TranslationResult.Fail)
        assertEquals("network", (result as TranslationResult.Fail).code)
    }

    @Test
    fun `online translate cancellation propagates instead of network fail`() = runBlocking {
        val http = object : TranslationHttp {
            override fun execute(request: TranslationProtocol.BuiltRequest): String =
                throw CancellationException("cancelled")
        }
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking {
                OnlineTranslator(http).translate("microsoft", "你好", "auto", "en")
            }
        }
        Unit
    }

    @Test
    fun `online translate empty reply is empty_result`() = runBlocking {
        val req = TranslationProtocol.buildRequest(TranslationVendor.MICROSOFT, "你好", "auto", "en")
        val http = FakeHttp(mapOf(req.url to """[{"translations":[{"text":""}]}]"""))
        val result = OnlineTranslator(http).translate("microsoft", "你好", "auto", "en")
        assertEquals(TranslationResult.Fail("empty_result", "翻译服务未返回正文"), result)
    }

    // ── 离线翻译 ────────────────────────────────────────────────

    @Test
    fun `offline same language passthrough`() = runBlocking {
        assertEquals(TranslationResult.Ok("你好"), OfflineTranslator.translate("你好", "zh-Hans", "zh-Hans"))
    }

    @Test
    fun `offline phrasebook zh to en`() = runBlocking {
        assertEquals(TranslationResult.Ok("Hello"), OfflineTranslator.translate("你好", "zh-Hans", "en"))
        assertEquals(TranslationResult.Ok("Thank you"), OfflineTranslator.translate("谢谢", "zh-Hans", "en"))
        assertEquals(TranslationResult.Ok("What's your name?"), OfflineTranslator.translate("你叫什么名字", "zh-Hans", "en"))
    }

    @Test
    fun `offline phrasebook en to zh case insensitive`() = runBlocking {
        assertEquals(TranslationResult.Ok("你好"), OfflineTranslator.translate("Hello", "en", "zh-Hans"))
        assertEquals(TranslationResult.Ok("谢谢"), OfflineTranslator.translate("THANK YOU", "en", "zh-Hans"))
    }

    @Test
    fun `offline auto source rejected`() = runBlocking {
        val result = OfflineTranslator.translate("你好", "auto", "en")
        assertEquals(TranslationResult.Fail("invalid_input", "离线翻译请指定原文语言"), result)
    }

    @Test
    fun `offline unknown phrase is honest missing pack`() = runBlocking {
        val result = OfflineTranslator.translate("这是一句手册里没有的长句子", "zh-Hans", "en")
        assertEquals("offline_pack_missing", (result as TranslationResult.Fail).code)
    }

    @Test
    fun `offline unsupported direction is honest missing pack`() = runBlocking {
        val result = OfflineTranslator.translate("Bonjour", "fr", "de")
        assertEquals("offline_pack_missing", (result as TranslationResult.Fail).code)
    }

    // ── 路由与目录 ──────────────────────────────────────────────

    @Test
    fun `router resolves offline ai and online`() {
        assertEquals(TranslationRouter.Route.OFFLINE, TranslationRouter.resolve("offline"))
        assertEquals(TranslationRouter.Route.AI, TranslationRouter.resolve("ai"))
        assertEquals(TranslationRouter.Route.ONLINE, TranslationRouter.resolve("microsoft"))
        assertEquals(TranslationRouter.Route.ONLINE, TranslationRouter.resolve("google"))
    }

    @Test
    fun `offline catalog routes direct and via english`() {
        val installed = listOf(
            OfflineTranslationCatalog.Pack("zh-Hans", "en"),
            OfflineTranslationCatalog.Pack("en", "ja"),
        )
        assertEquals(
            listOf(OfflineTranslationCatalog.Pack("zh-Hans", "en")),
            OfflineTranslationCatalog.route(installed, "zh-Hans", "en"),
        )
        assertEquals(
            listOf(
                OfflineTranslationCatalog.Pack("zh-Hans", "en"),
                OfflineTranslationCatalog.Pack("en", "ja"),
            ),
            OfflineTranslationCatalog.route(installed, "zh-Hans", "ja"),
        )
        assertEquals(emptyList<OfflineTranslationCatalog.Pack>(), OfflineTranslationCatalog.route(installed, "fr", "de"))
        assertEquals(emptyList<OfflineTranslationCatalog.Pack>(), OfflineTranslationCatalog.route(installed, "en", "en"))
    }

    @Test
    fun `vendor options include offline and ai`() {
        val ids = TranslationRouter.VENDOR_OPTIONS.map { it.first }
        assertTrue(ids.containsAll(listOf("microsoft", "tencent", "volcengine", "bilibili", "google", "offline", "ai")))
    }

    // ── 在线传输：w5-http（G2-D8／G4-P2-1）────────────────────────────

    private fun translationRequest(url: String) =
        TranslationProtocol.BuiltRequest(url = url, jsonBody = "[\"hi\"]")

    @Test
    fun `translation http does not follow redirect`() {
        var firstHits = 0
        var otherHits = 0
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/t") { exchange ->
            firstHits++
            exchange.responseHeaders.set("Location", "/t2")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/t2") { exchange ->
            otherHits++
            val body = "[{\"translations\":[{\"text\":\"Hello\"}]}]".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.write(body)
            exchange.responseBody.close()
        }
        server.start()
        try {
            val port = server.address.port
            val error = runCatching {
                OkHttpTranslationHttp().execute(translationRequest("http://127.0.0.1:$port/t"))
            }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertEquals(1, firstHits)
            assertEquals(0, otherHits)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `translation http rejects oversize body`() {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/t") { exchange ->
            val body = "x".repeat(1024 * 1024 + 100).toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.write(body)
            exchange.responseBody.close()
        }
        server.start()
        try {
            val port = server.address.port
            val error = runCatching {
                OkHttpTranslationHttp().execute(translationRequest("http://127.0.0.1:$port/t"))
            }.exceptionOrNull()
            assertTrue(error is java.io.IOException)
        } finally {
            server.stop(0)
        }
    }
}
