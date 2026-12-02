// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** F16：插件字段声明 + 文件存储 + 目录缓存。 */
class JsPluginStoreTest {

    private lateinit var root: File
    private lateinit var store: JsPluginStore

    @Before
    fun setUp() {
        root = Files.createTempDirectory("js-plugin-store-test").toFile()
        store = JsPluginStore(root)
        // 缓存置空（null）：ensureLoaded 才会真的读盘；设成空列表会短路。
        JsPluginCatalog.resetForTest(null)
    }

    @After
    fun tearDown() {
        JsPluginCatalog.resetForTest(null)
        root.deleteRecursively()
    }

    private fun record(id: String = "upper-case"): JsPluginRecord {
        val meta = JsPluginMeta(
            id = id,
            name = "转大写",
            version = "1.0.0",
            hosts = listOf("api.example.com"),
            rejectedHosts = emptyList(),
            features = emptyList(),
            apps = listOf(JsPluginApp("upper", "转大写", setOf("editor.commit"))),
        )
        return JsPluginRecord(meta, "upper.js", 1000L)
    }

    private val script = "register({id:'upper-case',version:'1.0.0'}); function run(t){return t.toUpperCase();}"

    @Test
    fun saveListGet_roundTrip() {
        assertTrue(store.save(record(), script))
        val listed = store.list()
        assertEquals(1, listed.size)
        assertEquals("upper-case", listed.first().meta.id)
        assertEquals("upper.js", listed.first().sourceName)
        assertEquals(script, store.readScript("upper-case"))
        assertEquals("upper-case", store.get("upper-case")?.meta?.id)
        assertEquals(setOf("upper-case"), store.importedIds())
    }

    @Test
    fun save_overwrite_keepsRecordButReplacesScript() {
        assertTrue(store.save(record(), script))
        val v2 = "function run(t){return t.toLowerCase();}"
        assertTrue(store.save(record().copy(meta = record().meta.copy(version = "1.0.1")), v2))
        assertEquals(1, store.list().size)
        assertEquals("1.0.1", store.get("upper-case")?.meta?.version)
        assertEquals(v2, store.readScript("upper-case"))
    }

    @Test
    fun save_invalidId_rejected() {
        assertFalse(store.save(record("../evil"), script))
    }

    @Test
    fun save_tooLarge_rejected() {
        assertFalse(store.save(record(), "x".repeat(JsPluginMeta.MAX_SCRIPT_BYTES + 1)))
    }

    @Test
    fun list_prunesOrphanMeta() {
        assertTrue(store.save(record(), script))
        // 模拟脚本文件丢失：只删脚本，留元数据。
        store.scriptFile("upper-case", store.get("upper-case")?.scriptDigest).delete()
        assertTrue(store.list().isEmpty())
        assertNull(store.get("upper-case"))
    }

    @Test
    fun list_prunesDigestMismatch() {
        assertTrue(store.save(record(), script))
        val file = store.scriptFile("upper-case", store.get("upper-case")?.scriptDigest)
        file.writeText("tampered")
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun delete_removesPlugin() {
        assertTrue(store.save(record(), script))
        assertTrue(store.delete("upper-case"))
        assertTrue(store.list().isEmpty())
        assertFalse(store.delete("../evil"))
    }

    @Test
    fun fields_parseAndSecretsExcluded() {
        val fields = JsPluginFields.parse(
            """[{"key":"apiKey","kind":"secret","label":"密钥","default":""},
                {"key":"model","kind":"select","label":"模型","default":"a",
                 "options":[{"label":"甲","value":"a"},{"label":"乙","value":"b"}]},
                {"key":"bad"},
                {"kind":"text","label":"no key"}]""",
        )
        assertEquals(2, fields.size)
        assertTrue(fields.first().isSecret)
        val current = JsPluginFields.currentValues(fields, mapOf("model" to "b"))
        assertEquals(mapOf("model" to "b"), current)
        assertEquals("乙", JsPluginFields.displayValue(fields[1], "b"))
        assertEquals("zzz", JsPluginFields.displayValue(fields[1], "zzz"))
    }

    @Test
    fun fields_visibleWhen() {
        val fields = JsPluginFields.parse(
            """[{"key":"a","kind":"switch","label":"A","default":"off"},
                {"key":"b","kind":"text","label":"B","default":"",
                 "visibleWhen":{"key":"a","value":"on"}}]""",
        )
        assertEquals(2, fields.size)
        assertTrue(JsPluginFields.isVisible(fields[1], mapOf("a" to "on")))
        assertFalse(JsPluginFields.isVisible(fields[1], mapOf("a" to "off")))
        assertTrue(JsPluginFields.isVisible(fields[1], emptyMap()))
    }

    @Test
    fun catalog_loadAndToolbarApps() {
        assertTrue(store.save(record(), script))
        val specs = JsPluginCatalog.ensureLoaded(store)
        assertEquals(1, specs.size)
        assertEquals("js:upper-case", specs.first().providerId)
        val apps = JsPluginCatalog.toolbarApps()
        assertEquals(1, apps.size)
        assertEquals("js:upper-case", apps.first().pluginId)
        assertEquals("upper", apps.first().appId)
        assertEquals("转大写", apps.first().label)
        JsPluginCatalog.invalidate()
        assertTrue(JsPluginCatalog.cached().isEmpty())
    }
}
