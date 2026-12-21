// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图标主题解析与按需取图单测（F09b）：解析用随包发行的 5 套真实文件
 *（`src/test/resources/bundled-icon-themes/`，与 assets 内文件同字节）。
 */
class IconThemeParserTest {

    private fun resourceBytes(name: String): ByteArray {
        val stream = IconThemeParserTest::class.java
            .getResourceAsStream("/bundled-icon-themes/$name")
        assertNotNull("missing test resource: $name", stream)
        return stream!!.readBytes()
    }

    private val allFiles = listOf(
        "wuti.json" to "icon:wuti",
        "sise.json" to "icon:sise",
        "changri-jiangjin.json" to "icon:changri-jiangjin",
        "pulan.json" to "icon:pulan",
        "shuicai.json" to "icon:shuicai",
    )

    @Test fun allFiveIconThemesParse() {
        val packs = allFiles.map { (file, id) ->
            val result = IconThemeParser.parse(
                resourceBytes(file), id, "skin/bundled/icon_themes/$file",
            )
            assertTrue("expected Ok for $file, got $result", result is IconThemeResult.Ok)
            (result as IconThemeResult.Ok).pack
        }
        assertEquals(5, packs.size)
        assertEquals(
            listOf("无题", "四色", "长日将烬", "普蓝", "水彩"),
            packs.map { it.name },
        )
        assertEquals(listOf(5, 40, 39, 70, 125), packs.map { it.iconCount })
        // 键名分四族 keys./toolbar./system./text_editor.；普蓝/水彩有作者，其余作者为空。
        val sise = packs.first { it.iconThemeId == "icon:sise" }
        // 键名分四族：keys./toolbar./system./text_editor.（不是全 keys.）。
        assertTrue(
            sise.iconKeys.all {
                it.startsWith("keys.") || it.startsWith("toolbar.") ||
                    it.startsWith("system.") || it.startsWith("text_editor.")
            },
        )
        assertTrue(sise.iconKeys.contains("keys.return.previous"))
        val pulan = packs.first { it.iconThemeId == "icon:pulan" }
        assertTrue(pulan.author.isNotBlank())
        assertTrue(packs.first { it.iconThemeId == "icon:wuti" }.author.isEmpty())
    }

    @Test fun corruptIconThemeFailsHonestly() {
        val notJson = IconThemeParser.parse(
            "nope".toByteArray(), "icon:x", "skin/bundled/icon_themes/x.json",
        )
        assertTrue(notJson is IconThemeResult.Failed)
        assertEquals("not_json", (notJson as IconThemeResult.Failed).reason)

        val emptyIcons = IconThemeParser.parse(
            """{"name": "X", "version": 1, "icons": {}}""".toByteArray(),
            "icon:x", "skin/bundled/icon_themes/x.json",
        )
        assertTrue(emptyIcons is IconThemeResult.Failed)
        assertEquals("empty_icons", (emptyIcons as IconThemeResult.Failed).reason)

        // E1 FMT-m28：缺失 version 取 1（与模型默认值一致），不再 Failed。
        val missingVersion = IconThemeParser.parse(
            """{"name": "X", "icons": {"keys.a": "<svg/>"}}""".toByteArray(),
            "icon:x", "skin/bundled/icon_themes/x.json",
        )
        assertTrue(missingVersion is IconThemeResult.Ok)
        assertEquals(1, (missingVersion as IconThemeResult.Ok).pack.version)
        // 在位但非整数仍 Failed（畸形值，不是缺失）。
        val badVersion = IconThemeParser.parse(
            """{"name": "X", "version": "one", "icons": {"keys.a": "<svg/>"}}""".toByteArray(),
            "icon:x", "skin/bundled/icon_themes/x.json",
        )
        assertTrue(badVersion is IconThemeResult.Failed)
        assertEquals("bad_version", (badVersion as IconThemeResult.Failed).reason)

        val tooLarge = IconThemeParser.parse(
            ByteArray(IconThemeParser.MAX_ICON_THEME_BYTES + 1),
            "icon:x", "skin/bundled/icon_themes/x.json",
        )
        assertTrue(tooLarge is IconThemeResult.Failed)
        assertEquals("too_large", (tooLarge as IconThemeResult.Failed).reason)
    }

    @Test fun svgForReturnsSvgOnlyForKnownKeys() {
        IconThemeRegistry.clearCache()
        val bytes = resourceBytes("wuti.json")
        val hash = "test-hash-wuti"
        // 无题只有 5 个键（system./toolbar. 族，无 keys. 族）；值是带 <?xml 头的
        // SVG 原文，Store 原样返回、不做规范化。
        val svg = IconThemeRegistry.svgFor("icon:wuti", hash, bytes, "toolbar.cursor_move")
        assertNotNull(svg)
        assertTrue(svg!!.contains("<svg"))
        // 缺失键返回 null（调用方保留默认图标，不冒充）。
        assertNull(IconThemeRegistry.svgFor("icon:wuti", hash, bytes, "keys.nope"))
        // 同主题同哈希走缓存；换哈希重解析（同一主题文件更新后不命中旧缓存）。
        val again = IconThemeRegistry.svgFor("icon:wuti", hash, bytes, "toolbar.cursor_move")
        assertEquals(svg, again)
        IconThemeRegistry.clearCache()
    }

    @Test fun svgForRespectsDisabledCategories() {
        // 对端口径：分类禁用时该类槽位回退默认图标（取图返回 null），
        // 其余分类照常取图；键面与工具栏同口径。
        IconThemeRegistry.clearCache()
        val bytes = """{"name":"t","version":1,"disabled_categories":["letters","toolbar"],
            "icons":{"keys.letter.a":"<svg/>","keys.space":"<svg/>","toolbar.theme":"<svg/>"}}"""
            .toByteArray(Charsets.UTF_8)
        assertNull(IconThemeRegistry.svgFor("icon:t", "h1", bytes, "keys.letter.a"))
        assertNull(IconThemeRegistry.svgFor("icon:t", "h1", bytes, "toolbar.theme"))
        assertNotNull(IconThemeRegistry.svgFor("icon:t", "h1", bytes, "keys.space"))
        IconThemeRegistry.clearCache()
    }

    @Test fun parseIconsRejectsBadBytes() {
        assertNull(IconThemeRegistry.parseIcons("not json".toByteArray()))
        assertNull(IconThemeRegistry.parseIcons("""{"name": "X"}""".toByteArray()))
    }

    @Test fun seedBundledRoundTripIsIdempotent() {
        // G2-D10：pack 版登记对象改名 IconThemeRegistry 后，登记＋读回仍在；
        // 本测试同时是改名的回归守门（改名前引用旧名即编译失败）。
        val dir = java.nio.file.Files.createTempDirectory("icon-theme-registry-test").toFile()
        try {
            val pack = IconThemePack(
                iconThemeId = "icon:wuti",
                assetPath = "skin/bundled/icon_themes/wuti.json",
                name = "无题",
                author = "Hime",
                version = 1,
                iconKeys = setOf("toolbar.cursor_move"),
            )
            val seed = IconThemeRegistry.IconThemeSeed(pack, "hash-wuti")
            val first = IconThemeRegistry.seedBundled(dir, listOf(seed))
            assertEquals(1, first.upserted)
            assertEquals(0, first.removed)
            assertTrue(first.saved)
            val loaded = IconThemeRegistry.load(dir)
            assertEquals(1, loaded.size)
            assertEquals("icon:wuti", loaded.single().iconThemeId)
            assertEquals("hash-wuti", loaded.single().sourceHash)
            // 同哈希再登记：零 upsert（幂等）。
            val second = IconThemeRegistry.seedBundled(dir, listOf(seed))
            assertEquals(0, second.upserted)
            assertEquals(1, IconThemeRegistry.load(dir).size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun previewSvgUsesThumbnailThenRepresentativeIcon() {
        // 有 thumbnail_svg：预览取它（随包 5 套均有）。
        val pulan = IconThemeParser.parse(
            resourceBytes("pulan.json"), "icon:pulan",
            "skin/bundled/icon_themes/pulan.json",
        )
        assertTrue(pulan is IconThemeResult.Ok)
        val preview = (pulan as IconThemeResult.Ok).pack.previewSvg
        assertNotNull(preview)
        assertTrue(preview!!.contains("<svg"))
        // 无 thumbnail_svg：回落代表槽位图标，不留空预览。
        val noThumb = IconThemeParser.parse(
            """{"name": "X", "icons": {"keys.letter.a": "<svg>a</svg>", "keys.emoji": "<svg>e</svg>"}}"""
                .toByteArray(),
            "icon:x", "skin/bundled/icon_themes/x.json",
        )
        assertTrue(noThumb is IconThemeResult.Ok)
        assertEquals("<svg>e</svg>", (noThumb as IconThemeResult.Ok).pack.previewSvg)
    }
}
