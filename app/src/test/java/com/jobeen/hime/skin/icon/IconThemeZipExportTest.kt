// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import com.jobeen.hime.base.util.JsonUtil
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图标主题导出 ZIP：包内一份主题 JSON（与落盘同一序列化），
 * 读回与原主题等值；空值条目不进包。
 */
class IconThemeZipExportTest {

    private fun entries(zip: ByteArray): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(zip)).use { input ->
            var entry = input.nextEntry
            while (entry != null) {
                out[entry.name] = input.readBytes().toString(Charsets.UTF_8)
                entry = input.nextEntry
            }
        }
        return out
    }

    @Test
    fun export_singleJsonEntryRoundTrips() {
        val theme = HimeIconTheme(
            name = "我的图标",
            icons = mapOf(
                "toolbar.undo" to "<svg/>",
                "keys.space" to "data:image/png;base64,AAAA",
                "toolbar.redo" to "",
            ),
            disabledCategories = setOf(HimeIconTheme.CATEGORY_LETTERS),
        )
        val zip = IconThemeZipExport.export(theme)
        val entries = entries(zip)
        assertEquals(1, entries.size)
        val (entryName, json) = entries.entries.single()
        assertTrue(entryName.endsWith(".json"))
        val back = JsonUtil.lenient.decodeFromString<HimeIconTheme>(json)
        assertEquals(theme.normalized(), back)
    }

    @Test
    fun fileName_safeAndZipSuffixed() {
        assertEquals("my-theme.zip", IconThemeZipExport.fileName("My Theme"))
        assertTrue(IconThemeZipExport.fileName("我的图标").endsWith(".zip"))
        assertTrue('/' !in IconThemeZipExport.fileName("../../etc"))
    }
}
