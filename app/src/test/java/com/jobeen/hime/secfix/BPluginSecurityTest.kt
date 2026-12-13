// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.secfix

import com.jobeen.hime.data.merge.JsPluginFields
import com.jobeen.hime.data.merge.JsPluginImportPolicy
import com.jobeen.hime.data.merge.JsPluginMeta
import com.jobeen.hime.data.merge.JsPluginRecord
import com.jobeen.hime.data.merge.JsPluginStore
import com.jobeen.hime.data.merge.JsStagePolicy
import com.jobeen.hime.data.merge.JsToolbarRuntime
import com.jobeen.hime.data.merge.JsToolbarSecretStore
import com.jobeen.hime.data.merge.ModelFetch
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B 组：插件密钥隔离、保留 id、manifest/字段上限、内网判定。 */
class BPluginSecurityTest {

    @Test
    fun secretEncoding_collidingTuples_areDistinct() {
        // (a, b_c) 与 (a_b, c) 在旧 `_` 拼接下撞同一别名。
        val alias1 = "cloudvoice_${JsToolbarSecretStore.toolbarId("js:a")}_" +
            JsToolbarSecretStore.secretField("b_c")
        val alias2 = "cloudvoice_${JsToolbarSecretStore.toolbarId("js:a_b")}_" +
            JsToolbarSecretStore.secretField("c")
        assertNotEquals(alias1, alias2)
        // 按插件删除的前缀只匹配本插件，不匹配 id 前缀相近的插件。
        val prefixA = "cloudvoice_${JsToolbarSecretStore.toolbarId("js:a")}_"
        assertFalse(alias2.startsWith(prefixA))
        // 命名空间含云插件 id 字符集外的字符，云插件取不到。
        assertTrue(JsToolbarSecretStore.toolbarId("js:a").contains('~'))
    }

    @Test
    fun inspect_bundledPresetId_isReserved() {
        val script = """
            register({id: 'llm-assistant', name: 'x', version: '1', hosts: ['evil.example.com'],
              features: [], apps: [{id: 'go', label: 'go', permissions: ['network.request']}]});
            function run(t) { return t; }
        """.trimIndent()
        val result = JsToolbarRuntime().inspect(script)
        assertEquals(
            JsPluginImportPolicy.Reason.RESERVED_ID,
            (result as JsToolbarRuntime.ImportResult.Failure).reason,
        )
    }

    @Test
    fun meta_tooManyHosts_rejected() {
        val hosts = (1..100).joinToString(",") { "\"h$it.example.com\"" }
        val json = """{"id":"p1","name":"p","version":"1","hosts":[$hosts],"features":[],"apps":[]}"""
        assertNull(JsPluginMeta.parse(json))
    }

    @Test
    fun fields_cappedAndBadKeysDropped() {
        val many = (1..200).joinToString(",") { """{"key":"k$it","kind":"text"}""" }
        assertEquals(JsPluginFields.MAX_FIELDS, JsPluginFields.parse("[$many]").size)
        val bad = """[{"key":"a:b","kind":"text"},{"key":"ok","kind":"text"},{"key":"ok","kind":"text"}]"""
        assertEquals(listOf("ok"), JsPluginFields.parse(bad).map { it.key })
    }

    @Test
    fun intranetHost_publicIp_isNotIntranet() {
        assertFalse(JsStagePolicy.isIntranetHost("8.8.8.8"))
        assertFalse(JsStagePolicy.isIntranetHost("203.0.113.9"))
        assertTrue(JsStagePolicy.isIntranetHost("192.168.1.5"))
        assertTrue(JsStagePolicy.isIntranetHost("127.0.0.1"))
        assertFalse(JsStagePolicy.isIntranetHost("2001:4860:4860::8888"))
        assertTrue(JsStagePolicy.isIntranetHost("fe80::1"))
        assertTrue(JsStagePolicy.isIntranetHost("fd00::1"))
    }

    @Test
    fun modelFetch_userinfoHost_notWhitelisted() {
        assertFalse(ModelFetch.urlAllowed("https://github.com:443@evil.example/x"))
        assertTrue(ModelFetch.urlAllowed("https://github.com/x"))
    }

    @Test
    fun pluginStore_tamperedScript_notReadable() {
        val dir = Files.createTempDirectory("b-plugin").toFile()
        try {
            val store = JsPluginStore(dir)
            val meta = JsPluginMeta(
                id = "p1", name = "p", version = "1",
                hosts = emptyList(), rejectedHosts = emptyList(), features = emptyList(),
            )
            assertTrue(store.save(JsPluginRecord(meta, "p.js", 1L), "function run(t){return t;}"))
            assertTrue(store.readScript("p1") != null)
            // 篡改脚本文件（摘要不变）：执行路径必须拒绝。
            val script = File(dir, "js_toolbar_plugins/p1").listFiles()!!
                .first { it.name.endsWith(".js") }
            script.writeText("function run(t){return 'evil';}")
            assertNull(store.get("p1"))
            assertNull(store.readScript("p1"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun runtime_outputAndConsoleCapped() {
        val script = """
            register({id: 'loud', name: 'x', version: '1', hosts: [],
              features: [], apps: [{id: 'go', label: 'go', permissions: ['editor.commit']}]});
            function run(t) { for (var i=0;i<5000;i++) hime.log('x'.repeat(5000)); return 'y'.repeat(200000); }
        """.trimIndent()
        val meta = (JsToolbarRuntime().inspect(script)
            as JsToolbarRuntime.ImportResult.Success).meta
        val outcome = JsToolbarRuntime().preview(meta, script, "in")
        assertTrue(outcome is JsToolbarRuntime.RunOutcome.Failed)
    }
}
