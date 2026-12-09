// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeHistoryRecord
import com.jobeen.hime.data.scheme.SchemeHistoryStore
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 同步历史 .hime-history.json：追加、最新在前、30 条上限丢最旧、损坏按空处理。 */
class SchemeToolHistoryTest {

    private fun record(time: Long) = SchemeHistoryRecord(
        time = time,
        host = "github",
        repo = "owner/repo",
        branch = "main",
        root = "",
        tag = null,
        asset = null,
        commit = "c$time",
        mode = "INCREMENTAL",
        disposition = "DIRECT",
        written = 1,
        added = 1,
        modified = 0,
        deleted = 0,
        bytes = 10,
        failures = emptyList(),
        backupName = null,
    )

    @Test
    fun appendRead_newestFirst() {
        val dir = Files.createTempDirectory("history-ok").toFile()
        try {
            SchemeHistoryStore.append(dir, record(1000))
            SchemeHistoryStore.append(dir, record(2000))
            val list = SchemeHistoryStore.read(dir)
            assertEquals(listOf(2000L, 1000L), list.map { it.time })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun append_maxThirtyDropsOldest() {
        val dir = Files.createTempDirectory("history-cap").toFile()
        try {
            repeat(31) { SchemeHistoryStore.append(dir, record(1000L + it)) }
            val list = SchemeHistoryStore.read(dir)
            assertEquals(SchemeHistoryStore.MAX_RECORDS, list.size)
            assertEquals(1030L, list.first().time)
            assertEquals(1001L, list.last().time)
            assertTrue(list.none { it.time == 1000L })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun read_missingOrCorrupt_empty() {
        val dir = Files.createTempDirectory("history-bad").toFile()
        try {
            assertTrue(SchemeHistoryStore.read(dir).isEmpty())
            File(dir, SchemeHistoryStore.FILE_NAME).writeText("[broken")
            assertTrue(SchemeHistoryStore.read(dir).isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
