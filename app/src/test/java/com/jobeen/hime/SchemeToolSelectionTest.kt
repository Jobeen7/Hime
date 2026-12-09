// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.DiffStatus
import com.jobeen.hime.data.scheme.Placement
import com.jobeen.hime.data.scheme.SchemeDiffItem
import com.jobeen.hime.data.scheme.SchemeEntry
import com.jobeen.hime.data.scheme.SchemeSelection
import com.jobeen.hime.data.scheme.SyncMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 挑取：树构建、默认勾选（增量只勾新增/修改，全新全勾）、A/B 放置、重名冲突。 */
class SchemeToolSelectionTest {

    private fun diff(path: String, status: DiffStatus) =
        SchemeDiffItem(path, status, 10, 10)

    @Test
    fun buildTree_groupsByDirectory() {
        val tree = SchemeSelection.buildTree(
            listOf(
                SchemeEntry("a.yaml", 1, "s1"),
                SchemeEntry("lua/x.lua", 2, "s2"),
                SchemeEntry("lua/y.lua", 3, "s3"),
            ),
        )
        assertTrue(tree.isDir)
        val lua = tree.children.single { it.name == "lua" }
        assertTrue(lua.isDir)
        assertEquals(listOf("x.lua", "y.lua"), lua.children.map { it.name })
        assertEquals(5L, lua.size)
    }

    @Test
    fun defaultSelection_incrementalOnlyAddedAndModified() {
        val items = listOf(
            diff("new.yaml", DiffStatus.ADDED),
            diff("chg.yaml", DiffStatus.MODIFIED),
            diff("same.yaml", DiffStatus.UNCHANGED),
            diff("mine.yaml", DiffStatus.LOCAL_ONLY),
        )
        assertEquals(
            setOf("new.yaml", "chg.yaml"),
            SchemeSelection.defaultSelection(items, SyncMode.INCREMENTAL),
        )
    }

    @Test
    fun defaultSelection_overwriteSelectsAllRemote() {
        val items = listOf(
            diff("new.yaml", DiffStatus.ADDED),
            diff("same.yaml", DiffStatus.UNCHANGED),
            diff("mine.yaml", DiffStatus.LOCAL_ONLY),
        )
        assertEquals(
            setOf("new.yaml", "same.yaml"),
            SchemeSelection.defaultSelection(items, SyncMode.OVERWRITE),
        )
    }

    @Test
    fun mapPaths_repoPathKeepsRelativePath() {
        val mapped = SchemeSelection.mapPaths(
            setOf("lua/x.lua", "a.yaml"),
            Placement.REPO_PATH,
        )
        assertEquals(mapOf("lua/x.lua" to "lua/x.lua", "a.yaml" to "a.yaml"), mapped)
    }

    @Test
    fun mapPaths_flatStripsDirectories() {
        val mapped = SchemeSelection.mapPaths(
            setOf("lua/x.lua", "deep/a.yaml"),
            Placement.FLAT,
        )
        assertEquals(mapOf("lua/x.lua" to "x.lua", "deep/a.yaml" to "a.yaml"), mapped)
    }

    @Test
    fun resolveFlatConflicts_renameAddsIndex() {
        val (mapped, skipped) = SchemeSelection.resolveFlatConflicts(
            mapOf("lua/x.lua" to "x.lua", "a.yaml" to "a.yaml"),
            existing = setOf("x.lua"),
            rename = true,
        )
        assertEquals("x (1).lua", mapped.getValue("lua/x.lua"))
        assertEquals("a.yaml", mapped.getValue("a.yaml"))
        assertTrue(skipped.isEmpty())
    }

    @Test
    fun resolveFlatConflicts_skipDropsConflicting() {
        val (mapped, skipped) = SchemeSelection.resolveFlatConflicts(
            mapOf("lua/x.lua" to "x.lua"),
            existing = setOf("x.lua"),
            rename = false,
        )
        assertTrue(mapped.isEmpty())
        assertEquals(listOf("lua/x.lua"), skipped)
    }

    @Test
    fun renameWithIndex_bumpsExistingIndex() {
        assertEquals("a (1).yaml", SchemeSelection.renameWithIndex("a.yaml", setOf("a.yaml")))
        assertEquals(
            "a (2).yaml",
            SchemeSelection.renameWithIndex("a.yaml", setOf("a.yaml", "a (1).yaml")),
        )
        assertEquals("x (1).lua", SchemeSelection.renameWithIndex("x.lua", setOf("x.lua")))
    }
}
