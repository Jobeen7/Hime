// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 覆盖层单测（施工方案 §2.3 第 3/6 条）：
 * 深合并（null = 删除）、补丁导出格式、导入校验。
 */
class SkinOverridesTest {

    private fun obj(vararg pairs: Pair<String, String>): JsonObject =
        buildJsonObject { for ((k, v) in pairs) put(k, v) }

    @Test
    fun merge_deepMergesObjectsAndReplacesScalars() {
        val base = buildJsonObject {
            put("colors", obj("a" to "#FF000000", "b" to "#FF111111"))
            put("keySizeSp", "22")
        }
        val override = buildJsonObject {
            put("colors", obj("b" to "#FF222222", "c" to "#FF333333"))
            put("keySizeSp", "26")
        }
        val merged = SkinOverrides.merge(base, override)
        val colors = merged["colors"] as JsonObject
        assertEquals("#FF000000", (colors["a"] as JsonPrimitive).content)
        assertEquals("#FF222222", (colors["b"] as JsonPrimitive).content)
        assertEquals("#FF333333", (colors["c"] as JsonPrimitive).content)
        assertEquals("26", (merged["keySizeSp"] as JsonPrimitive).content)
    }

    @Test
    fun merge_nullDeletesKey() {
        val base = obj("a" to "#FF000000", "b" to "#FF111111")
        val override = buildJsonObject { put("b", kotlinx.serialization.json.JsonNull) }
        val merged = SkinOverrides.merge(base, override)
        assertEquals("#FF000000", (merged["a"] as JsonPrimitive).content)
        assertNull(merged["b"])
    }

    @Test
    fun merge_emptyOverrideReturnsBase() {
        val base = obj("a" to "#FF000000")
        assertEquals(base, SkinOverrides.merge(base, JsonObject(emptyMap())))
    }

    @Test
    fun buildPatchExport_hasFormatAndTheme() {
        val patch = buildJsonObject { put("colors", obj("a" to "#FF000000")) }
        val text = SkinOverrides.buildPatchExport(
            themeId = "amoled",
            themeName = "暗夜",
            appVersion = "0.0.1",
            patch = patch,
        )
        val exported = SkinOverridesTestJson.decode(text)
        assertEquals("hime-theme-patch", (exported["_format"] as JsonPrimitive).content)
        assertEquals("amoled", (exported["themeId"] as JsonPrimitive).content)
        assertEquals("暗夜", (exported["themeName"] as JsonPrimitive).content)
        assertEquals("0.0.1", (exported["appVersion"] as JsonPrimitive).content)
        assertTrue(exported.containsKey("patch"))
    }

    @Test
    fun validatePatchImport_rejectsNonPatch() {
        assertTrue(
            SkinOverrides.validatePatchImport("", "amoled")
                is SkinOverrides.PatchImport.Rejected,
        )
        assertTrue(
            SkinOverrides.validatePatchImport("not json", "amoled")
                is SkinOverrides.PatchImport.Rejected,
        )
        assertTrue(
            SkinOverrides.validatePatchImport("""{"a":1}""", "amoled")
                is SkinOverrides.PatchImport.Rejected,
        )
    }

    @Test
    fun validatePatchImport_rejectsThemeMismatch() {
        val text = SkinOverrides.buildPatchExport(
            themeId = "amoled",
            themeName = "暗夜",
            appVersion = "0.0.1",
            patch = buildJsonObject { put("colors", obj("a" to "#FF000000")) },
        )
        val result = SkinOverrides.validatePatchImport(text, "light")
        assertTrue(result is SkinOverrides.PatchImport.Rejected)
        assertTrue(
            (result as SkinOverrides.PatchImport.Rejected).reason
                .startsWith("theme_mismatch"),
        )
    }

    @Test
    fun validatePatchImport_acceptsOwnExport() {
        val text = SkinOverrides.buildPatchExport(
            themeId = "amoled",
            themeName = "暗夜",
            appVersion = "0.0.1",
            patch = buildJsonObject { put("colors", obj("a" to "#FF000000")) },
        )
        val result = SkinOverrides.validatePatchImport(text, "amoled")
        assertTrue(result is SkinOverrides.PatchImport.Ok)
    }

    @Test
    fun validatePatchImport_rejectsOversize() {
        // 上限 2 MiB：超 1 字节即拒。
        val big = "x".repeat(2 * 1024 * 1024 + 1)
        val result = SkinOverrides.validatePatchImport(big, "amoled")
        assertTrue(result is SkinOverrides.PatchImport.Rejected)
        assertEquals(
            "oversize",
            (result as SkinOverrides.PatchImport.Rejected).reason,
        )
    }
}

/** 测试内复用：JsonObject → 紧凑 JSON 文本（与导出写盘同一编码）。 */
internal object SkinOverridesTestJson {
    private val json = kotlinx.serialization.json.Json { encodeDefaults = false }
    fun encode(obj: JsonObject): String =
        json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), obj)

    fun decode(text: String): JsonObject =
        json.parseToJsonElement(text) as JsonObject
}
