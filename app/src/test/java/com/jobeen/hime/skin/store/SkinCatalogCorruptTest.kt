// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.store

import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.diag.DiagLogCore
import com.jobeen.hime.testsupport.tempDir
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I5 守门：损坏的 `skins.json` 登记表不得读作空表（皮肤库页变空白、
 * 磁盘皮肤全成孤儿且无日志）。修法（与 ThemeStore.refresh“解析失败
 * 保留上一个可用状态”同口径）：解析失败时记 `DiagLog.e`
 * （`catalog_parse_failed`），并保留上次内存缓存；无缓存时才返回空表。
 * 损坏文件的 stat 被缓存为“已见”，重复 load 不重复记日志、不重解析。
 */
class SkinCatalogCorruptTest {

    private fun readAllLines(dir: File): List<String> =
        dir.listFiles { f -> DiagLogCore.isLogFileName(f.name) }
            ?.sortedBy { it.name }
            ?.flatMap { it.readLines() }
            ?: emptyList()

    private val entry = SkinCatalog.Entry(
        id = "keep-me",
        name = "保留的皮肤",
        source = "BDS",
        hash = "aa",
    )

    @Test fun corruptCatalog_retainsLastGoodCache_andLogs() {
        val root = tempDir()
        val logDir = tempDir()
        val core = DiagLogCore(logDir, debugEnabled = { true })
        DiagLog.setCoreForTest(core)
        try {
            assertTrue(SkinCatalog.save(root, SkinCatalog.Catalog(listOf(entry))))
            assertEquals(listOf("keep-me"), SkinCatalog.load(root).entries.map { it.id })
            // 损坏登记表（长度不同，stat 必变）。
            SkinCatalog.file(root).writeText("{ corrupt !! not json")
            val retained = SkinCatalog.load(root)
            assertEquals("损坏时应保留上次可用登记表", listOf("keep-me"), retained.entries.map { it.id })
            // 重复 load 不重解析、不重复记日志。
            assertEquals(listOf("keep-me"), SkinCatalog.load(root).entries.map { it.id })
            core.flush()
            val lines = readAllLines(logDir)
            assertTrue(
                "损坏时应记 catalog_parse_failed：$lines",
                lines.any { it.contains("catalog_parse_failed") },
            )
            assertEquals(1, lines.count { it.contains("catalog_parse_failed") })
        } finally {
            runCatching { core.close() }
            DiagLog.setCoreForTest(null)
            root.deleteRecursively()
            logDir.deleteRecursively()
        }
    }

    @Test fun corruptCatalog_withoutCache_returnsEmpty_andLogs() {
        val root = tempDir()
        val logDir = tempDir()
        val core = DiagLogCore(logDir, debugEnabled = { true })
        DiagLog.setCoreForTest(core)
        try {
            root.mkdirs()
            SkinCatalog.file(root).writeText("{ corrupt !! not json")
            assertTrue(SkinCatalog.load(root).entries.isEmpty())
            core.flush()
            assertTrue(readAllLines(logDir).any { it.contains("catalog_parse_failed") })
        } finally {
            runCatching { core.close() }
            DiagLog.setCoreForTest(null)
            root.deleteRecursively()
            logDir.deleteRecursively()
        }
    }
}
