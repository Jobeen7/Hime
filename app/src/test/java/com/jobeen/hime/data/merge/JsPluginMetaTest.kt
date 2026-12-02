// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F16：插件 manifest 解析（管理层格式原样接受）与导入策略。 */
class JsPluginMetaTest {

    private fun metaJson(
        id: String = "upper-case",
        hosts: String = "\"api.example.com\"",
        features: String = "",
        // 注意：这里传单个对象或逗号分隔的多个对象，模板外层再包 []；不要传已带 [] 的数组。
        apps: String = """{"id":"upper","label":"转大写","permissions":["editor.commit"]}""",
    ): String = """{"id":"$id","name":"转大写","version":"1.0.0","hosts":[$hosts],"features":[$features],"apps":[$apps]}"""

    @Test
    fun parse_toolbarApp_ok() {
        val meta = JsPluginMeta.parse(metaJson()) ?: error("parse failed")
        assertEquals("upper-case", meta.id)
        assertEquals("转大写", meta.displayName)
        assertEquals("1.0.0", meta.version)
        assertEquals(listOf("api.example.com"), meta.hosts)
        assertEquals(listOf("upper"), meta.apps.map { it.id })
        assertEquals("js.upper", meta.apps.first().command)
        assertEquals("js:upper-case", meta.providerId)
    }

    @Test
    fun parse_hosts_normalizedAndRejectedKept() {
        val meta = JsPluginMeta.parse(
            metaJson(hosts = "\"API.Example.COM.\",\"*.bad.example\",\"bad host\",\"ok.example.com\",\"ok.example.com\""),
        ) ?: error("parse failed")
        assertEquals(listOf("api.example.com", "ok.example.com"), meta.hosts)
        assertEquals(listOf("*.bad.example", "bad host"), meta.rejectedHosts)
    }

    @Test
    fun parse_invalidAppId_returnsNull() {
        assertNull(JsPluginMeta.parse(metaJson(apps = """{"id":"../evil","label":"x","permissions":[]}""")))
    }

    @Test
    fun parse_unknownPermission_returnsNull() {
        assertNull(
            JsPluginMeta.parse(
                metaJson(apps = """{"id":"a","label":"x","permissions":["no.such.perm"]}"""),
            ),
        )
    }

    @Test
    fun parse_duplicateAppId_returnsNull() {
        assertNull(
            JsPluginMeta.parse(
                metaJson(
                    apps = """{"id":"a","label":"x","permissions":[]},{"id":"a","label":"y","permissions":[]}""",
                ),
            ),
        )
    }

    @Test
    fun parse_notJson_returnsNull() {
        assertNull(JsPluginMeta.parse("not json"))
        assertNull(JsPluginMeta.parse(""))
    }

    @Test
    fun parse_blankName_fallsBackToId() {
        val meta = JsPluginMeta.parse(
            """{"id":"abc","name":"","version":"1","hosts":[],"features":[],"apps":[{"id":"a","label":"","permissions":[]}]}""",
        ) ?: error("parse failed")
        assertEquals("abc", meta.displayName)
        assertEquals("a", meta.apps.first().label)
    }

    @Test
    fun record_encodeDecode_roundTrip() {
        val meta = JsPluginMeta.parse(metaJson()) ?: error("parse failed")
        val record = JsPluginRecord(meta, "upper.js", 123456789L, "a".repeat(64))
        val decoded = JsPluginRecord.decode(record.encode()) ?: error("decode failed")
        assertEquals(record.meta.id, decoded.meta.id)
        assertEquals(record.meta.hosts, decoded.meta.hosts)
        assertEquals(record.sourceName, decoded.sourceName)
        assertEquals(record.importedAt, decoded.importedAt)
        assertEquals(record.scriptDigest, decoded.scriptDigest)
    }

    @Test
    fun record_badDigest_rejected() {
        val meta = JsPluginMeta.parse(metaJson()) ?: error("parse failed")
        val record = JsPluginRecord(meta, "upper.js", 1L, "not-a-digest")
        assertNull(JsPluginRecord.decode(record.encode()))
    }

    @Test
    fun isValidId_rules() {
        assertTrue(JsPluginMeta.isValidId("a"))
        assertTrue(JsPluginMeta.isValidId("my-plugin.v2_x"))
        assertFalse(JsPluginMeta.isValidId(""))
        assertFalse(JsPluginMeta.isValidId("../evil"))
        assertFalse(JsPluginMeta.isValidId("a/b"))
        assertFalse(JsPluginMeta.isValidId("a".repeat(65)))
    }

    @Test
    fun policy_validToolbarApp_passes() {
        val meta = JsPluginMeta.parse(metaJson()) ?: error("parse failed")
        assertNull(JsPluginImportPolicy.validate(meta, emptySet()))
    }

    @Test
    fun policy_zeroHosts_toolbarLocal_ok() {
        // 纯本地变换的工具栏插件可以零域名。
        val meta = JsPluginMeta.parse(metaJson(hosts = "")) ?: error("parse failed")
        assertEquals(emptyList<String>(), meta.hosts)
        assertNull(JsPluginImportPolicy.validate(meta, emptySet()))
    }

    @Test
    fun policy_networkAppWithoutHosts_rejected() {
        val meta = JsPluginMeta.parse(
            metaJson(
                hosts = "",
                apps = """{"id":"net","label":"联网","permissions":["network.request"]}""",
            ),
        ) ?: error("parse failed")
        assertEquals(JsPluginImportPolicy.Reason.NO_HOSTS, JsPluginImportPolicy.validate(meta, emptySet()))
    }

    @Test
    fun policy_noCapability_rejected() {
        val meta = JsPluginMeta.parse(metaJson(features = "", apps = "")) ?: error("parse failed")
        assertEquals(JsPluginImportPolicy.Reason.NO_CAPABILITY, JsPluginImportPolicy.validate(meta, emptySet()))
    }

    @Test
    fun policy_voiceWithoutHosts_rejected() {
        val meta = JsPluginMeta.parse(
            metaJson(
                hosts = "",
                features = """{"type":"voice.asr","id":"asr","label":"识别","sampleRate":16000}""",
                apps = "",
            ),
        ) ?: error("parse failed")
        assertEquals(JsPluginImportPolicy.Reason.NO_HOSTS, JsPluginImportPolicy.validate(meta, emptySet()))
    }

    @Test
    fun policy_reservedId_rejected() {
        val meta = JsPluginMeta.parse(metaJson(id = "builtin.evil")) ?: error("parse failed")
        assertEquals(JsPluginImportPolicy.Reason.RESERVED_ID, JsPluginImportPolicy.validate(meta, emptySet()))
        val meta2 = JsPluginMeta.parse(metaJson(id = "offline")) ?: error("parse failed")
        assertEquals(JsPluginImportPolicy.Reason.RESERVED_ID, JsPluginImportPolicy.validate(meta2, emptySet()))
    }

    @Test
    fun policy_builtinProviderId_rejected() {
        val meta = JsPluginMeta.parse(metaJson(id = "qwen-asr")) ?: error("parse failed")
        assertEquals(
            JsPluginImportPolicy.Reason.RESERVED_ID,
            JsPluginImportPolicy.validate(meta, setOf("js:qwen-asr")),
        )
    }

    @Test
    fun policy_sizeLimit() {
        assertNull(JsPluginImportPolicy.checkSize(JsPluginMeta.MAX_SCRIPT_BYTES))
        assertEquals(
            JsPluginImportPolicy.Reason.TOO_LARGE,
            JsPluginImportPolicy.checkSize(JsPluginMeta.MAX_SCRIPT_BYTES + 1),
        )
    }
}
