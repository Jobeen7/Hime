// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.engine.rime.data.userdict.WebDavSync
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * P2-5：目录同步默认排除 lua 脚本（与方案更新“lua 不更新”同口径，
 * 与导入侧“含 lua 包先弹来源确认”对齐）——上传收集与下载校验
 * 两侧一律排除，本地已有 lua 文件原样不动。
 */
class SchemeSyncLuaTest {
    private val tempDirs = mutableListOf<File>()

    @After
    fun tearDown() {
        tempDirs.forEach { it.walkBottomUp().forEach { f -> f.delete() } }
        tempDirs.clear()
    }

    private fun createTempDir(): File {
        val dir = Files.createTempDirectory("scheme-sync-lua-test").toFile()
        tempDirs.add(dir)
        return dir
    }

    private fun touch(parent: File, rel: String) {
        val f = File(parent, rel)
        f.parentFile?.mkdirs()
        f.writeText("x")
    }

    @Test
    fun isLuaSchemeRel_matchesLuaDirAndLuaFiles() {
        assertTrue(WebDavSync.isLuaSchemeRel("lua/a.lua"))
        assertTrue(WebDavSync.isLuaSchemeRel("lua/x.yaml"))
        assertTrue(WebDavSync.isLuaSchemeRel("a.lua"))
        assertTrue(WebDavSync.isLuaSchemeRel("sub/lua/b.lua"))
        assertFalse(WebDavSync.isLuaSchemeRel("a.yaml"))
        assertFalse(WebDavSync.isLuaSchemeRel("lualib/x.yaml"))
        assertFalse(WebDavSync.isLuaSchemeRel("a/lua.yaml"))
    }

    @Test
    fun isValidSchemeRel_rejectsLua() {
        assertFalse(WebDavSync.isValidSchemeRel("lua/a.lua"))
        assertFalse(WebDavSync.isValidSchemeRel("lua/x.yaml"))
        assertFalse(WebDavSync.isValidSchemeRel("a.lua"))
        assertTrue(WebDavSync.isValidSchemeRel("a.yaml"))
        assertTrue(WebDavSync.isValidSchemeRel("sub/b.yaml"))
    }

    @Test
    fun collectUploadFiles_excludesLua() {
        val root = createTempDir()
        touch(root, "d1/a.yaml")
        touch(root, "d1/lua/helper.lua")
        touch(root, "d1/lua/keep.yaml")
        touch(root, "d1/x.lua")
        val out = WebDavSync.collectUploadFiles(root).toSet()
        assertEquals(setOf("d1/a.yaml"), out)
    }
}
