// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P-06 守门（性能组）：字体缩放／密度变化不触发重建。
 * 现状：`refreshColorsIfChanged()` 门控只比配色／方向／背景资产，注释原文明说
 * “其他配置变化（字体缩放／区域等）仍走旧口径：配色不变即不重建”——字体缩放
 * 改的是 sp 换算，配色不变 → `refreshColors()` 不跑 → 键文字号 stale，直到
 * 下一次配色变化。修法：门控增加 `fontScale` 与 `densityDpi` 变化比较，变化时
 * 走 `refreshColors()`（其内 `keyboardStateManager.rebuild()` 重新 `switchTo`
 * 建键盘，取当前配置的字号；端到端字号跟随以 Lee 真机验收为准）。
 */
class FontScaleRefreshGateTest {

    @Test fun gateComparesFontScaleAndDensity() {
        val source = mainSource("input/keyboard/window/KeyboardWindowView.kt")
        assertTrue(source.contains("fontScale"))
        assertTrue(source.contains("densityDpi"))
        val gate = source.substringAfter("fun refreshColorsIfChanged()")
        val body = gate.substringBefore("\n    /**")
        assertTrue(body.contains("fontScale"))
        assertTrue(body.contains("densityDpi"))
        // 全量刷新记录新值，否则下次门控仍判变化、每次都重建。
        val full = source.substringAfter("fun refreshColors(resolved:")
        val fullBody = full.substringBefore("\n    /**")
        assertTrue(fullBody.contains("lastFontScale") || fullBody.contains("fontScale"))
        assertTrue(fullBody.contains("lastDensityDpi") || fullBody.contains("densityDpi"))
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
