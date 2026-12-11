// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-U4 接线守门：主题编辑器须有放弃/回基线入口（⋮ 菜单“恢复到打开时状态”，
 * 调现成的 `resetToBaseline()`），返回时有草稿须弹确认（保存／放弃／取消），
 * 不能静默丢草稿。
 * （对话框出现与否的 Compose 断言须 instrumented 测试，本批以接线扫描守门；
 * 真机验收以 Lee 为准。）
 */
class ThemeEditorDiscardWiringTest {

    @Test fun overflowMenu_hasResetToBaseline() {
        val source = mainSource("ui/screen/ThemeEditorScreen.kt")
        assertTrue(source.contains("theme_editor_reset_baseline"))
        assertTrue(source.contains("state.resetToBaseline()"))
    }

    @Test fun backWithDraft_showsConfirmDialog() {
        val source = mainSource("ui/screen/ThemeEditorScreen.kt")
        assertTrue(source.contains("BackHandler"))
        assertTrue(source.contains("showDiscardDialog"))
        assertTrue(source.contains("theme_editor_discard_title"))
        assertTrue(source.contains("theme_editor_discard_message"))
        // 保存／放弃／取消三路齐全。
        assertTrue(source.contains("theme_editor_discard"))
        assertTrue(source.contains("R.string.cancel"))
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
