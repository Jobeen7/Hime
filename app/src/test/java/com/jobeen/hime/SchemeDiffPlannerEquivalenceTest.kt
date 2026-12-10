// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.DiffStatus
import com.jobeen.hime.data.scheme.SchemeDiff
import com.jobeen.hime.data.scheme.SchemeDiffItem
import com.jobeen.hime.data.scheme.SchemeEntry
import com.jobeen.hime.data.scheme.SchemeSyncPlanner
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 守门测试（D 批 E-NEW-1）：[SchemeSyncPlanner.plan] 与 [SchemeDiff.compute]
 * 共用同一分类器，plan 派生的逐项状态必须与 compute 逐项一致；改一处分类逻辑，
 * 两路同时变，下一轮核查不再重复发现“双份分类”。
 */
class SchemeDiffPlannerEquivalenceTest {

    private fun entry(path: String, size: Long = 10, sha: String = "sha-$path") =
        SchemeEntry(path, size, sha)

    private fun itemsFromPlan(remote: List<SchemeEntry>, local: List<SchemeEntry>?): List<SchemeDiffItem> {
        val plan = SchemeSyncPlanner.plan(remote, local)
        val localByPath = local?.associateBy { it.path } ?: emptyMap()
        val items = mutableListOf<SchemeDiffItem>()
        for (e in plan.added) items += SchemeDiffItem(e.path, DiffStatus.ADDED, e.size, 0)
        for (e in plan.modified) items += SchemeDiffItem(e.path, DiffStatus.MODIFIED, e.size, localByPath.getValue(e.path).size)
        for (e in plan.unchanged) items += SchemeDiffItem(e.path, DiffStatus.UNCHANGED, e.size, localByPath.getValue(e.path).size)
        for (e in plan.removed) items += SchemeDiffItem(e.path, DiffStatus.LOCAL_ONLY, 0, e.size)
        return items.sortedBy { it.path }
    }

    @Test
    fun planDerivedItems_matchCompute_mixed() {
        val remote = listOf(entry("new.yaml"), entry("chg.yaml", sha = "new"), entry("same.yaml"), entry("big.yaml", size = 12))
        val local = listOf(
            entry("chg.yaml", sha = "old"),
            entry("same.yaml"),
            entry("big.yaml", size = 10),
            entry("mine.yaml"),
        )
        assertEquals(SchemeDiff.compute(remote, local), itemsFromPlan(remote, local))
    }

    @Test
    fun planDerivedItems_matchCompute_freshInstall() {
        val remote = listOf(entry("a.yaml"), entry("b.yaml"))
        assertEquals(SchemeDiff.compute(remote, null), itemsFromPlan(remote, null))
    }

    @Test
    fun planDerivedItems_matchCompute_emptyShaSizeOnly() {
        val remote = listOf(entry("a.yaml", size = 10, sha = ""), entry("b.yaml", size = 9, sha = ""))
        val local = listOf(entry("a.yaml", size = 10, sha = "anything"), entry("b.yaml", size = 10, sha = "anything"))
        assertEquals(SchemeDiff.compute(remote, local), itemsFromPlan(remote, local))
    }

    @Test
    fun planDerivedItems_matchCompute_empty() {
        assertEquals(SchemeDiff.compute(emptyList(), emptyList()), itemsFromPlan(emptyList(), emptyList()))
    }
}
