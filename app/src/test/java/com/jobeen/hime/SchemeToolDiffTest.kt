// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.DiffStatus
import com.jobeen.hime.data.scheme.SchemeDiff
import com.jobeen.hime.data.scheme.SchemeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 差异计算：四种状态；sha 为空时只比大小（Release 源）。 */
class SchemeToolDiffTest {

    private fun entry(path: String, size: Long = 10, sha: String = "sha-$path") =
        SchemeEntry(path, size, sha)

    @Test
    fun compute_fourStatuses() {
        val remote = listOf(entry("new.yaml"), entry("chg.yaml"), entry("same.yaml"))
        val local = listOf(entry("chg.yaml", sha = "other"), entry("same.yaml"), entry("mine.yaml"))
        val diff = SchemeDiff.compute(remote, local)
        val byPath = diff.associateBy { it.path }
        assertEquals(DiffStatus.ADDED, byPath.getValue("new.yaml").status)
        assertEquals(DiffStatus.MODIFIED, byPath.getValue("chg.yaml").status)
        assertEquals(DiffStatus.UNCHANGED, byPath.getValue("same.yaml").status)
        assertEquals(DiffStatus.LOCAL_ONLY, byPath.getValue("mine.yaml").status)
    }

    @Test
    fun compute_freshInstall_allAdded() {
        val diff = SchemeDiff.compute(listOf(entry("a.yaml")), null)
        assertEquals(listOf(DiffStatus.ADDED), diff.map { it.status })
    }

    @Test
    fun compute_emptySha_sizeOnlyComparison() {
        // Release 源无 sha：大小相同判未变化，大小不同判有更新。
        val remote = listOf(entry("a.yaml", size = 10, sha = ""), entry("b.yaml", size = 9, sha = ""))
        val local = listOf(entry("a.yaml", size = 10, sha = "anything"), entry("b.yaml", size = 10, sha = "anything"))
        val byPath = SchemeDiff.compute(remote, local).associateBy { it.path }
        assertEquals(DiffStatus.UNCHANGED, byPath.getValue("a.yaml").status)
        assertEquals(DiffStatus.MODIFIED, byPath.getValue("b.yaml").status)
    }

    @Test
    fun compute_emptyInputs_emptyDiff() {
        assertTrue(SchemeDiff.compute(emptyList(), emptyList()).isEmpty())
    }
}
