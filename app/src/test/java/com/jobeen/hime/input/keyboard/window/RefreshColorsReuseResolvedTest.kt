// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P-03 守门（性能组）：主题切换时配色解析做两遍。
 * 现状：`refreshColorsIfChanged()` 先调 `ensureLoaded()` + `resolve()` 作比较，
 * 命中变化后调 `refreshColors()`，其内再次调 `ensureLoaded()` + `resolve()`——
 * 单次主题变化 = 2 次解析。修法：门控算出的 resolved 配色作为参数传进
 * `refreshColors(resolved)`，全量路径不再重算；force 路（显示设置变更）
 * 仍走全量重建（无参调用时现算）。
 */
class RefreshColorsReuseResolvedTest {

    @Test fun gatePassesResolvedIntoFullRefresh() {
        val source = mainSource("input/keyboard/window/KeyboardWindowView.kt")
        assertTrue(source.contains("fun refreshColors(resolved:"))
        assertTrue(source.contains("refreshColors(resolved)"))
        val full = source.substringAfter("fun refreshColors(resolved:")
        val body = full.substringBefore("\n    /**")
        assertTrue(body.contains("resolved ?:"))
        assertTrue(body.contains("cachedColors = "))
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
