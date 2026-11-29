// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 剪贴板唯一写入方契约（代码侧收口）：
 * 唯一真源为 Room ClipboardManager（ClipboardView 经 getEntriesOrNull 读取、
 * PanelActionListener 点选经 CommitAction 上屏）；ClipboardReal 文件队列
 * 标废弃且零生产引用，不得双写。端到端仍待真机回归，本测试不声称已验。
 */
class ClipboardRoomSoleWriterTest {

    @Test
    fun clipboardReal_deprecated_blocksNewWriters() {
        val ann = ClipboardReal::class.java.getAnnotation(Deprecated::class.java)
            ?: ClipboardReal::class.java.getAnnotation(kotlin.Deprecated::class.java)
        assertNotNull(
            "ClipboardReal must stay @Deprecated: sole writer is Room ClipboardManager, file queue must not be revived as a second writer",
            ann,
        )
    }

    @Test
    fun roomEntry_supersetOfFileQueue() {
        // Room 条目含置顶/收藏/分组/云标记，文件队列 Timed 只有 id/text/atMs，
        // 并存必分叉（上限与字段模型不一致），故不得双写。
        val fields = com.jobeen.hime.data.manager.ClipboardManager.Entry::class.java.declaredFields
            .map { it.name }.toSet()
        assertTrue(fields.containsAll(setOf("text", "pinned", "isFavorite", "groupId", "cloud")))
        val timedFields = ClipboardReal.Timed::class.java.declaredFields.map { it.name }.toSet()
        assertTrue(!timedFields.contains("pinned"))
        assertTrue(!timedFields.contains("groupId"))
    }
}
