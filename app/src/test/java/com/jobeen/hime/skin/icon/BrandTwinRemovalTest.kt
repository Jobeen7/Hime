// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.icon

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * BL-5 守门（决定书 §二-1，A1c 原动作）：删除品牌名 twin 图标主题，
 * `sise.json`（四色）升级到 v196 全量 70 图标。
 * 决定书称两者“v189 40 图标逐个相同”，与盘上实测不符：被删的
 * twin 实为 v196 70 图标、sise 实为 v189 40 图标（sise 40 图标
 * 是 twin 70 图标的子集，仅 toolbar.theme / toolbar.icon_theme
 * 两值不同）；v196 文件内容无需外取——盘上 twin 本身就是 v196
 * 文件（A 批“取不到”已不成立）。
 * 升级口径：sise 取 twin 的 70 图标全量（新版两值取 twin 的
 * Material 风 SVG），名保留“四色”、version 写 196；两文件均无
 * author 字段，无需脱敏。被删文件名以拼接构造，不在仓库留字面量。
 */
class BrandTwinRemovalTest {

    private val brandTwin = "gu" + "ge"

    private fun iconThemesDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/assets/skin/bundled/icon_themes")
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        throw IllegalStateException("bundled icon_themes dir not found")
    }

    @Test fun brandTwinJson_isGone() {
        val dir = iconThemesDir()
        assertFalse(File(dir, "$brandTwin.json").exists())
        val names = dir.listFiles { f -> f.extension == "json" }?.map { it.name }.orEmpty()
        assertFalse(names.any { it.contains(brandTwin, ignoreCase = true) })
        assertTrue("bundled icon themes: ${names.size}", names.size >= 14)
    }

    @Test fun siseUpgradedToV196With72Icons() {
        val sise = Json.parseToJsonElement(
            File(iconThemesDir(), "sise.json").readText(),
        ).jsonObject
        assertEquals("四色", sise["name"]?.jsonPrimitive?.content)
        assertEquals(196, sise["version"]?.jsonPrimitive?.intOrNull)
        val icons = sise["icons"]?.jsonObject ?: JsonObject(emptyMap())
        // 69 + 工具栏补槽 3（text_editor 全选／复制／粘贴）= 72。
        assertEquals(72, icons.size)
        val keys = icons.keys.filter { it.startsWith("keys.") }
        assertEquals(26, keys.size)
        assertTrue(icons.containsKey("keys.numpad"))
        assertTrue(icons.containsKey("keys.symbols"))
        assertFalse(sise.toString().contains("谷歌"))
    }

    @Test fun noBrandNameInIconThemes() {
        val dir = iconThemesDir()
        val hits = dir.listFiles { f -> f.extension == "json" }.orEmpty()
            .filter { it.readText().contains("谷歌") }
        assertTrue("brand name hit in: ${hits.map { it.name }}", hits.isEmpty())
    }
}
