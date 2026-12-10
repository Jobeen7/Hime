// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.icon

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I4 守门（损坏图标主题列表）：`IconThemeStore.list` 不得把损坏文件
 * 静默丢掉——须有 `listWithCorrupt` 返回（可用主题，损坏文件名），
 * 列表页对损坏文件显示“已损坏，可删除”行（可删）；`list` 仍只返回
 * 可用主题（既有调用方不受影响）。
 * （IconThemeStore 需 Context，JVM 单测跑不了文件列表；守门为接线扫描，
 * 与本批其它 UI 接线测试同口径。）
 */
class IconThemeCorruptListWiringTest {

    @Test fun listWithCorrupt_returnsThemesAndCorruptNames() {
        val source = mainSource("skin/icon/IconThemeStore.kt")
        assertTrue(source.contains("fun listWithCorrupt("))
        assertTrue(source.contains("fun list(context: Context): List<HimeIconTheme>"))
    }

    @Test fun editorScreen_showsCorruptRowsWithDelete() {
        val source = mainSource("ui/screen/IconThemeEditorScreen.kt")
        assertTrue("列表页应读 listWithCorrupt", source.contains("listWithCorrupt("))
        assertTrue("损坏行应有“已损坏”副标题", source.contains("icon_theme_corrupt_row"))
        assertTrue("损坏行应可删除", source.contains("pendingDeleteCorrupt"))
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
