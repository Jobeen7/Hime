// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.ai

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * §3.2-2 AI 覆盖层存储单测（TDD RED 先行）：
 * 独立文件 skins/<themeId>/overrides/<themeId>.ai.json 的读写/清除/分层。
 * 用临时目录真写盘；不碰手动覆盖层文件。
 */
class AiThemeOverlayTest {

    private fun tmpRoot(): File = Files.createTempDirectory("ai-overlay-test").toFile()

    private fun patch(vararg colors: Pair<String, String>): JsonObject =
        buildJsonObject {
            put("colors", buildJsonObject {
                for ((k, v) in colors) put(k, v)
            })
        }

    @Test
    fun filePath_isSeparateAiFile() {
        val root = tmpRoot()
        val f = AiThemeOverlay.fileOf(root, "amoled", "amoled")
        assertEquals(
            File(File(File(File(root, "skins"), "amoled"), "overrides"), "amoled.ai.json").path,
            f.path,
        )
    }

    @Test
    fun writeRead_roundTrip() {
        val root = tmpRoot()
        assertTrue(AiThemeOverlay.write(root, "amoled", "amoled", patch("panel" to "#FF001133")))
        val read = AiThemeOverlay.read(root, "amoled", "amoled")
        assertNotNull(read)
        val colors = read!!["colors"] as JsonObject
        assertEquals("#FF001133", (colors["panel"] as JsonPrimitive).content)
        assertTrue(AiThemeOverlay.isActive(root, "amoled", "amoled"))
    }

    @Test
    fun read_missingReturnsNull() {
        assertNull(AiThemeOverlay.read(tmpRoot(), "amoled", "amoled"))
        assertFalse(AiThemeOverlay.isActive(tmpRoot(), "amoled", "amoled"))
    }

    @Test
    fun read_corruptJsonReturnsNull() {
        val root = tmpRoot()
        val f = AiThemeOverlay.fileOf(root, "amoled", "amoled")
        f.parentFile.mkdirs()
        f.writeText("{not json")
        assertNull(AiThemeOverlay.read(root, "amoled", "amoled"))
    }

    @Test
    fun readRaw_roundTripForUndo() {
        val root = tmpRoot()
        val text = "{\"colors\":{\"panel\":\"#FF001133\"}}"
        assertTrue(AiThemeOverlay.writeRaw(root, "amoled", "amoled", text))
        assertEquals(text, AiThemeOverlay.readRaw(root, "amoled", "amoled"))
    }

    @Test
    fun clear_deletesAndMissingIsOk() {
        val root = tmpRoot()
        assertTrue(AiThemeOverlay.clear(root, "amoled", "amoled"))
        AiThemeOverlay.write(root, "amoled", "amoled", patch("panel" to "#FF001133"))
        assertTrue(AiThemeOverlay.isActive(root, "amoled", "amoled"))
        assertTrue(AiThemeOverlay.clear(root, "amoled", "amoled"))
        assertFalse(AiThemeOverlay.isActive(root, "amoled", "amoled"))
    }

    @Test
    fun stampOf_changesAfterWrite() {
        val root = tmpRoot()
        assertEquals(0L, AiThemeOverlay.stampOf(root, "amoled", "amoled"))
        AiThemeOverlay.write(root, "amoled", "amoled", patch("panel" to "#FF001133"))
        assertTrue(AiThemeOverlay.stampOf(root, "amoled", "amoled") > 0L)
    }

    @Test
    fun layered_aiWinsOverManualManualKeysKept() {
        val manual = patch("panel" to "#FF111111", "key" to "#FF222222")
        val ai = patch("panel" to "#FF001133")
        val merged = AiThemeOverlay.layered(manual, ai)
        assertNotNull(merged)
        val colors = merged!!["colors"] as JsonObject
        assertEquals("#FF001133", (colors["panel"] as JsonPrimitive).content)
        assertEquals("#FF222222", (colors["key"] as JsonPrimitive).content)
    }

    @Test
    fun layered_nullSides() {
        assertNull(AiThemeOverlay.layered(null, null))
        val ai = patch("panel" to "#FF001133")
        assertEquals(ai, AiThemeOverlay.layered(null, ai))
        assertEquals(ai, AiThemeOverlay.layered(ai, null))
    }

    @Test
    fun applyUndoClear_roundTrip() {
        val root = tmpRoot()
        val first = patch("panel" to "#FF001133")
        val applied = AiThemeApplier.apply(root, "amoled", "amoled", first)
        assertTrue(applied.ok)
        assertNull(applied.previousRaw)
        assertTrue(AiThemeOverlay.isActive(root, "amoled", "amoled"))
        // 二次应用同键累积：旧键保留，新键加上。
        val second = patch("key" to "#FF222222")
        val applied2 = AiThemeApplier.apply(root, "amoled", "amoled", second)
        assertTrue(applied2.ok)
        assertNotNull(applied2.previousRaw)
        val colors = AiThemeOverlay.read(root, "amoled", "amoled")!!["colors"] as JsonObject
        assertEquals("#FF001133", (colors["panel"] as JsonPrimitive).content)
        assertEquals("#FF222222", (colors["key"] as JsonPrimitive).content)
        // 一级撤销：回到二次应用前的原文。
        assertTrue(AiThemeApplier.undo(root, "amoled", "amoled", applied2.previousRaw))
        val afterUndo = AiThemeOverlay.read(root, "amoled", "amoled")!!["colors"] as JsonObject
        assertEquals("#FF001133", (afterUndo["panel"] as JsonPrimitive).content)
        assertNull(afterUndo["key"])
        // 撤销到无原文 = 删文件，外观回手动层。
        assertTrue(AiThemeApplier.undo(root, "amoled", "amoled", null))
        assertFalse(AiThemeOverlay.isActive(root, "amoled", "amoled"))
        // 清除：无文件也成功。
        assertTrue(AiThemeApplier.clear(root, "amoled", "amoled"))
    }
}
