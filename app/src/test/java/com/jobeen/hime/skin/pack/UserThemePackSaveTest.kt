// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.skin.store.SkinCatalog
import com.jobeen.hime.testsupport.tempDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * M-A7 存储收敛：新主题（随机 C4 与新建 C5）统一走 ThemePack 追加路径
 * （包文件 + SkinCatalog.upsert + ThemePackStore.addUserPack），
 * ThemeStore 固定槽不再是新主题写入口。
 * 本文件覆盖磁盘漏斗：UserThemePack.savePack / delete 与
 * SkinCatalog.remove，以及随机包 id 不再复用内置保留前缀 `pack:`。
 */
class UserThemePackSaveTest {

    private fun samplePack(skinId: String, name: String = "新建主题"): ThemePack {
        val colors = LinkedHashMap<String, Int>()
        for (role in ThemePackParser.REQUIRED_COLOR_ROLES) colors[role] = 0xFF112233.toInt()
        return ThemePack(
            skinId = skinId,
            assetPath = "skins/$skinId/theme-pack.json",
            name = name,
            isDark = false,
            version = "2.1",
            colors = colors,
            backgroundImage = null,
        )
    }

    @Test fun savePack_writesFileAndRegistersEntry() {
        val root = tempDir()
        try {
            val pack = samplePack("user:new-theme")
            assertTrue(UserThemePack.savePack(root, pack))
            assertTrue(UserThemePack.packFile(root, "user:new-theme").isFile)
            val entry = SkinCatalog.get(root, "user:new-theme")
            assertNotNull(entry)
            assertEquals(UserThemePack.SOURCE, entry!!.source)
            assertEquals("新建主题", entry.name)
            val loaded = UserThemePack.loadAll(root)
            assertEquals(1, loaded.size)
            assertEquals("user:new-theme", loaded[0].skinId)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun savePack_sameIdOverwritesWithoutDuplicatingEntry() {
        val root = tempDir()
        try {
            val first = samplePack("user:new-theme")
            assertTrue(UserThemePack.savePack(root, first))
            val second = first.copy(colors = first.colors + ("keyBackgroundColor" to 0xFF445566.toInt()))
            assertTrue(UserThemePack.savePack(root, second))
            assertEquals(1, SkinCatalog.load(root).entries.count { it.id == "user:new-theme" })
            val loaded = UserThemePack.loadAll(root)
            assertEquals(1, loaded.size)
            assertEquals(0xFF445566.toInt(), loaded[0].color("keyBackgroundColor"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun delete_removesFileAndEntry() {
        val root = tempDir()
        try {
            val pack = samplePack("user:new-theme")
            assertTrue(UserThemePack.savePack(root, pack))
            assertTrue(UserThemePack.delete(root, "user:new-theme"))
            assertFalse(UserThemePack.packFile(root, "user:new-theme").exists())
            assertNull(SkinCatalog.get(root, "user:new-theme"))
            assertTrue(UserThemePack.loadAll(root).isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun delete_refusesNonUserEntries() {
        val root = tempDir()
        try {
            // 内置包条目（来源 bundled-theme-pack）不可经用户删除漏斗删掉。
            val entry = SkinCatalog.Entry(
                id = "pack:minimal-light",
                name = "minimal-light",
                source = "bundled-theme-pack",
                hash = "abc",
                styleSource = "theme-pack.json",
            )
            assertTrue(SkinCatalog.upsert(root, entry))
            assertFalse(UserThemePack.delete(root, "pack:minimal-light"))
            assertNotNull(SkinCatalog.get(root, "pack:minimal-light"))
            assertFalse(UserThemePack.delete(root, "user:missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun catalogRemove_dropsEntryOnly() {
        val root = tempDir()
        try {
            val entry = SkinCatalog.Entry(
                id = "user:new-theme", name = "新建主题",
                source = UserThemePack.SOURCE, hash = "abc",
            )
            assertTrue(SkinCatalog.upsert(root, entry))
            assertTrue(SkinCatalog.remove(root, "user:new-theme"))
            assertNull(SkinCatalog.get(root, "user:new-theme"))
            assertFalse(SkinCatalog.remove(root, "user:new-theme"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun randomPackId_usesUserPrefixAndIsUniquePerContent() {
        val a = generateRandomThemePack(Random(1), false)
        val b = generateRandomThemePack(Random(2), false)
        assertTrue(a.skinId, a.skinId.startsWith("user:random-"))
        assertTrue(b.skinId, b.skinId.startsWith("user:random-"))
        assertNotEquals(a.skinId, b.skinId)
        // 同种子同深浅 → 同一包内容 → 同一 id（可复现、可断言）。
        val a2 = generateRandomThemePack(Random(1), false)
        assertEquals(a.skinId, a2.skinId)
        assertNotEquals("pack:random-theme", a.skinId)
    }
}
