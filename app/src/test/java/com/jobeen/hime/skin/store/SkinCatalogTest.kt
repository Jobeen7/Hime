// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.skin.pack.ThemePack
import com.jobeen.hime.testsupport.tempDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 皮肤登记表单测（F09b，F10 登记表口径）：登记表读写与内置包登记的幂等/更新/stale清理。
 * 全部用临时目录，不碰 Context、不碰磁盘真实库目录。
 */
class SkinCatalogTest {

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
        assertTrue(SkinCatalog.load(dir).entries.isEmpty())
        val entries = listOf(
            SkinCatalog.Entry(
                id = "pack:example-light",
                name = "Example Light",
                source = SkinCatalog.BUNDLED_SOURCE,
                hash = "a".repeat(64),
                styleSource = "skin/bundled/themes/example-light.json",
            ),
        )
        assertTrue(SkinCatalog.save(dir, SkinCatalog.Catalog(entries)))
        assertEquals(entries, SkinCatalog.load(dir).entries)
    }

    // E1：F-24 —— 外部写盘（同长、同 mtime）后 invalidate 使下次 load
    // 重读；不失效时 stat 未变仍返回缓存（同秒同长 stale 的复现）。
    @Test fun externalWriteSameStatInvalidated() {
        val dir = tempDir()
        val entries = listOf(
            SkinCatalog.Entry(
                id = "pack:example-light",
                name = "Example Light",
                source = SkinCatalog.BUNDLED_SOURCE,
                hash = "a".repeat(64),
                styleSource = "skin/bundled/themes/example-light.json",
            ),
        )
        assertTrue(SkinCatalog.save(dir, SkinCatalog.Catalog(entries)))
        assertEquals("Example Light", SkinCatalog.load(dir).entries.single().name)
        // 外部写盘：同长内容（"Example Light"→"Example Night"，同为 13 字）
        // + 恢复同一 mtime，模拟备份还原的同秒同长写盘。
        val file = SkinCatalog.file(dir)
        val mtime = file.lastModified()
        val text = file.readText(Charsets.UTF_8)
        assertTrue(text.contains("Example Light"))
        val rewritten = text.replace("Example Light", "Example Night")
        assertEquals(text.length, rewritten.length)
        file.writeText(rewritten, Charsets.UTF_8)
        file.setLastModified(mtime)
        assertEquals(mtime to file.length(), mtime to file.length())
        // 未失效：stat 未变，仍读缓存（stale，复现 F-24）。
        assertEquals("Example Light", SkinCatalog.load(dir).entries.single().name)
        // 失效后重读新内容。
        SkinCatalog.invalidate(dir)
        assertEquals("Example Night", SkinCatalog.load(dir).entries.single().name)
    }

    @Test fun corruptCatalogLoadsAsEmpty() {
        val dir = tempDir()
        SkinCatalog.file(dir).apply {
            parentFile?.mkdirs()
            writeText("{ this is not json")
        }
        assertTrue(SkinCatalog.load(dir).entries.isEmpty())
        // 损坏登记表不阻塞后续写入（重建）。
        assertTrue(SkinCatalog.save(dir, SkinCatalog.Catalog(emptyList())))
        assertTrue(SkinCatalog.load(dir).entries.isEmpty())
    }

    @Test fun seedBundledIsIdempotentAndUpdatesOnHashChange() {
        val dir = tempDir()
        val pack = samplePack("pack:example-light", "Example Light", false)
        val seed = SkinCatalog.ThemePackSeed(pack, "h1")
        val first = SkinCatalog.seedBundled(dir, listOf(seed))
        assertEquals(1, first.upserted)
        assertEquals(0, first.removed)
        assertTrue(first.saved)
        assertEquals(1, SkinCatalog.load(dir).entries.size)

        // 同哈希再登记：零 upsert（幂等）。
        val second = SkinCatalog.seedBundled(dir, listOf(seed))
        assertEquals(0, second.upserted)
        assertEquals(1, SkinCatalog.load(dir).entries.size)

        // 哈希变化：更新一条（同 id，不新增）。
        val third = SkinCatalog.seedBundled(
            dir, listOf(SkinCatalog.ThemePackSeed(pack, "h2")),
        )
        assertEquals(1, third.upserted)
        assertEquals(1, SkinCatalog.load(dir).entries.size)
        assertEquals("h2", SkinCatalog.load(dir).entries.single().hash)
    }

    @Test fun seedBundledRemovesStaleBundledOnly() {
        val dir = tempDir()
        val bundled = samplePack("pack:old", "Old", false)
        SkinCatalog.seedBundled(dir, listOf(SkinCatalog.ThemePackSeed(bundled, "h1")))
        // 手工加一条非内置来源条目（模拟未来用户导入皮肤）：清理不得动它。
        val userEntry = SkinCatalog.Entry(
            id = "user:custom",
            name = "Custom",
            source = "user-import",
            hash = "u".repeat(64),
        )
        val catalog = SkinCatalog.load(dir)
        assertTrue(SkinCatalog.save(dir, SkinCatalog.Catalog(catalog.entries + userEntry)))
        // 清单变空：内置 stale 删 1 条，用户条目保留。
        val result = SkinCatalog.seedBundled(dir, emptyList())
        assertEquals(1, result.removed)
        assertEquals(listOf("user:custom"), SkinCatalog.load(dir).entries.map { it.id })
    }

    @Test fun clearActivatedClearsOnlyActiveFlag() {
        val dir = tempDir()
        val active = SkinCatalog.Entry(
            id = "user:skin-a",
            name = "Skin A",
            source = "user-import",
            hash = "a".repeat(64),
            activated = true,
            hasLayout = true,
        )
        val inactive = SkinCatalog.Entry(
            id = "user:skin-b",
            name = "Skin B",
            source = "user-import",
            hash = "b".repeat(64),
            activated = false,
            hasLayout = true,
        )
        assertTrue(SkinCatalog.save(dir, SkinCatalog.Catalog(listOf(active, inactive))))
        assertTrue(SkinCatalog.clearActivated(dir))
        val after = SkinCatalog.load(dir).entries
        assertEquals(listOf("user:skin-a", "user:skin-b"), after.map { it.id })
        assertEquals(listOf(false, false), after.map { it.activated })
        // 其余字段与顺序原样保留。
        assertEquals(active.copy(activated = false), after[0])
        assertEquals(inactive, after[1])
        assertNull(SkinCatalog.active(dir))
    }

    @Test fun clearActivatedNoopWhenNoneActive() {
        val dir = tempDir()
        val entry = SkinCatalog.Entry(
            id = "user:skin-a",
            name = "Skin A",
            source = "user-import",
            hash = "a".repeat(64),
        )
        assertTrue(SkinCatalog.save(dir, SkinCatalog.Catalog(listOf(entry))))
        assertTrue(SkinCatalog.clearActivated(dir))
        assertEquals(listOf(entry), SkinCatalog.load(dir).entries)
        // 空表同样是无操作成功。
        assertTrue(SkinCatalog.clearActivated(tempDir()))
    }

    @Test fun digestUtilSha256HexIsStable() {
        val hash = DigestUtil.sha256Hex("abc".toByteArray())
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            hash,
        )
    }

    // ---- S12/S14：单一激活 id、内存缓存、激活去重 ----

    private fun entry(id: String, activated: Boolean = false) = SkinCatalog.Entry(
        id = id,
        name = id,
        source = "user-import",
        hash = "h-$id",
        activated = activated,
        hasLayout = true,
    )

    @Test fun activeIdIsSingleAndFlips() {
        val dir = tempDir()
        assertTrue(SkinCatalog.save(dir, SkinCatalog.Catalog(listOf(entry("a"), entry("b")))))
        assertEquals(null, SkinCatalog.activeId(dir))
        assertTrue(SkinCatalog.setActivated(dir, "a"))
        assertEquals("a", SkinCatalog.activeId(dir))
        assertTrue(SkinCatalog.setActivated(dir, "b"))
        assertEquals("b", SkinCatalog.activeId(dir))
        assertEquals("b", SkinCatalog.active(dir)?.id)
        assertEquals(1, SkinCatalog.load(dir).entries.count { it.activated })
    }

    @Test fun setActivatedSkipsRewriteWhenAlreadyActive() {
        val dir = tempDir()
        assertTrue(SkinCatalog.save(dir, SkinCatalog.Catalog(listOf(entry("a", activated = true)))))
        val before = SkinCatalog.file(dir).readText(Charsets.UTF_8)
        assertTrue(SkinCatalog.setActivated(dir, "a"))
        assertEquals(before, SkinCatalog.file(dir).readText(Charsets.UTF_8))
    }

    @Test fun loadSeesExternalFileChange() {
        val dir = tempDir()
        assertTrue(SkinCatalog.save(dir, SkinCatalog.Catalog(listOf(entry("a")))))
        assertEquals(listOf("a"), SkinCatalog.load(dir).entries.map { it.id })
        // 绕过 save() 直接改盘上文件（更长的内容，stat 必然变化）：下次 load 必须看到新表。
        SkinCatalog.file(dir).writeText(
            "{\"entries\":[{\"id\":\"b\",\"name\":\"b\",\"source\":\"user-import\"," +
                "\"hash\":\"h-b\",\"activated\":false,\"hasLayout\":true}]}",
            Charsets.UTF_8,
        )
        assertEquals(listOf("b"), SkinCatalog.load(dir).entries.map { it.id })
    }
}
