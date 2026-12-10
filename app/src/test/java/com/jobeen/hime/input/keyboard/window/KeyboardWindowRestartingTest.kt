// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-A2 回归（#330 第三断点）：restarting=true 时首帧风景背景仍须解码。
 * #330 在 refreshColorsIfChanged() 内加了首帧放行门控
 * （有效背景资产非空但从未应用过 → 放行一次、发出解码请求），
 * 但 KeyboardWindow.onStartInputView 在 restarting=true 时整段跳过
 * 该调用，门控永不求值——进程重建后首次上屏的风景图仍不生效。
 * 首帧放行是安全的：applyWindowBackground 在请求解码前已同步记下
 * windowBackgroundAsset，重复调用直接 no-op，不会重复排队解码。
 *
 * 主机单测无法实例化窗口与服务（无 Robolectric），故用源码扫描
 * 口径（沿 BuiltinThemeScreenStringsTest 既有做法）钉死接线。
 */
class KeyboardWindowRestartingTest {

    @Test fun restartingStillRefreshesColorsOnFirstFrame() {
        val body = onStartInputViewBody()
        assertTrue(
            "onStartInputView 未调 refreshColorsIfChanged()（M-A2）",
            body.contains("view.refreshColorsIfChanged()"),
        )
        assertFalse(
            "onStartInputView 仍以 restarting 守门 refreshColorsIfChanged()：" +
                "restarting=true 时 #330 首帧放行门控永不求值，风景图不解码",
            body.contains("if (!restarting)"),
        )
    }

    private fun onStartInputViewBody(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val file = File(
                dir,
                "src/main/java/com/jobeen/hime/input/keyboard/window/KeyboardWindow.kt",
            )
            if (file.isFile) {
                val source = file.readText()
                val start = source.indexOf("fun onStartInputView(")
                assertTrue("onStartInputView not found", start >= 0)
                val end = source.indexOf("\n    fun onFinishInputView", start)
                assertTrue("onStartInputView body end not found", end > start)
                return source.substring(start, end)
            }
            dir = dir.parentFile
        }
        throw IllegalStateException("KeyboardWindow.kt not found")
    }
}
