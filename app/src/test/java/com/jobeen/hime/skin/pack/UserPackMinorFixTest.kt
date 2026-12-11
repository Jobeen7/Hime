// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.pack

import com.jobeen.hime.skin.store.SkinCatalog
import com.jobeen.hime.testsupport.tempDir
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 用户包小修：同 id 并入替换不累积；包文件不可读与缺失分开记因。 */
class UserPackMinorFixTest {

    private fun pack(id: String, name: String) = ThemePack(
        skinId = id,
        assetPath = "skins/$id/theme-pack.json",
        name = name,
        isDark = false,
        version = "2.1",
        colors = emptyMap(),
        backgroundImage = null,
    )

    @Test fun mergeUserPack_sameIdReplaces() {
        val merged = ThemePackStore.mergeUserPack(
            listOf(pack("user:a", "旧"), pack("user:b", "乙")),
            pack("user:a", "新"),
        )
        assertEquals(2, merged.size)
        assertEquals("新", merged.first { it.skinId == "user:a" }.name)
        val appended = ThemePackStore.mergeUserPack(merged, pack("user:c", "丙"))
        assertEquals(3, appended.size)
    }

    @Test fun loadAll_unreadablePackFile_reasonIsUnreadableNotMissing() {
        val root = tempDir()
        try {
            SkinCatalog.upsert(
                root,
                SkinCatalog.Entry(
                    id = "user:broken",
                    name = "坏包",
                    source = UserThemePack.SOURCE,
                    hash = "h",
                    styleSource = UserThemePack.PACK_FILE_NAME,
                ),
            )
            SkinCatalog.upsert(
                root,
                SkinCatalog.Entry(
                    id = "user:gone",
                    name = "缺包",
                    source = UserThemePack.SOURCE,
                    hash = "h",
                    styleSource = UserThemePack.PACK_FILE_NAME,
                ),
            )
            // 包文件位置是目录：存在但不可读。
            UserThemePack.packFile(root, "user:broken").mkdirs()
            val (_, failures) = UserThemePack.loadAllWithFailures(root)
            assertEquals(
                "file_unreadable",
                failures.first { it.skinId == "user:broken" }.reason,
            )
            assertEquals(
                "file_missing",
                failures.first { it.skinId == "user:gone" }.reason,
            )
            assertTrue(File(root, SkinCatalog.FILE_NAME).isFile)
        } finally {
            root.deleteRecursively()
        }
    }
}
