// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.pack

import com.jobeen.hime.skin.store.SkinCatalog
import com.jobeen.hime.testsupport.tempDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I3 守门：损坏的用户新建主题包（C5）不得只跳过——`loadAllWithFailures`
 * 须把失败带出来（skinId + 原因 + 登记名），供 `ThemePackStore.load()`
 * 并进 `LoadReport.failures`（与内置包同一展示行：计数 + 名称）与
 * `DiagLog`。`loadAll` 仍只返回可解析的包（既有调用方不受影响）。
 */
class UserThemePackLoadFailuresTest {

    private fun registerUserPack(root: java.io.File, skinId: String, name: String) {
        SkinCatalog.upsert(
            root,
            SkinCatalog.Entry(
                id = skinId,
                name = name,
                source = UserThemePack.SOURCE,
                hash = "00",
                styleSource = UserThemePack.PACK_FILE_NAME,
            ),
        )
    }

    @Test fun corruptPack_reportedAsFailure_notSilentlySkipped() {
        val root = tempDir()
        try {
            registerUserPack(root, "user:broken-one", "坏掉的主题")
            UserThemePack.packFile(root, "user:broken-one").apply {
                parentFile.mkdirs()
                writeText("{ not json !!")
            }
            val (packs, failures) = UserThemePack.loadAllWithFailures(root)
            assertTrue(packs.isEmpty())
            assertEquals(1, failures.size)
            assertEquals("user:broken-one", failures[0].skinId)
            assertTrue(failures[0].reason.isNotEmpty())
            assertEquals("坏掉的主题", failures[0].displayName)
            assertEquals("skins/user:broken-one/theme-pack.json", failures[0].assetPath)
            // 兼容口：loadAll 仍只返回可解析的包。
            assertTrue(UserThemePack.loadAll(root).isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun missingFile_reportedAsFailure() {
        val root = tempDir()
        try {
            registerUserPack(root, "user:ghost-one", "丢文件的主题")
            val (packs, failures) = UserThemePack.loadAllWithFailures(root)
            assertTrue(packs.isEmpty())
            assertEquals(1, failures.size)
            assertEquals("user:ghost-one", failures[0].skinId)
            assertEquals("file_missing", failures[0].reason)
            assertEquals("丢文件的主题", failures[0].displayName)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun goodPack_notInFailures() {
        val root = tempDir()
        try {
            val colors = LinkedHashMap<String, Int>()
            for (role in ThemePackParser.REQUIRED_COLOR_ROLES) colors[role] = 0xFF112233.toInt()
            val pack = ThemePack(
                skinId = "user:good-one",
                assetPath = "skins/user:good-one/theme-pack.json",
                name = "好的主题",
                isDark = false,
                version = "2.1",
                colors = colors,
                backgroundImage = null,
            )
            assertTrue(UserThemePack.savePack(root, pack))
            val (packs, failures) = UserThemePack.loadAllWithFailures(root)
            assertEquals(1, packs.size)
            assertTrue(failures.isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }
}
