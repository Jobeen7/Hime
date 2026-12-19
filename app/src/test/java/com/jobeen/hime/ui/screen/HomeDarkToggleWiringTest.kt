// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主页「我的键盘」卡太阳/月亮深浅切换守门（2026-12-20 Lee 真机报
 * 无效）：两枚图标必须是真控件——点击写皮肤颜色模式落盘
 * （SkinLibraryPrefs.setColorMode，与皮肤页三段选择器同一键），
 * 选中态随当前模式，键盘预览调色板随模式重算。装饰性假控件
 * （无 clickable、太阳恒高亮）即本测试要拦的回归。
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
    fun homeDarkToggle_writesSkinColorModeAndRecomputesPalette() {
        val src = mainScreenSource()
        assertTrue(
            "主页深浅切换必须写 SkinLibraryPrefs.setColorMode 落盘",
            "SkinLibraryPrefs.setColorMode" in src,
        )
        assertTrue(
            "太阳应切 LIGHT、月亮应切 DARK",
            "SkinColorMode.LIGHT" in src && "SkinColorMode.DARK" in src,
        )
        assertTrue(
            "键盘预览调色板须随颜色模式重算（remember(colorMode)）",
            "remember(colorMode)" in src,
        )
    }
}
