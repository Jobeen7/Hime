// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R11 守门：主题编辑器预览只画颜色面 + 文字，不画逐键贴图／背景图，
 * 但头注称“与真机共用同一份键绘制代码”，易误导为预览即真机。
 * 修法（文档明确口径，不补渲染——贴图／背景图渲染须异步解码进
 * Compose Canvas，属功能级工作）：头注写明预览局限——不画逐键贴图
 * （normalImage／pressedImage／连通贴图）与背景图，只画颜色键面。
 */
class EditorPreviewLimitationDocTest {

    @Test fun previewHeader_statesImageLimitation() {
        val source = mainSource("skin/editor/ThemeEditorPreview.kt")
        assertTrue("预览头注应写明不画逐键贴图", source.contains("不画逐键贴图") || source.contains("不画贴图"))
        assertTrue("预览头注应写明不画背景图", source.contains("不画背景图"))
        assertTrue("预览头注应写明只画颜色键面", source.contains("颜色键面"))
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
