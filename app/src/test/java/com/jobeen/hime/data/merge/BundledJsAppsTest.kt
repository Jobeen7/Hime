// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.speech.cloud.BridgeFunction
import com.jobeen.hime.base.speech.cloud.RhinoSession
import com.jobeen.hime.base.util.DigestUtil
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.ScriptableObject

/**
 * 内置 JS 应用预设单测（F16b）：3 个预设逐个可安装（manifest＋脚本＋注册声明
 * 三重校验）、逐个可解析（Rhino 只解析不执行）、llm-assistant 与 F12 原生
 * 助手不重复、非法预设诚实拒装。只用主机 JVM，不触 Android 运行时。
 */
class BundledJsAppsTest {

    /** 源码树资产根（Gradle 工作目录两种可能，与布局包测试同口径）。 */
    private fun assetsRoot(): File {
        val candidates = listOf(
            File("app/src/main/assets"),
            File("src/main/assets"),
        )
        return candidates.firstOrNull { File(it, "js-apps/bundled").isDirectory }
            ?: throw AssertionError("js-apps assets dir missing (tried $candidates)")
    }

    private fun readAsset(assetBase: String, ext: String): String =
        File(assetsRoot(), "${BundledJsApps.JS_APP_ASSET_DIR}/$assetBase.$ext")
            .readText(Charsets.UTF_8)

    private fun realInputs(): List<Triple<String, String, String>> =
        BundledJsApps.BUNDLED_PRESETS.map { entry ->
            Triple(entry.pluginId, readAsset(entry.assetBase, "json"), readAsset(entry.assetBase, "js"))
        }

    @Test
    fun `registry lists exactly three presets with unique ids files and names`() {
        assertEquals(3, BundledJsApps.BUNDLED_PRESETS.size)
        assertEquals(
            listOf("bilibili-translate", "llm-assistant", "youdao-free-translate"),
            BundledJsApps.BUNDLED_PRESETS.map { it.pluginId },
        )
        assertEquals(
            listOf("bilibili-translate", "llm-assistant", "youdao-free-translate"),
            BundledJsApps.BUNDLED_PRESETS.map { it.assetBase },
        )
        assertEquals(
            listOf("哔哩哔哩翻译", "LLM 助手", "有道翻译"),
            BundledJsApps.BUNDLED_PRESETS.map { it.displayName },
        )
        for (entry in BundledJsApps.BUNDLED_PRESETS) {
            assertTrue("file name must be ASCII: ${entry.assetBase}", entry.assetBase.all { it.code < 128 })
        }
        assertEquals(3, BundledJsApps.BUNDLED_PRESETS.map { it.pluginId }.toSet().size)
        assertEquals(3, BundledJsApps.BUNDLED_PRESETS.map { it.assetBase }.toSet().size)
    }

    @Test
    fun `all six assets exist in the source tree and none is missing`() {
        assertTrue(BundledJsApps.missingInSourceTree(assetsRoot()).isEmpty())
        for (entry in BundledJsApps.BUNDLED_PRESETS) {
            assertTrue(File(assetsRoot(), "${BundledJsApps.JS_APP_ASSET_DIR}/${entry.assetBase}.js").isFile)
            assertTrue(File(assetsRoot(), "${BundledJsApps.JS_APP_ASSET_DIR}/${entry.assetBase}.json").isFile)
        }
    }

    @Test
    fun `install all three presets from real assets with zero failures`() {
        val report = BundledJsApps.installAll(realInputs())
        assertTrue("failures: ${report.failures}", report.failures.isEmpty())
        assertEquals(3, report.records.size)
        assertEquals(
            listOf("bilibili-translate", "llm-assistant", "youdao-free-translate"),
            report.records.map { it.meta.id },
        )
        for (record in report.records) {
            assertEquals("js:${record.meta.id}", record.meta.providerId)
            assertEquals("bundled:${record.meta.id}", record.sourceName)
            assertEquals(0L, record.importedAt)
            assertNotEquals(null, record.scriptDigest)
            assertEquals(64, record.scriptDigest!!.length)
            assertTrue(record.scriptDigest.matches(Regex("[0-9a-f]{64}")))
            for (app in record.meta.apps) {
                assertEquals("js.${app.id}", app.command)
            }
        }
    }

    @Test
    fun `each preset script parses under Rhino and stays under the size cap`() {
        for ((pluginId, _, script) in realInputs()) {
            assertTrue(
                "script over cap: $pluginId",
                script.toByteArray(Charsets.UTF_8).size < JsPluginMeta.MAX_SCRIPT_BYTES,
            )
            assertEquals("syntax error in $pluginId", null, BundledJsApps.checkScriptSyntax(script, "$pluginId.js"))
        }
        assertEquals(null, BundledJsApps.checkScriptSyntax("function f() { return 1; }", "ok.js"))
        assertTrue(BundledJsApps.checkScriptSyntax("function f( {", "bad.js")!!.isNotEmpty())
    }

    /**
     * 顶层试运行（生产 Rhino 沙箱，ES6）：只放一个仅捕获注册调用的 foxy 桩，
     * 无网络、无编辑器、无对话框；脚本顶层执行后自报的插件／应用 id 须与
     * manifest 一致。这是在 Hime 引擎上“可运行”的注册级证据；对话框与
     * 联网的完整执行等 F16 运行时提供宿主桥后走真机验收。
     */
    private fun probeRegistration(script: String, sourceName: String): Triple<String, String?, List<String>> {
        val captured = mutableMapOf<String, NativeObject>()
        RhinoSession.create().use { session ->
            fun captureSlot(name: String): NativeObject {
                val slot = NativeObject()
                slot.put("register", slot, BridgeFunction { args ->
                    captured[name] = args.firstOrNull() as? NativeObject ?: NativeObject()
                    null
                })
                return slot
            }
            val foxy = NativeObject()
            foxy.put("plugin", foxy, captureSlot("plugin"))
            foxy.put("service", foxy, captureSlot("service"))
            foxy.put("app", foxy, captureSlot("app"))
            foxy.put("locale", foxy, "zh-CN")
            session.putBridge("foxy", foxy)
            session.eval(script, sourceName, 5000L)
        }
        val plugin = captured["plugin"] ?: error("plugin not registered")
        val app = captured["app"] ?: error("app not registered")
        val pluginId = ScriptableObject.getProperty(plugin, "id").toString()
        val serviceId = captured["service"]?.let { ScriptableObject.getProperty(it, "id").toString() }
        val appId = ScriptableObject.getProperty(app, "id").toString()
        return Triple(pluginId, serviceId, listOf(appId))
    }

    @Test
    fun `each preset top level runs in the production Rhino sandbox and self-reports its meta ids`() {
        for ((pluginId, metaJson, script) in realInputs()) {
            val meta = JsPluginMeta.parse(metaJson)!!
            val (reportedPluginId, reportedServiceId, reportedAppIds) = probeRegistration(script, "$pluginId.js")
            assertEquals(pluginId, reportedPluginId)
            assertEquals(meta.apps.map { it.id }, reportedAppIds)
            if (pluginId == "bilibili-translate") {
                assertEquals("text.translate", reportedServiceId)
            } else {
                assertNull(reportedServiceId)
            }
        }
    }

    @Test
    fun `each preset script declares the plugin and app registrations its meta claims`() {
        for ((pluginId, metaJson, script) in realInputs()) {
            val meta = JsPluginMeta.parse(metaJson)!!
            assertTrue("registration mismatch: $pluginId", BundledJsApps.declaresRegistration(script, meta))
            assertTrue(script.contains("foxy.plugin.register"))
            assertTrue(script.contains("foxy.app.register"))
        }
    }

    @Test
    fun `llm-assistant is counted once and never collides with the native F12 assistant`() {
        assertEquals(1, BundledJsApps.BUNDLED_PRESETS.count { it.pluginId == "llm-assistant" })
        assertEquals(1, BundledJsApps.BUNDLED_PRESETS.count { it.pluginId == "bilibili-translate" })
        assertEquals(1, BundledJsApps.BUNDLED_PRESETS.count { it.pluginId == "youdao-free-translate" })
        val allAppIds = realInputs().flatMap { (_, metaJson, _) ->
            JsPluginMeta.parse(metaJson)!!.apps.map { it.id }
        }
        assertEquals(listOf("bilibili_translate", "llm_assistant", "youdao_translate"), allAppIds)
        assertEquals(3, allAppIds.toSet().size)
        assertTrue("llm app id must not be the native assistant id", "llm_assistant" !in BundledJsApps.RESERVED_APP_IDS)
        assertTrue("no preset may use the native assistant plugin id", BundledJsApps.BUNDLED_PRESETS.none { it.pluginId == "ai_assistant" })
        assertTrue(allAppIds.none { it in BundledJsApps.RESERVED_APP_IDS })
        assertEquals("llm-assistant", BundledJsApps.DYNAMIC_HOSTS_PLUGIN_ID)
        val llmMeta = JsPluginMeta.parse(readAsset("llm-assistant", "json"))!!
        assertTrue("llm-assistant declares no static hosts", llmMeta.hosts.isEmpty())
    }

    @Test
    fun `install rejects bad meta id mismatch bad id and reserved app id`() {
        val (_, goodMeta, goodScript) = realInputs()[2]
        assertTrue(BundledJsApps.install("youdao-free-translate", "{not json", goodScript) is BundledJsApps.InstallResult.Fail)
        val wrongId = BundledJsApps.install("bilibili-translate", goodMeta, goodScript)
        assertTrue(wrongId is BundledJsApps.InstallResult.Fail)
        assertEquals("id_mismatch", (wrongId as BundledJsApps.InstallResult.Fail).reason)
        val blankIdMeta = """{"id":"","name":"x","version":"1","hosts":[],"features":[],"apps":[{"id":"a","label":"a","permissions":[]}]}"""
        val blankId = BundledJsApps.install("", blankIdMeta, goodScript)
        assertTrue(blankId is BundledJsApps.InstallResult.Fail)
        assertEquals("bad_id", (blankId as BundledJsApps.InstallResult.Fail).reason)
        val reservedMeta = """{"id":"x","name":"x","version":"1","hosts":[],"features":[],"apps":[{"id":"ai_assistant","label":"x","permissions":[]}]}"""
        val reserved = BundledJsApps.install("x", reservedMeta, goodScript)
        assertTrue(reserved is BundledJsApps.InstallResult.Fail)
        assertEquals("app_id_reserved:ai_assistant", (reserved as BundledJsApps.InstallResult.Fail).reason)
    }

    @Test
    fun `install rejects oversize script rejected hosts and registration mismatch`() {
        val (pluginId, metaJson, _) = realInputs()[0]
        val huge = "x".repeat(JsPluginMeta.MAX_SCRIPT_BYTES + 1)
        val oversize = BundledJsApps.install(pluginId, metaJson, huge)
        assertTrue(oversize is BundledJsApps.InstallResult.Fail)
        assertEquals("script_too_large", (oversize as BundledJsApps.InstallResult.Fail).reason)
        val badHostMeta = """{"id":"x","name":"x","version":"1","hosts":["*.bad.example"],"features":[],"apps":[{"id":"a","label":"a","permissions":[]}]}"""
        val badHost = BundledJsApps.install("x", badHostMeta, "foxy.plugin.register({id:\"x\"}); foxy.app.register({id:\"a\"});")
        assertTrue(badHost is BundledJsApps.InstallResult.Fail)
        assertTrue((badHost as BundledJsApps.InstallResult.Fail).reason.startsWith("rejected_hosts:"))
        val noRegister = BundledJsApps.install(pluginId, metaJson, "var a = 1;")
        assertTrue(noRegister is BundledJsApps.InstallResult.Fail)
        assertEquals("registration_mismatch", (noRegister as BundledJsApps.InstallResult.Fail).reason)
    }

    @Test
    fun `installAll reports a duplicated preset instead of silently overwriting`() {
        val inputs = realInputs() + realInputs().first { it.first == "llm-assistant" }
        val report = BundledJsApps.installAll(inputs)
        assertEquals(3, report.records.size)
        assertEquals(1, report.failures.size)
        assertEquals("llm-assistant", report.failures.single().pluginId)
        assertEquals("duplicate_plugin_id", report.failures.single().reason)
    }

    @Test
    fun `feature registry lists js_app_presets as preview`() {
        val entry = FeatureRegistry.entries.firstOrNull { it.id == "js_app_presets" }
        assertNotEquals(null, entry)
        assertEquals(FeatureRegistry.Status.PREVIEW, entry!!.status)
        assertEquals(FeatureRegistry.Category.AI_PLUGIN, entry.category)
    }

    @Test
    fun `digestUtil sha256Hex matches the known vector`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            DigestUtil.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
    }

    @Test
    fun `mergeBundled appends presets after store specs and store wins on id clash`() {
        val report = BundledJsApps.installAll(realInputs())
        assertTrue("failures: ${report.failures}", report.failures.isEmpty())
        val storeSpec = JsPluginCatalog.Spec(
            id = "llm-assistant",
            label = "用户导入的 LLM",
            version = "9.9",
            hosts = emptySet(),
            apps = emptyList(),
            sourceName = "user",
            importedAt = 1L,
        )
        val merged = JsPluginCatalog.mergeBundled(listOf(storeSpec), report.records)
        assertEquals(3, merged.size)
        assertEquals("llm-assistant", merged[0].id)
        assertEquals("用户导入的 LLM", merged[0].label)
        assertEquals(
            listOf("bilibili-translate", "youdao-free-translate"),
            merged.drop(1).map { it.id },
        )
    }

    @Test
    fun `mergeBundled with empty store returns all presets and empty bundled is identity`() {
        val report = BundledJsApps.installAll(realInputs())
        assertTrue("failures: ${report.failures}", report.failures.isEmpty())
        assertEquals(
            listOf("bilibili-translate", "llm-assistant", "youdao-free-translate"),
            JsPluginCatalog.mergeBundled(emptyList(), report.records).map { it.id },
        )
        val storeSpec = JsPluginCatalog.Spec(
            id = "upper-case",
            label = "转大写",
            version = "1.0.0",
            hosts = emptySet(),
            apps = emptyList(),
            sourceName = "user",
            importedAt = 2L,
        )
        assertEquals(listOf(storeSpec), JsPluginCatalog.mergeBundled(listOf(storeSpec), emptyList()))
    }
}
