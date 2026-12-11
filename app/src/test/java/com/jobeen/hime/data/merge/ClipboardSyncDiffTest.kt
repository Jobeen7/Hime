// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 同步 diff：本地/远端 id 口径不同时，同文本不得每轮判新增重插。 */
class ClipboardSyncDiffTest {

    @Test
    fun diff_sameTextDifferentId_notAddedAgain() {
        val local = listOf(ClipboardSync.Entry("c42", "hello", 100))
        val remote = listOf(ClipboardSync.Entry("habc123", "hello", 0))
        val diff = ClipboardSync.diff(local, remote)
        assertTrue(diff.add.isEmpty())
        assertEquals(listOf("hello"), diff.keep.map { it.text })
    }

    @Test
    fun diff_newTextDifferentId_added() {
        val local = listOf(ClipboardSync.Entry("c42", "hello", 100))
        val remote = listOf(ClipboardSync.Entry("hdef456", "world", 0))
        val diff = ClipboardSync.diff(local, remote)
        assertEquals(listOf("world"), diff.add.map { it.text })
    }

    @Test
    fun diff_sameTextNewerRemoteVersion_notReadded() {
        // 文本内容相同即无新内容：版本更高也不重插刷新顺序。
        val local = listOf(ClipboardSync.Entry("c42", "hello", 100))
        val remote = listOf(ClipboardSync.Entry("habc123", "hello", 200))
        assertTrue(ClipboardSync.diff(local, remote).add.isEmpty())
    }

    @Test
    fun diff_remoteDuplicateText_addedOnce() {
        val remote = listOf(
            ClipboardSync.Entry("h1", "hello", 0),
            ClipboardSync.Entry("h2", "hello", 0),
        )
        val diff = ClipboardSync.diff(emptyList(), remote)
        assertEquals(1, diff.add.size)
    }
}
