// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.backup.BackupManager
import com.jobeen.hime.data.backup.RestoreJournal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking

/**
 * 磁盘回滚覆盖判定（D-S2）：快照里缺段、且 journal 显示该段已被
 * 失败还原写过的，列入 uncovered。纯函数，可主机单测。
 * Room 两库与 prefs 在快照里恒有，永不缺段——判定只看输入统计、
 * 皮肤（F14）与用户词库（B6 a）三个条件段。
 */
class BackupRollbackCoverageTest {

    private fun uncovered(
        completed: Set<String>,
        inputStats: Boolean = true,
        themes: Boolean = true,
        userDb: Boolean = true,
    ): List<String> = BackupManager.uncoveredSectionsForRollback(
        completedSections = completed,
        snapshotHasInputStats = inputStats,
        snapshotHasThemes = themes,
        snapshotHasUserDb = userDb,
    )

    @Test
    fun nothingCompleted_uncoveredEmpty() {
        assertTrue(uncovered(emptySet()).isEmpty())
        assertTrue(
            uncovered(emptySet(), inputStats = false)
                .isEmpty(),
        )
    }

    @Test
    fun allCompletedAndAllInSnapshot_uncoveredEmpty() {
        val all = setOf(
            RestoreJournal.SECTION_CLIPBOARD,
            RestoreJournal.SECTION_APPDB,
            RestoreJournal.SECTION_PREFS,
            RestoreJournal.SECTION_INPUT_STATS,
        )
        assertTrue(uncovered(all).isEmpty())
    }

    @Test
    fun completedInputStatsButSnapshotLacksIt_uncovered() {
        val result = uncovered(
            setOf(RestoreJournal.SECTION_INPUT_STATS),
            inputStats = false,
        )
        assertEquals(listOf(RestoreJournal.SECTION_INPUT_STATS), result)
    }

    @Test
    fun missingSnapshotSectionButNotCompleted_notUncovered() {
        // 快照里没有、失败还原也没写过：什么都没丢，不列入。
        val result = uncovered(
            setOf(RestoreJournal.SECTION_CLIPBOARD),
            inputStats = false,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun multipleUncovered_allListed() {
        val result = uncovered(
            setOf(
                RestoreJournal.SECTION_INPUT_STATS,
            ),
            inputStats = false,
        )
        assertEquals(
            listOf(
                RestoreJournal.SECTION_INPUT_STATS,
            ),
            result,
        )
    }

    @Test
    fun completedThemesButSnapshotLacksIt_uncovered() {
        // F14：旧快照无皮肤段、失败还原写过皮肤段 → 回滚不回来，列入。
        val result = uncovered(
            setOf(RestoreJournal.SECTION_THEMES),
            themes = false,
        )
        assertEquals(listOf(RestoreJournal.SECTION_THEMES), result)
    }

    @Test
    fun completedThemesAndSnapshotHasIt_covered() {
        val result = uncovered(
            setOf(RestoreJournal.SECTION_THEMES),
            themes = true,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun completedUserDbButSnapshotLacksIt_uncovered() {
        // B6(a)：旧快照无词库段、失败还原写过词库段 → 合并导入的词条
        // 回滚不回来，列入。
        val result = uncovered(
            setOf(RestoreJournal.SECTION_USERDB),
            userDb = false,
        )
        assertEquals(listOf(RestoreJournal.SECTION_USERDB), result)
    }

    @Test
    fun completedUserDbAndSnapshotHasIt_covered() {
        val result = uncovered(
            setOf(RestoreJournal.SECTION_USERDB),
            userDb = true,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun bothConditionalSectionsMissing_bothListed() {
        val result = uncovered(
            setOf(
                RestoreJournal.SECTION_INPUT_STATS,
                RestoreJournal.SECTION_THEMES,
            ),
            inputStats = false,
            themes = false,
        )
        assertEquals(
            listOf(
                RestoreJournal.SECTION_INPUT_STATS,
                RestoreJournal.SECTION_THEMES,
            ),
            result,
        )
    }

    @Test
    fun inProgressThemesButSnapshotLacksIt_uncovered() {
        // 半写段（已开始未完成）与完成段同等算已触碰。
        val result = BackupManager.uncoveredSectionsForRollback(
            completedSections = emptySet(),
            snapshotHasInputStats = true,
            snapshotHasThemes = false,
            snapshotHasUserDb = true,
            inProgressSections = setOf(RestoreJournal.SECTION_THEMES),
        )
        assertEquals(listOf(RestoreJournal.SECTION_THEMES), result)
    }

    @Test
    fun partialThemesSnapshot_touched_uncovered() {
        val result = BackupManager.uncoveredSectionsForRollback(
            completedSections = setOf(RestoreJournal.SECTION_THEMES),
            snapshotHasInputStats = true,
            snapshotHasThemes = true,
            snapshotHasUserDb = true,
            snapshotThemesComplete = false,
        )
        assertEquals(listOf(RestoreJournal.SECTION_THEMES), result)
    }

    @Test
    fun partialUserDbSnapshot_touched_uncovered() {
        val result = BackupManager.uncoveredSectionsForRollback(
            completedSections = emptySet(),
            snapshotHasInputStats = true,
            snapshotHasThemes = true,
            snapshotHasUserDb = true,
            inProgressSections = setOf(RestoreJournal.SECTION_USERDB),
            snapshotUserDbComplete = false,
        )
        assertEquals(listOf(RestoreJournal.SECTION_USERDB), result)
    }

    @Test
    fun partialSnapshot_untouched_notUncovered() {
        val result = BackupManager.uncoveredSectionsForRollback(
            completedSections = setOf(RestoreJournal.SECTION_CLIPBOARD),
            snapshotHasInputStats = true,
            snapshotHasThemes = true,
            snapshotHasUserDb = true,
            snapshotThemesComplete = false,
            snapshotUserDbComplete = false,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun journalMarkStartedThenDone_movesSection() {
        val entry = RestoreJournal.Entry(
            token = "t",
            phase = RestoreJournal.Phase.REPLACING,
            startedAt = 0,
            backupFingerprint = "",
            snapshotFile = "restore-snapshot-t.json",
            completedSections = emptySet(),
        )
        val started = entry.markSectionStarted(RestoreJournal.SECTION_THEMES)
        assertEquals(setOf(RestoreJournal.SECTION_THEMES), started.inProgressSections)
        assertTrue(started.completedSections.isEmpty())
        val done = started.markSectionDone(RestoreJournal.SECTION_THEMES)
        assertTrue(done.inProgressSections.isEmpty())
        assertEquals(setOf(RestoreJournal.SECTION_THEMES), done.completedSections)
    }

    @Test
    fun runRestoreSection_startBeforeBlock_doneAfter() = runBlocking {
        val events = mutableListOf<String>()
        BackupManager.runRestoreSection(
            RestoreJournal.SECTION_THEMES,
            onSectionStart = { events += "start:$it" },
            onSectionDone = { events += "done:$it" },
        ) {
            events += "write"
        }
        assertEquals(
            listOf("start:themes", "write", "done:themes"),
            events,
        )
    }

    @Test
    fun runRestoreSection_blockFails_doneNotCalled() = runBlocking {
        val events = mutableListOf<String>()
        val failed = runCatching {
            BackupManager.runRestoreSection(
                RestoreJournal.SECTION_THEMES,
                onSectionStart = { events += "start:$it" },
                onSectionDone = { events += "done:$it" },
            ) {
                events += "write"
                throw IllegalStateException("boom")
            }
        }.isFailure
        assertTrue(failed)
        // 开始标记已记、完成未记：半写段留在 inProgress。
        assertEquals(listOf("start:themes", "write"), events)
    }

    @Test
    fun runRestoreSection_startFails_blockNotRun() = runBlocking {
        var wrote = false
        val failed = runCatching {
            BackupManager.runRestoreSection(
                RestoreJournal.SECTION_THEMES,
                onSectionStart = { throw IllegalStateException("journal") },
                onSectionDone = { },
            ) {
                wrote = true
            }
        }.isFailure
        assertTrue(failed)
        assertTrue(!wrote)
    }
}
