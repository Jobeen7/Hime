// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.backup.BackupManager
import com.jobeen.hime.data.database.ClipboardRecord
import org.junit.Assert.assertEquals
import org.junit.Test

/** 备份剪贴板投影往返：F13 四字段不得在备份/还原/回滚中丢失。 */
class BackupClipboardFieldsTest {

    @Test
    fun clipboardFields_roundTripPreservesF13Fields() {
        val record = ClipboardRecord(
            id = 7,
            text = "a.png",
            timestamp = 123,
            pinned = true,
            groupId = 3,
            sortOrder = -123,
            isFavorite = true,
            kind = "IMAGE",
            localUri = "/x/a.png",
            remoteSource = true,
            sourceDevice = "device-a",
        )
        val restored = BackupManager.clipboardRecordFromBackupFields(
            BackupManager.clipboardRecordBackupFields(record),
        )
        assertEquals(record, restored)
    }

    @Test
    fun clipboardFields_legacyMissingF13DefaultsToText() {
        val restored = BackupManager.clipboardRecordFromBackupFields(
            mapOf("id" to 1L, "text" to "hello", "timestamp" to 10L),
        )
        assertEquals("TEXT", restored.kind)
        assertEquals("", restored.localUri)
        assertEquals(false, restored.remoteSource)
        assertEquals("", restored.sourceDevice)
        assertEquals(-10L, restored.sortOrder)
    }

    @Test
    fun normalizeGroupRefs_danglingFallsBackToUngrouped() {
        val records = listOf(
            ClipboardRecord(text = "a", timestamp = 1, groupId = 9),
            ClipboardRecord(text = "b", timestamp = 2, groupId = 3),
            ClipboardRecord(text = "c", timestamp = 3, groupId = 0),
        )
        val normalized = BackupManager.normalizeClipboardGroupRefs(records, setOf(3L))
        assertEquals(listOf(0L, 3L, 0L), normalized.map { it.groupId })
        // 无分组段（旧包）原样保留，合并阶段再重映射。
        assertEquals(records, BackupManager.normalizeClipboardGroupRefs(records, null))
    }
}
