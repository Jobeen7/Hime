// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JS 插件 manifest 单测（F16b）：3 个真实预设 meta 逐个解析、域名归一化、
 * id 校验、非法结构拒收、记录编解码往返。只用主机 JVM，不触 Android 运行时。
 */
class JsPluginMetaTest {

    /** 源码树资产根（Gradle 工作目录两种可能，与布局包测试同口径）。 */
    private fun assetsRoot(): File {
        val candidates = listOf(
            File("app/src/main/assets"),
            File("src/main/assets"),
        )
        return candidates.firstOrNull { File(it, "js-apps/bundled").isDirectory }
            ?: throw AssertionError("js-apps assets dir missing (tried $candidates)")
    }

    private fun readMeta(assetBase: String): String =
        File(assetsRoot(), "${BundledJsApps.JS_APP_ASSET_DIR}/$assetBase.json").readText(Charsets.UTF_8)

    @Test
    fun `parse three bundled metas with exact ids hosts and apps`() {
        val bili = JsPluginMeta.parse(readMeta("bilibili-translate"))
        assertNotNull(bili)
        bili!!
        assertEquals("bilibili-translate", bili.id)
        assertEquals("哔哩哔哩翻译", bili.name)
        assertEquals("1.5.2-fx", bili.version)
        assertEquals(listOf("index-translate.bilibili.com"), bili.hosts)
        assertTrue(bili.rejectedHosts.isEmpty())
        assertEquals(listOf("bilibili_translate"), bili.apps.map { it.id })
        assertEquals(
            setOf("editor.read_selection", "editor.composition", "editor.commit", "network.request"),
            bili.apps.single().permissions,
        )
        assertEquals("js:bilibili-translate", bili.providerId)

        val llm = JsPluginMeta.parse(readMeta("llm-assistant"))
        assertNotNull(llm)
        llm!!
        assertEquals("llm-assistant", llm.id)
        assertEquals("LLM 助手", llm.name)
        assertEquals("1.24.0-fx", llm.version)
        assertTrue("llm-assistant declares no static hosts", llm.hosts.isEmpty())
        assertEquals(listOf("llm_assistant"), llm.apps.map { it.id })
        assertTrue(llm.apps.single().permissions.contains("credentials.list"))
        assertEquals("js:llm-assistant", llm.providerId)

        val youdao = JsPluginMeta.parse(readMeta("youdao-free-translate"))
        assertNotNull(youdao)
        youdao!!
        assertEquals("youdao-free-translate", youdao.id)
        assertEquals("有道翻译", youdao.name)
        assertEquals("1.0.0", youdao.version)
        assertEquals(listOf("aidemo.youdao.com"), youdao.hosts)
        assertEquals(listOf("youdao_translate"), youdao.apps.map { it.id })
        assertEquals("js:youdao-free-translate", youdao.providerId)
    }

    @Test
    fun `normalizeHost lowercases trims dots and rejects bad shapes`() {
        assertEquals("example.com", JsPluginMeta.normalizeHost("Example.COM."))
        assertEquals("192.168.1.1", JsPluginMeta.normalizeHost("192.168.1.1"))
        assertEquals("localhost", JsPluginMeta.normalizeHost("localhost"))
        assertNull(JsPluginMeta.normalizeHost(""))
        assertNull(JsPluginMeta.normalizeHost("http://example.com"))
        assertNull(JsPluginMeta.normalizeHost("example.com:8080"))
        assertNull(JsPluginMeta.normalizeHost("*.example.com"))
        assertNull(JsPluginMeta.normalizeHost("exa mple.com"))
    }

    @Test
    fun `isValidId accepts plugin ids and rejects blanks spaces and overlong`() {
        assertTrue(JsPluginMeta.isValidId("bilibili-translate"))
        assertTrue(JsPluginMeta.isValidId("a.b-c_d"))
        assertFalse(JsPluginMeta.isValidId(""))
        assertFalse(JsPluginMeta.isValidId("has space"))
        assertFalse(JsPluginMeta.isValidId("x".repeat(65)))
        assertTrue(JsPluginMeta.isValidId("x".repeat(64)))
    }

    @Test
    fun `parse rejects malformed json unknown permission and duplicate app ids`() {
        assertNull(JsPluginMeta.parse("{not json"))
        // 空白 id/name/version 由 parse 原样返回、由安装层拒收（见 BundledJsAppsTest），parse 只拒结构非法。
        val unknownPermission = """
            {"id":"x","name":"x","version":"1","hosts":[],"features":[],
             "apps":[{"id":"a","label":"a","permissions":["editor.delete"]}]}
        """.trimIndent()
        assertNull(JsPluginMeta.parse(unknownPermission))
        val duplicateApps = """
            {"id":"x","name":"x","version":"1","hosts":[],"features":[],
             "apps":[{"id":"a","label":"a","permissions":[]},{"id":"a","label":"a","permissions":[]}]}
        """.trimIndent()
        assertNull(JsPluginMeta.parse(duplicateApps))
    }

    @Test
    fun `rejected hosts are split out instead of silently passed`() {
        val meta = JsPluginMeta.parse(
            """{"id":"x","name":"x","version":"1","hosts":["ok.example.com","*.bad.example"],"features":[],"apps":[{"id":"a","label":"a","permissions":[]}]}""",
        )
        assertNotNull(meta)
        meta!!
        assertEquals(listOf("ok.example.com"), meta.hosts)
        assertEquals(listOf("*.bad.example"), meta.rejectedHosts)
    }

    @Test
    fun `voice feature sampleRate defaults to 16000 and displayName falls back to id`() {
        val withVoice = JsPluginMeta.parse(
            """{"id":"v","name":"","version":"1","hosts":[],"features":[{"type":"voice.asr","id":"asr","label":"ASR","sampleRate":8000}],"apps":[]}""",
        )
        assertNotNull(withVoice)
        withVoice!!
        assertEquals(8000, withVoice.sampleRate)
        assertEquals("v", withVoice.displayName)
        val plain = JsPluginMeta.parse(
            """{"id":"p","name":"Plain","version":"1","hosts":[],"features":[],"apps":[]}""",
        )
        assertNotNull(plain)
        assertEquals(16000, plain!!.sampleRate)
        assertEquals("Plain", plain.displayName)
    }

    @Test
    fun `record encode decode round-trips meta and digest`() {
        val meta = JsPluginMeta.parse(readMeta("youdao-free-translate"))!!
        val record = JsPluginRecord(meta, "bundled:youdao-free-translate", 0L, "a".repeat(64))
        val decoded = JsPluginRecord.decode(record.encode())
        assertNotNull(decoded)
        decoded!!
        assertEquals(meta.id, decoded.meta.id)
        assertEquals(meta.apps.single().id, decoded.meta.apps.single().id)
        assertEquals("bundled:youdao-free-translate", decoded.sourceName)
        assertEquals(0L, decoded.importedAt)
        assertEquals("a".repeat(64), decoded.scriptDigest)
        val badDigest = JsPluginRecord(meta, "bundled:x", 0L, "not-hex")
        assertNull(JsPluginRecord.decode(badDigest.encode()))
    }
}
