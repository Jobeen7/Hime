// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 剪贴板唯一写入方契约（代码侧收口）：
 * 唯一真源为 Room ClipboardManager（ClipboardView 经 getEntriesOrNull 读取、
 * PanelActionListener 点选经 CommitAction 上屏）。历史文件队列已删，不得双写。
 * 端到端仍待真机回归，本测试不声称已验。
 */
class ClipboardRoomSoleWriterTest {

    @Test
    fun roomEntry_hasFullFieldSet() {
        // Room 条目含置顶/收藏/分组/云标记等完整字段，是唯一真源的字段依据。
        val fields = com.jobeen.hime.data.manager.ClipboardManager.Entry::class.java.declaredFields
            .map { it.name }.toSet()
        assertTrue(fields.containsAll(setOf("text", "pinned", "isFavorite", "groupId", "cloud")))
    }
}
