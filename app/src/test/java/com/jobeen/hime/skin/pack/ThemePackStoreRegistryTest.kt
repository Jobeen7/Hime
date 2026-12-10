// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内置主题包 / 图标主题登记守门测试（BL-3 / BL-4 / BL-5）：
 * 登记表（ThemePackStore.BUNDLED_THEMES / BUNDLED_ICON_THEMES）是
 * 唯一事实源，但与盘上文件脱节时包即死资产——旧测试只断言登记
 * 内部一致性（ThemePackParserTest / IconThemeParserTest 各用写死的
 * 16 / 5 套资源清单），登记漏跟时 CI 全绿、功能已死（案例 27/28：
 * 测试断言内部一致性而非真实世界）。
 *
 * 本文件直接比对真实资产目录（app/src/main/assets/skin/bundled/，
 * 与 RimeKnowledgeAssetsTest 同口径读盘），让登记漏跟、解析失败、
 * 作者未脱敏在 PR 的 CI 里直接红，不再等下一轮全仓核查。
 */
class ThemePackStoreRegistryTest {

    @Test fun bundledThemesCoverAllAssetFiles() {
        val dir = bundledDir("themes")
        val onDisk = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.map { it.name }?.toSet().orEmpty()
        val registered = ThemePackStore.BUNDLED_THEMES.map { it.first }.toSet()
        assertEquals(
            "主题登记须覆盖盘上全部文件（登记 $registered，盘上 $onDisk）",
            onDisk,
            registered,
        )
        // 登记在册的每套都须解析成功：只登记、不解析仍是死资产。
        for ((fileName, skinId) in ThemePackStore.BUNDLED_THEMES) {
            val bytes = File(dir, fileName).readBytes()
            val result = ThemePackParser.parse(
                bytes, skinId, "${ThemePackStore.THEME_ASSET_DIR}/$fileName",
            )
            assertTrue("登记主题 $fileName 解析失败：$result", result is ThemePackResult.Ok)
        }
    }

    @Test fun bundledIconThemesCoverAllAssetFilesExceptGuge() {
        // guge.json 除外：删留由研究员另行定夺（BL-5），本批不动 guge；
        // 除 guge 外盘上每套图标主题都须登记，否则 keys.* 接线触达不到。
        val dir = bundledDir("icon_themes")
        val onDisk = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.map { it.name }?.toSet().orEmpty() - "guge.json"
        val registered = ThemePackStore.BUNDLED_ICON_THEMES.map { it.first }.toSet()
        assertEquals(
            "图标主题登记须覆盖盘上全部文件（guge 除外）（登记 $registered，盘上 $onDisk）",
            onDisk,
            registered,
        )
        for ((fileName, iconThemeId) in ThemePackStore.BUNDLED_ICON_THEMES) {
            val bytes = File(dir, fileName).readBytes()
            val result = IconThemeParser.parse(
                bytes, iconThemeId, "${ThemePackStore.ICON_THEME_ASSET_DIR}/$fileName",
            )
            assertTrue("登记图标主题 $fileName 解析失败：$result", result is IconThemeResult.Ok)
        }
    }

    @Test fun bundledIconThemeAuthorsCarryNoPortAttribution() {
        // BL-5 守门：内置图标主题作者栏不得含第三方移植归属
        // （“移植”）；脱敏后作者只剩套装名。
        val dir = bundledDir("icon_themes")
        for ((fileName, iconThemeId) in ThemePackStore.BUNDLED_ICON_THEMES) {
            val bytes = File(dir, fileName).readBytes()
            val result = IconThemeParser.parse(
                bytes, iconThemeId, "${ThemePackStore.ICON_THEME_ASSET_DIR}/$fileName",
            )
            assertTrue("登记图标主题 $fileName 解析失败：$result", result is IconThemeResult.Ok)
            val author = (result as IconThemeResult.Ok).pack.author
            assertTrue(
                "图标主题 $fileName 作者栏含未脱敏的移植归属：$author",
                !author.contains("移植"),
            )
        }
    }

    private fun bundledDir(sub: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "app/src/main/assets/skin/bundled/$sub")
            if (candidate.isDirectory) return candidate
            val alt = File(dir, "src/main/assets/skin/bundled/$sub")
            if (alt.isDirectory) return alt
            dir = dir.parentFile
        }
        throw IllegalStateException("bundled $sub assets dir not found")
    }
}
