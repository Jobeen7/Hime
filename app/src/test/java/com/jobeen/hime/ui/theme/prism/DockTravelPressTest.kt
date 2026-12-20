// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.theme.prism

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 底栏切换白块守门（Lee 2026-12-20 录屏帧 f004/f010/f016/f021/
 * f025：切换瞬间胶囊胀大溢出底栏、呈灰白、左上白斑，下一帧
 * 恢复）。根因：无手指按压的旅行（resetTo/animateToValue）调用
 * press()，scale→78/56、pressAlpha→1 使井层淡出只剩折射层。
 * 旅行不得进入 press 态；release 不得等旅行接近目标才收回。
 */
class DockTravelPressTest {
    private fun source(): String {
        val f = File("src/main/java/com/jobeen/hime/ui/theme/prism/PrismDockGlass.kt")
            .takeIf { it.isFile }
            ?: File("app/src/main/java/com/jobeen/hime/ui/theme/prism/PrismDockGlass.kt")
        assertTrue(f.isFile)
        return f.readText()
    }

    @Test
    fun resetToTravelDoesNotPress() {
        val block = source().substringAfter("fun resetTo").substringBefore("snapshotValue")
        assertFalse(block.contains("press()"))
        assertFalse(block.contains("release()"))
    }

    @Test
    fun animateToValueTravelDoesNotPress() {
        val block = source().substringAfter("fun animateToValue").substringBefore("fun resetTo")
        assertFalse(block.contains("press()"))
    }

    @Test
    fun releaseDoesNotWaitForTravel() {
        val block = source().substringAfter("fun release()").substringBefore("fun updateValue")
        assertFalse(block.contains("snapshotValue()"))
        assertFalse(block.contains("threshold"))
    }
}
