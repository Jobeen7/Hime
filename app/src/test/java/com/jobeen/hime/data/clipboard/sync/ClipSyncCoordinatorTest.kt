// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.data.database.ClipboardRecord
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * G5-P3-4：本地映射按 `localUri` 实测大小填 `sizeBytes`，推送侧
 * 体积判定与远端条目同一口径；读不到／非文件时为 0（沿用“未声明
 * 跳过体积判定”口径）。
 */
class ClipSyncCoordinatorTest {

    private fun runWithTempDir(block: (File) -> Unit) {
        val root = Files.createTempDirectory("clipsync-coordinator-").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun record(kind: String, uri: String, text: String = "x.png") =
        ClipboardRecord(text = text, timestamp = 0L, kind = kind, localUri = uri)

    @Test
    fun toSyncItem_fileRecord_fillsSizeBytesFromLocalFile() {
        runWithTempDir { root ->
            val file = File(root, "a.png").apply { writeBytes(ByteArray(5) { it.toByte() }) }
            val item = with(ClipSyncCoordinator) { record("FILE", file.absolutePath).toSyncItem() }
            assertEquals(5L, item.sizeBytes)
        }
    }

    @Test
    fun toSyncItem_imageRecord_fillsSizeBytesFromLocalFile() {
        runWithTempDir { root ->
            val file = File(root, "b.png").apply { writeBytes(ByteArray(1024)) }
            val item = with(ClipSyncCoordinator) { record("IMAGE", file.absolutePath).toSyncItem() }
            assertEquals(1024L, item.sizeBytes)
        }
    }

    @Test
    fun toSyncItem_missingFile_sizeBytesZero() {
        val item = with(ClipSyncCoordinator) {
            record("FILE", "/nonexistent-dir/missing.png").toSyncItem()
        }
        assertEquals(0L, item.sizeBytes)
    }

    @Test
    fun toSyncItem_contentUri_sizeBytesZero() {
        val item = with(ClipSyncCoordinator) {
            record("FILE", "content://com.example.provider/files/a.png").toSyncItem()
        }
        assertEquals(0L, item.sizeBytes)
    }

    @Test
    fun toSyncItem_textRecord_sizeBytesZero() {
        // 文本／链接的体积由过滤器按 text 算，sizeBytes 恒为 0。
        val item = with(ClipSyncCoordinator) {
            ClipboardRecord(text = "hello", timestamp = 0L, kind = "TEXT").toSyncItem()
        }
        assertEquals(0L, item.sizeBytes)
    }
}
