// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预览画全守门（皮肤第一批 C 组，取代 M-R11 局限口径）：主题编辑器
 * 预览须画逐键贴图与背景图（与真机同一装载链），头注不得再声称
 * 不画贴图/背景图，绘制代码须真接装载结果。
 */
class EditorPreviewLimitationDocTest {

    @Test fun preview_drawsFaceImagesAndBackground() {
        val source = mainSource("skin/editor/ThemeEditorPreview.kt")
        assertFalse("预览不应再声称不画逐键贴图", source.contains("不画逐键贴图"))
        assertFalse("预览不应再声称不画背景图", source.contains("不画背景图"))
        assertTrue("预览须装载逐键贴图", source.contains("rememberPreviewKeyImages"))
        assertTrue("预览须装载背景图", source.contains("rememberPreviewBackground"))
        assertTrue("预览须绘制背景图", source.contains("drawPreviewBackground"))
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
