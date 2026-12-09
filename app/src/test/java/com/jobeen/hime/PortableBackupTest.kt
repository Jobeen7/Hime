package com.jobeen.hime

import com.jobeen.hime.data.backup.PortableBackup
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * §3.2-15 便携 JSON 备份口径：schema 1、32 MiB 上限、个人数据显式
 * opt-in。与加密 zip 备份并存，不替换。纯函数层（投影／编解码）
 * 走 kotlinx.serialization，可在 JVM 单测里跑；Android 绑定层
 * [PortableBackup.export] 需真机／CI 覆盖（本机内存不足，不跑 Gradle）。
 */
class PortableBackupTest {

    /** 一份含全部段的模拟载荷：段键与 BackupManager.collectPayload 一致。 */
    private fun sampleRoot(): JsonObject = buildJsonObject {
        put("prefs", buildJsonObject { put("keyboard_layout", JsonPrimitive("26")) })
        put("clipboard", buildJsonObject { put("row", JsonPrimitive("secret-clip")) })
        put("clipboard_groups", buildJsonObject { put("name", JsonPrimitive("mine")) })
        put("phrases", buildJsonObject { put("text", JsonPrimitive("hello")) })
        put("candidatePrefers", buildJsonObject { put("text", JsonPrimitive("ni")) })
        put("candidateSortings", buildJsonObject { put("key", JsonPrimitive("a")) })
        put("ai_providers", buildJsonObject { put("name", JsonPrimitive("mine")) })
        put("ai_provider_models", buildJsonObject { put("modelID", JsonPrimitive("m")) })
        put("ai_system_prompts", buildJsonObject { put("body", JsonPrimitive("sys")) })
        put("ai_user_prompts", buildJsonObject { put("templateBody", JsonPrimitive("tmpl")) })
        put("ai_instructions", buildJsonObject { put("name", JsonPrimitive("ins")) })
        put("ai_conversations", buildJsonObject { put("title", JsonPrimitive("chat")) })
        put("ai_messages", buildJsonObject { put("content", JsonPrimitive("hi")) })
        put("input_stats_json", JsonPrimitive("{}"))
        put("themes", buildJsonObject { put("file", JsonPrimitive("a")) })
        put("userdb", buildJsonObject { put("dict", JsonPrimitive("x")) })
        put("manifest", buildJsonObject { put("payloadVersion", JsonPrimitive(1)) })
    }

    private fun sectionsOf(doc: JsonObject): JsonObject = doc["sections"]!!.jsonObject

    @Test
    fun constantsMatchSpec() {
        assertEquals(1, PortableBackup.SCHEMA_VERSION)
        assertEquals(32 * 1024 * 1024, PortableBackup.MAX_BYTES)
        assertEquals("hime-portable-backup", PortableBackup.FORMAT)
    }

    @Test
    fun projectDropsPersonalSectionsByDefault() {
        val doc = PortableBackup.project(sampleRoot())
        assertFalse(doc["personalDataIncluded"]!!.jsonPrimitive.boolean)
        val sections = sectionsOf(doc)
        // 个人数据段默认全部剔除。
        for (key in PortableBackup.PERSONAL_SECTIONS) {
            assertFalse("personal section $key must be dropped by default", sections.containsKey(key))
        }
        // 非个人段保留；zip 口径的 manifest 不进便携信封（计数口径不同）。
        assertTrue(sections.containsKey("prefs"))
        assertTrue(sections.containsKey("themes"))
        assertTrue(sections.containsKey("ai_providers"))
        assertTrue(sections.containsKey("ai_system_prompts"))
        assertTrue(sections.containsKey("input_stats_json"))
        assertFalse(sections.containsKey("manifest"))
    }

    @Test
    fun projectKeepsPersonalSectionsWhenOptedIn() {
        val doc = PortableBackup.project(
            sampleRoot(),
            PortableBackup.PortableOptions(includePersonalData = true),
        )
        assertTrue(doc["personalDataIncluded"]!!.jsonPrimitive.boolean)
        val sections = sectionsOf(doc)
        for (key in PortableBackup.PERSONAL_SECTIONS) {
            assertTrue("personal section $key must be kept when opted in", sections.containsKey(key))
        }
    }

    @Test
    fun projectPreservesSectionContent() {
        val root = sampleRoot()
        val doc = PortableBackup.project(root)
        assertEquals(root["prefs"], sectionsOf(doc)["prefs"])
        assertEquals(root["themes"], sectionsOf(doc)["themes"])
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val bytes = PortableBackup.encode(PortableBackup.project(sampleRoot()))
        val decoded = PortableBackup.decode(bytes)
        assertFalse(decoded.personalIncluded)
        assertEquals(
            setOf("prefs", "ai_providers", "ai_provider_models", "ai_system_prompts",
                "ai_instructions", "input_stats_json", "themes"),
            decoded.sectionNames.toSet(),
        )
        assertEquals("26", decoded.json["sections"]!!.jsonObject["prefs"]!!
            .jsonObject["keyboard_layout"]!!.jsonPrimitive.content)
    }

    @Test
    fun decodeRoundTripWithOptIn() {
        val bytes = PortableBackup.encode(
            PortableBackup.project(sampleRoot(), PortableBackup.PortableOptions(true)),
        )
        val decoded = PortableBackup.decode(bytes)
        assertTrue(decoded.personalIncluded)
        assertTrue(decoded.sectionNames.contains("clipboard"))
        assertTrue(decoded.sectionNames.contains("userdb"))
    }

    @Test
    fun decodeRejectsWrongFormat() {
        val bad = buildJsonObject {
            put("format", "something-else")
            put("schemaVersion", 1)
            put("personalDataIncluded", false)
            put("sections", buildJsonObject {})
        }
        assertThrowsPortable { PortableBackup.decode(PortableBackup.encode(bad)) }
    }

    @Test
    fun decodeRejectsNonOneSchemaVersion() {
        for (version in listOf(0, 2)) {
            val bad = buildJsonObject {
                put("format", PortableBackup.FORMAT)
                put("schemaVersion", version)
                put("personalDataIncluded", false)
                put("sections", buildJsonObject {})
            }
            assertThrowsPortable { PortableBackup.decode(PortableBackup.encode(bad)) }
        }
        // 非整数版本号同样拒绝。
        val badType = buildJsonObject {
            put("format", PortableBackup.FORMAT)
            put("schemaVersion", "1")
            put("personalDataIncluded", false)
            put("sections", buildJsonObject {})
        }
        assertThrowsPortable { PortableBackup.decode(PortableBackup.encode(badType)) }
    }

    @Test
    fun decodeRejectsMissingSections() {
        val bad = buildJsonObject {
            put("format", PortableBackup.FORMAT)
            put("schemaVersion", 1)
            put("personalDataIncluded", false)
        }
        assertThrowsPortable { PortableBackup.decode(PortableBackup.encode(bad)) }
    }

    @Test
    fun decodeRejectsPersonalSectionsWhenFlagFalse() {
        // 信封说没含个人数据，段里却有剪贴板：自相矛盾，拒绝。
        val bad = buildJsonObject {
            put("format", PortableBackup.FORMAT)
            put("schemaVersion", 1)
            put("personalDataIncluded", false)
            put("sections", buildJsonObject {
                put("clipboard", buildJsonObject { put("row", JsonPrimitive("x")) })
            })
        }
        assertThrowsPortable { PortableBackup.decode(PortableBackup.encode(bad)) }
    }

    @Test
    fun decodeRejectsMalformedJson() {
        assertThrowsPortable { PortableBackup.decode("{not json".toByteArray(Charsets.UTF_8)) }
    }

    @Test
    fun sizeCapRejectsOversize() {
        val oversize = ByteArray(PortableBackup.MAX_BYTES + 1)
        assertThrowsPortable { PortableBackup.checkSize(oversize) }
        assertThrowsPortable { PortableBackup.decode(oversize) }
        // 边界值：正好 32 MiB 通过（只验尺寸门，不解析内容时不抛尺寸错）。
        PortableBackup.checkSize(ByteArray(PortableBackup.MAX_BYTES))
    }

    private inline fun assertThrowsPortable(block: () -> Unit) {
        try {
            block()
        } catch (e: PortableBackup.PortableBackupException) {
            return
        }
        fail("expected PortableBackupException")
    }
}
