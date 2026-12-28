// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主页「我的键盘」卡太阳/月亮守门（2026-12-21 Lee 定）：只更新
 * 预览键盘本地状态 previewIsDark（切换预览区皮肤 light/dark），
 * 禁止修改全局 App 主题色或颜色模式设置；预览调色板随本地
 * 状态重算。装饰性假控件与写全局模式都是本测试要拦的回归。
 */
class HomeDarkToggleWiringTest {

    private fun mainScreenSource(): String {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val current = dir ?: return@repeat
            val f = File(
                current,
                "app/src/main/java/com/jobeen/hime/ui/screen/MainScreen.kt",
            )
            if (f.isFile) return f.readText()
            dir = current.parentFile
        }
        error("找不到 MainScreen.kt（user.dir=${System.getProperty("user.dir")}）")
    }

    @Test
    fun homeDarkToggle_onlyPreviewLocalStateAndRecomputesPalette() {
        val src = mainScreenSource()
        assertTrue(
            "主页太阳/月亮禁止写全局颜色模式",
            "SkinLibraryPrefs.setColorMode" !in src,
        )
        assertTrue(
            "太阳/月亮应只改本地 previewIsDark",
            "previewState.select(dark = false)" in src &&
                "previewState.select(dark = true)" in src,
        )
        assertTrue(
            "键盘预览调色板须随本地深浅重算",
            "remember(previewIsDark)" in src &&
                "KeyboardColors.resolve(context, previewIsDark)" in src,
        )
    }
}
