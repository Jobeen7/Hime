// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import com.jobeen.hime.skin.pack.ThemePack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 皮肤登记表单测（F09b）：登记表读写与内置包登记的幂等/更新/stale清理。
 * 全部用临时目录，不碰 Context、不碰磁盘真实库目录。
 */
class SkinCatalogTest {

    private fun tempDir(): File = Files.createTempDirectory("skin-catalog-test").toFile()

    private fun samplePack(skinId: String, name: String, isDark: Boolean): ThemePack =
        ThemePack(
            skinId = skinId,
            assetPath = "skin/bundled/themes/$name.json",
            name = name,
            isDark = isDark,
            version = "2.1",
            colors = mapOf("backgroundColor" to -1),
            backgroundImage = null,
        )

    @Test fun saveLoadRoundTrip() {
        val dir = tempDir()
        assertTrue(SkinCatalog.load(dir).isEmpty())
        val entries = listOf(
            SkinCatalogEntry(
                skinId = "pack:wechat-light",
                name = "WeChat Light",
                source = SkinCatalog.BUNDLED_SOURCE,
                sourceHash = "a".repeat(64),
                assetPath = "skin/bundled/themes/wechat-light.json",
                isDark = false,
                iconThemeId = null,
            ),
        )
        assertTrue(SkinCatalog.save(dir, entries))
        assertEquals(entries, SkinCatalog.load(dir))
    }

    @Test fun corruptCatalogLoadsAsEmpty() {
        val dir = tempDir()
        SkinCatalog.fileFor(dir).apply {
            parentFile?.mkdirs()
            writeText("{ this is not json")
        }
        assertTrue(SkinCatalog.load(dir).isEmpty())
        // 损坏登记表不阻塞后续写入（重建）。
        assertTrue(SkinCatalog.save(dir, emptyList()))
        assertTrue(SkinCatalog.load(dir).isEmpty())
    }

    @Test fun seedBundledIsIdempotentAndUpdatesOnHashChange() {
        val dir = tempDir()
        val pack = samplePack("pack:wechat-light", "WeChat Light", false)
        val seed = SkinCatalog.ThemePackSeed(pack, "h1")
        val first = SkinCatalog.seedBundled(dir, listOf(seed)) { null }
        assertEquals(1, first.upserted)
        assertEquals(0, first.removed)
        assertTrue(first.saved)
        assertEquals(1, SkinCatalog.load(dir).size)

        // 同哈希再登记：零 upsert（幂等）。
        val second = SkinCatalog.seedBundled(dir, listOf(seed)) { null }
        assertEquals(0, second.upserted)
        assertEquals(1, SkinCatalog.load(dir).size)

        // 哈希变化：更新一条（同 id，不新增）。
        val third = SkinCatalog.seedBundled(
            dir, listOf(SkinCatalog.ThemePackSeed(pack, "h2")),
        ) { null }
        assertEquals(1, third.upserted)
        assertEquals(1, SkinCatalog.load(dir).size)
        assertEquals("h2", SkinCatalog.load(dir).single().sourceHash)
    }

    @Test fun seedBundledRemovesStaleBundledOnly() {
        val dir = tempDir()
        val bundled = samplePack("pack:old", "Old", false)
        SkinCatalog.seedBundled(dir, listOf(SkinCatalog.ThemePackSeed(bundled, "h1"))) { null }
        // 手工加一条非内置来源条目（模拟未来用户导入皮肤）：清理不得动它。
        val userEntry = SkinCatalogEntry(
            skinId = "user:custom",
            name = "Custom",
            source = "user-import",
            sourceHash = "u".repeat(64),
            assetPath = "skins/user-custom",
            isDark = false,
        )
        val withUser = SkinCatalog.load(dir) + userEntry
        assertTrue(SkinCatalog.save(dir, withUser))
        // 清单变空：内置 stale 删 1 条，用户条目保留。
        val result = SkinCatalog.seedBundled(dir, emptyList()) { null }
        assertEquals(1, result.removed)
        assertEquals(listOf("user:custom"), SkinCatalog.load(dir).map { it.skinId })
    }

    @Test fun sha256HexIsStable() {
        val hash = SkinCatalog.sha256Hex("abc".toByteArray())
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            hash,
        )
    }
}
