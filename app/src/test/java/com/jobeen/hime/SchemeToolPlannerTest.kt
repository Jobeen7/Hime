// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeEntry
import com.jobeen.hime.data.scheme.SchemeSyncPlanner
import com.jobeen.hime.data.scheme.SyncMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 差异规划：全新安装 / 同内容 / 大小变 / sha 变 / 仅本地 / 两种模式写集。 */
class SchemeToolPlannerTest {

    private fun entry(path: String, size: Long = 10, sha: String = "sha-$path") =
        SchemeEntry(path, size, sha)

    @Test
    fun plan_freshInstall_allAdded() {
        val remote = listOf(entry("a.yaml"), entry("b.yaml"))
        val plan = SchemeSyncPlanner.plan(remote, null)
        assertEquals(listOf("a.yaml", "b.yaml"), plan.added.map { it.path })
        assertTrue(plan.modified.isEmpty())
        assertTrue(plan.unchanged.isEmpty())
        assertTrue(plan.removed.isEmpty())
        assertEquals(remote, plan.writesFor(SyncMode.INCREMENTAL))
        assertEquals(remote, plan.writesFor(SyncMode.OVERWRITE))
        assertEquals(20L, plan.writesBytesFor(SyncMode.INCREMENTAL))
    }

    @Test
    fun plan_identical_allUnchangedNothingToWrite() {
        val remote = listOf(entry("a.yaml"), entry("b.yaml"))
        val plan = SchemeSyncPlanner.plan(remote, remote)
        assertEquals(listOf("a.yaml", "b.yaml"), plan.unchanged.map { it.path })
        assertTrue(plan.writesFor(SyncMode.INCREMENTAL).isEmpty())
        assertEquals(remote, plan.writesFor(SyncMode.OVERWRITE))
        assertEquals(0L, plan.writesBytesFor(SyncMode.INCREMENTAL))
        assertEquals(20L, plan.writesBytesFor(SyncMode.OVERWRITE))
    }

    @Test
    fun plan_sizeChange_isModified() {
        val remote = listOf(entry("a.yaml", size = 12))
        val plan = SchemeSyncPlanner.plan(remote, listOf(entry("a.yaml", size = 10)))
        assertEquals(listOf("a.yaml"), plan.modified.map { it.path })
        assertEquals(remote, plan.writesFor(SyncMode.INCREMENTAL))
    }

    @Test
    fun plan_shaChangeSameSize_isModified() {
        val remote = listOf(entry("a.yaml", size = 10, sha = "new"))
        val plan = SchemeSyncPlanner.plan(remote, listOf(entry("a.yaml", size = 10, sha = "old")))
        assertEquals(listOf("a.yaml"), plan.modified.map { it.path })
    }

    @Test
    fun plan_localOnly_countedAsRemovedNeverWritten() {
        val remote = listOf(entry("a.yaml"))
        val plan = SchemeSyncPlanner.plan(remote, listOf(entry("a.yaml"), entry("mine.yaml")))
        assertEquals(listOf("mine.yaml"), plan.removed.map { it.path })
        assertTrue(plan.writesFor(SyncMode.INCREMENTAL).none { it.path == "mine.yaml" })
        assertTrue(plan.writesFor(SyncMode.OVERWRITE).none { it.path == "mine.yaml" })
    }
}
