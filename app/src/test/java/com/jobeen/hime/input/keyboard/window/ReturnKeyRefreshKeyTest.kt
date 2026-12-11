// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-H5 守门（虎鹅对照 M-5）：回车图标换框时强制刷新。
 * 证据复核：报告称“去重三元组（动作／空／组字）不含多行与不要换行标志”，
 * 但基底 `KeyboardStateManager.updateReturnKeyIfNeeded` 的去重键早已是
 * 五元组（`ReturnKeyRefreshKey`：动作／空／组字／单行多行／不要换行标志，
 * `returnKeyNeedsRefresh` 任一变化即刷新），且切键盘时重置去重缓存并立即
 * 重发——同动作单行↔多行换框已会刷新，缺陷本身不存在，不改代码。
 * 唯一残留是 `BaseKeyboard.updateEditorInfo` 里一句过期注释仍称“三元组
 * 不含多行标志、显示可能滞后一次”，与实现矛盾，改文档以合实现（M-F6 同口径）。
 */
class ReturnKeyRefreshKeyTest {

    private fun key(
        action: Int = 0,
        empty: Boolean = false,
        composing: Boolean = false,
        isMultiLine: Boolean = false,
        noEnterAction: Boolean = false,
    ) = ReturnKeyRefreshKey(action, empty, composing, isMultiLine, noEnterAction)

    @Test fun multiLineFlipOnly_refreshes() {
        assertTrue(returnKeyNeedsRefresh(key(), key(isMultiLine = true)))
    }

    @Test fun noEnterActionFlipOnly_refreshes() {
        assertTrue(returnKeyNeedsRefresh(key(), key(noEnterAction = true)))
    }

    @Test fun identicalKey_doesNotRefresh() {
        assertFalse(returnKeyNeedsRefresh(key(), key()))
    }

    @Test fun noPreviousKey_refreshes() {
        assertTrue(returnKeyNeedsRefresh(null, key()))
    }

    @Test fun updateEditorInfoDoc_matchesFiveFieldDedup() {
        val source = mainSource("input/keyboard/impl/BaseKeyboard.kt")
        val section = source.substringAfter("override fun updateEditorInfo")
        assertFalse(section.contains("去重三元组"))
        assertFalse(section.contains("不含多行与不要换行标志"))
        assertFalse(section.contains("滞后一次输入变化"))
        assertTrue(section.contains("五元组"))
    }

    private fun mainSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/$relative")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found: $relative")
    }
}
