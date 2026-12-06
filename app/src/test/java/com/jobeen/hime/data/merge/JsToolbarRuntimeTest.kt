// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F16：JS 工具栏运行时——真实 Rhino 执行、白名单、预览、撤销、崩溃隔离。 */
class JsToolbarRuntimeTest {

    private val upperScript = """
        register({id: 'upper-case', name: '转大写', version: '1.0.0', hosts: ['api.example.com'],
          features: [], apps: [{id: 'upper', label: '转大写', permissions: ['editor.commit']}]});
        function describe() { return [{key: 'suffix', kind: 'text', label: '后缀', default: '!'}]; }
        function run(text, settingsJson) {
          var settings = JSON.parse(settingsJson || '{}');
          return text.toUpperCase() + (settings.suffix || '');
        }
    """.trimIndent()

    private fun meta(): JsPluginMeta {
        val runtime = JsToolbarRuntime()
        val inspected = runtime.inspect(upperScript)
        check(inspected is JsToolbarRuntime.ImportResult.Success) { "inspect failed: $inspected" }
        return inspected.meta
    }

    @Test
    fun inspect_success_metaAndFields() {
        val runtime = JsToolbarRuntime()
        val result = runtime.inspect(upperScript)
        check(result is JsToolbarRuntime.ImportResult.Success)
        assertEquals("upper-case", result.meta.id)
        assertEquals(listOf("api.example.com"), result.meta.hosts)
        assertEquals(1, result.fieldCount)
        assertEquals(false, result.replacesExisting)
        assertEquals(
            true,
            (runtime.inspect(upperScript, importedIds = setOf("upper-case")) as JsToolbarRuntime.ImportResult.Success).replacesExisting,
        )
    }

    @Test
    fun describeFields_returnsDeclaredFields() {
        // G08：设置页读字段声明（describe() 的逐项声明，不只字段数）。
        val fields = JsToolbarRuntime().describeFields(upperScript)
        assertEquals(1, fields.size)
        assertEquals("suffix", fields[0].key)
        assertEquals(JsPluginField.KIND_TEXT, fields[0].kind)
        assertEquals("后缀", fields[0].label)
        assertEquals("!", fields[0].defaultValue)
    }

    @Test
    fun describeFields_noDescribe_returnsEmpty() {
        val fields = JsToolbarRuntime().describeFields(
            "register({id: 'plain', name: 'Plain', version: '1.0.0', hosts: [], features: [], apps: [{id: 'go', label: 'Go', permissions: ['editor.commit']}]}); function run(t) { return t; }",
        )
        assertTrue(fields.isEmpty())
    }

    @Test
    fun describeFields_brokenScript_returnsEmptyNotThrow() {
        assertTrue(JsToolbarRuntime().describeFields("function broken( {").isEmpty())
        val secretScript = """
            register({id: 'keyed', name: 'Keyed', version: '1.0.0', hosts: [], features: [], apps: [{id: 'go', label: 'Go', permissions: ['editor.commit']}]});
            function describe() { return [{key: 'apiKey', kind: 'secret', label: 'API Key', default: ''}]; }
            function run(t) { return t; }
        """.trimIndent()
        val fields = JsToolbarRuntime().describeFields(secretScript)
        assertEquals(1, fields.size)
        assertTrue(fields[0].isSecret)
        assertEquals("apiKey", fields[0].key)
    }

    @Test
    fun inspect_noRegister_isNoPlugin() {
        val result = JsToolbarRuntime().inspect("function run(t) { return t; }")
        assertEquals(
            JsPluginImportPolicy.Reason.NO_PLUGIN,
            (result as JsToolbarRuntime.ImportResult.Failure).reason,
        )
    }

    @Test
    fun inspect_tooLarge() {
        val result = JsToolbarRuntime().inspect("x".repeat(JsPluginMeta.MAX_SCRIPT_BYTES + 1))
        assertEquals(
            JsPluginImportPolicy.Reason.TOO_LARGE,
            (result as JsToolbarRuntime.ImportResult.Failure).reason,
        )
    }

    @Test
    fun inspect_syntaxError_isLoadFailed() {
        val result = JsToolbarRuntime().inspect("register({id: ;")
        assertEquals(
            JsPluginImportPolicy.Reason.LOAD_FAILED,
            (result as JsToolbarRuntime.ImportResult.Failure).reason,
        )
    }

    @Test
    fun preview_computesWithoutCommitting() {
        val runtime = JsToolbarRuntime()
        var committed: String? = null
        val outcome = runtime.preview(meta(), upperScript, "hello", mapOf("suffix" to "!"))
        check(outcome is JsToolbarRuntime.RunOutcome.Success)
        assertEquals("HELLO!", outcome.output)
        assertNull(committed)
        assertNull(runtime.undo())
    }

    @Test
    fun run_commitsAndUndoRestores() {
        val runtime = JsToolbarRuntime()
        var committed: String? = null
        val outcome = runtime.run(meta(), upperScript, "hello", mapOf("suffix" to "!")) { committed = it }
        check(outcome is JsToolbarRuntime.RunOutcome.Success)
        assertEquals("HELLO!", outcome.output)
        assertEquals("HELLO!", committed)
        assertEquals("hello", runtime.undo())
        assertNull(runtime.undo())
    }

    @Test
    fun run_unchangedOutput_noCommitNoUndo() {
        val runtime = JsToolbarRuntime()
        var commits = 0
        val outcome = runtime.run(meta(), upperScript, "HELLO", mapOf("suffix" to "")) { commits++ }
        check(outcome is JsToolbarRuntime.RunOutcome.Success)
        assertEquals("HELLO", outcome.output)
        assertEquals(0, commits)
        assertNull(runtime.undo())
    }

    @Test
    fun run_missingRunEntry_isFailedNotThrow() {
        val runtime = JsToolbarRuntime()
        val outcome = runtime.run(
            meta(),
            "register({id: 'upper-case', version: '1.0.0', hosts: [], features: [], apps: [{id: 'upper', label: 'x', permissions: []}]});",
            "hello",
        ) { error("must not commit") }
        check(outcome is JsToolbarRuntime.RunOutcome.Failed)
        assertEquals("missing-run", outcome.kind)
    }

    @Test
    fun run_crashingPlugin_isFailedNotThrow() {
        val runtime = JsToolbarRuntime()
        val outcome = runtime.run(
            meta(),
            "register({id: 'upper-case', version: '1.0.0', hosts: [], features: [], apps: [{id: 'upper', label: 'x', permissions: []}]}); function run(t) { throw new Error('boom'); }",
            "hello",
        ) { error("must not commit") }
        check(outcome is JsToolbarRuntime.RunOutcome.Failed)
        assertTrue(outcome.kind.isNotEmpty())
    }

    @Test
    fun run_undeclaredHost_deniedHonestly() {
        val runtime = JsToolbarRuntime()
        val script = """
            register({id: 'upper-case', version: '1.0.0', hosts: ['api.example.com'], features: [],
              apps: [{id: 'upper', label: 'x', permissions: ['network.request']}]});
            function run(t) { return hime.fetch('https://evil.example.com/x'); }
        """.trimIndent()
        val outcome = runtime.run(meta(), script, "hello") { error("must not commit") }
        check(outcome is JsToolbarRuntime.RunOutcome.Denied)
        assertTrue(outcome.reason.contains("evil.example.com"))
    }

    @Test
    fun run_declaredHost_fetchGoesThroughHost() {
        val seen = mutableListOf<Pair<String, String?>>()
        val fetcher = HostFetcher { url, auth ->
            seen += url to auth
            "fetched!"
        }
        val runtime = JsToolbarRuntime(fetcher = fetcher)
        val script = """
            register({id: 'upper-case', version: '1.0.0', hosts: ['api.example.com'], features: [],
              apps: [{id: 'upper', label: 'x', permissions: ['network.request']}]});
            function run(t) { return hime.fetch('https://api.example.com/echo?x=1'); }
        """.trimIndent()
        val outcome = runtime.run(meta(), script, "hello") {}
        check(outcome is JsToolbarRuntime.RunOutcome.Success)
        assertEquals("fetched!", outcome.output)
        assertEquals(listOf("https://api.example.com/echo?x=1" to null), seen)
    }

    @Test
    fun run_invalidPort_deniedHonestly() {
        // P2-E：非法端口（越界／为零／非数字／空）一律诚实拒绝，
        // 不静默放行给 fetcher 由底层各自处理。
        val badUrls = listOf(
            "https://api.example.com:99999/x",
            "https://api.example.com:0/x",
            "https://api.example.com:abc/x",
            "https://api.example.com:/x",
        )
        for (badUrl in badUrls) {
            val runtime = JsToolbarRuntime(fetcher = HostFetcher { _, _ -> error("must not fetch") })
            val script = """
                register({id: 'upper-case', version: '1.0.0', hosts: ['api.example.com'], features: [],
                  apps: [{id: 'upper', label: 'x', permissions: ['network.request']}]});
                function run(t) { return hime.fetch('$badUrl'); }
            """.trimIndent()
            val outcome = runtime.run(meta(), script, "hello") { error("must not commit") }
            check(outcome is JsToolbarRuntime.RunOutcome.Denied) { "$badUrl -> $outcome" }
            assertTrue(outcome.reason.contains("invalid port"))
        }
    }

    @Test
    fun run_validExplicitPort_fetchGoesThrough() {
        val seen = mutableListOf<String>()
        val runtime = JsToolbarRuntime(fetcher = HostFetcher { url, _ ->
            seen += url
            "ok"
        })
        val script = """
            register({id: 'upper-case', version: '1.0.0', hosts: ['api.example.com'], features: [],
              apps: [{id: 'upper', label: 'x', permissions: ['network.request']}]});
            function run(t) { return hime.fetch('https://api.example.com:8443/echo'); }
        """.trimIndent()
        val outcome = runtime.run(meta(), script, "hello") {}
        check(outcome is JsToolbarRuntime.RunOutcome.Success)
        assertEquals(listOf("https://api.example.com:8443/echo"), seen)
    }

    @Test
    fun run_fetchInjectsSecretByFieldName_neverIntoScript() {
        val seen = mutableListOf<Pair<String, String?>>()
        val fetcher = HostFetcher { url, auth ->
            seen += url to auth
            "ok"
        }
        val runtime = JsToolbarRuntime(
            fetcher = fetcher,
            secretLookup = { pluginId, field ->
                if (pluginId == "js:upper-case" && field == "apiKey") "sk-secret" else null
            },
        )
        val script = """
            register({id: 'upper-case', version: '1.0.0', hosts: ['api.example.com'], features: [],
              apps: [{id: 'upper', label: 'x', permissions: ['network.request']}]});
            function run(t) { return hime.fetch('https://api.example.com/me', 'apiKey'); }
        """.trimIndent()
        val outcome = runtime.run(meta(), script, "hello") {}
        check(outcome is JsToolbarRuntime.RunOutcome.Success)
        assertEquals(listOf("https://api.example.com/me" to "Bearer sk-secret"), seen)
    }

    @Test
    fun run_infiniteLoop_hitsBudget() {
        val runtime = JsToolbarRuntime()
        val script = """
            register({id: 'upper-case', version: '1.0.0', hosts: [], features: [],
              apps: [{id: 'upper', label: 'x', permissions: []}]});
            function run(t) { while (true) {} }
        """.trimIndent()
        val outcome = runtime.run(meta(), script, "hello") { error("must not commit") }
        check(outcome is JsToolbarRuntime.RunOutcome.Failed)
        assertEquals("timeout", outcome.kind)
    }

    @Test
    fun run_userinfoBypass_deniedAndSecretNeverSent() {
        // P1-2：https://api.example.com:443@evil.example.com/ 的 host 是
        // evil.example.com，不是白名单里的 api.example.com；拒绝发生在
        // userinfo 检查（host 判定之前），理由即 userinfo，密钥绝不能
        // 发往它。
        var fetched = false
        val runtime = JsToolbarRuntime(
            fetcher = HostFetcher { _, _ ->
                fetched = true
                error("must not fetch")
            },
            secretLookup = { _, _ -> "sk-secret" },
        )
        val script = """
            register({id: 'upper-case', version: '1.0.0', hosts: ['api.example.com'], features: [],
              apps: [{id: 'upper', label: 'x', permissions: ['network.request']}]});
            function run(t) { return hime.fetch('https://api.example.com:443@evil.example.com/x', 'apiKey'); }
        """.trimIndent()
        val outcome = runtime.run(meta(), script, "hello") { error("must not commit") }
        check(outcome is JsToolbarRuntime.RunOutcome.Denied) { "userinfo bypass: $outcome" }
        assertTrue(outcome.reason.contains("userinfo"))
        assertFalse(fetched)
    }

    @Test
    fun run_userinfoToDeclaredHost_denied() {
        // 与 NetworkShim 同口径：URL 里带 userinfo 一律拒绝，哪怕 host 已声明。
        val runtime = JsToolbarRuntime(
            fetcher = HostFetcher { _, _ -> error("must not fetch") },
        )
        val script = """
            register({id: 'upper-case', version: '1.0.0', hosts: ['api.example.com'], features: [],
              apps: [{id: 'upper', label: 'x', permissions: ['network.request']}]});
            function run(t) { return hime.fetch('https://user:pass@api.example.com/x'); }
        """.trimIndent()
        val outcome = runtime.run(meta(), script, "hello") { error("must not commit") }
        check(outcome is JsToolbarRuntime.RunOutcome.Denied) { "userinfo accepted: $outcome" }
        assertTrue(outcome.reason.contains("userinfo"))
    }

    @Test
    fun run_logLinesCaptured() {
        val runtime = JsToolbarRuntime()
        val script = """
            register({id: 'upper-case', version: '1.0.0', hosts: [], features: [],
              apps: [{id: 'upper', label: 'x', permissions: []}]});
            function run(t) { hime.log('hi ' + t); return t; }
        """.trimIndent()
        val outcome = runtime.preview(meta(), script, "hello")
        check(outcome is JsToolbarRuntime.RunOutcome.Success)
        assertEquals(listOf("hi hello"), outcome.consoleLines)
    }
}
