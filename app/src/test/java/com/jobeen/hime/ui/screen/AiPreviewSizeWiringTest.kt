// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-U3 接线守门：AI 主题助手确认对话框内的键盘预览须有实尺寸——
 * 包固定高 Box + `fillMaxSize()`（与编辑器页同款）。`Canvas` 无内在
 * 尺寸，缺尺寸修饰即量为 0×0，对话框里看不到预览。
 * （Compose 实测尺寸断言须 instrumented 测试，本批以接线扫描守门；
 * 真机验收以 Lee 为准。）
 */
class AiPreviewSizeWiringTest {

    @Test fun dialogPreview_hasFixedHeightBoxAndFillMaxSize() {
        val source = mainSource("ui/screen/AiThemeAssistantScreen.kt")
        val dialog = source.substringAfter("ThemeEditorPreview(")
        // 预览调用须带 fillMaxSize 修饰。
        assertTrue(dialog.substringBefore("\n                    )").contains("modifier = Modifier.fillMaxSize()"))
        // 调用点须在固定高 Box 内（对话框 text 列里）。
        val before = source.substringBefore("ThemeEditorPreview(")
        val boxStart = before.lastIndexOf("Box(")
        assertTrue("预览须包在固定高 Box 内", boxStart >= 0)
        val boxHead = before.substring(boxStart)
        assertTrue(boxHead.contains(".height(240.dp)"))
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
