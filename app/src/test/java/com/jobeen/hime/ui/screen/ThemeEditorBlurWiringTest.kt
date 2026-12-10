// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-U7 接线守门：主题编辑器须有模糊／亮度两个滑杆（模糊 0–25dp、
 * 亮度 0–2），复用共享版 `ScreenComponent.SliderRow`（N1 口径，
 * 不开第三处实现），写进同一覆盖层。
 */
class ThemeEditorBlurWiringTest {

    @Test fun keyboardTab_hasBlurAndBrightnessSliders() {
        val source = mainSource("ui/screen/ThemeEditorScreen.kt")
        assertTrue(source.contains("ScreenComponent.SliderRow"))
        assertTrue(source.contains("theme_editor_slider_blur"))
        assertTrue(source.contains("theme_editor_slider_brightness"))
        assertTrue(source.contains("backgroundBlurRadius"))
        assertTrue(source.contains("backgroundBrightness"))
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
