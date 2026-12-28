// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全仓核查断环修复守门（2026-12-20）：假设置删除、开关接消费、
 * 双栏预览可点、占位入口删除、解压炸弹有界、敏感动作披露。
 * 主机无 Robolectric，守卫读源码。
 */
class AuditChainFixGuardTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            val current = dir ?: return@repeat
            val f = File(current, relative)
            if (f.isFile) return f.readText()
            dir = current.parentFile
        }
        error("找不到 $relative")
    }

    @Test
    fun fakeCorrectionSettings_removed() {
        val screen = source(
            "app/src/main/java/com/jobeen/hime/ui/screen/InputBehaviorScreen.kt",
        )
        assertFalse("setCorrectionDynamicAreaEnabled" in screen)
        assertFalse("setCorrectionHotStrength" in screen)
        assertFalse("setCorrectionDebugEnabled" in screen)
        assertTrue("setNeighborCorrectEnabled" in screen)
    }

    @Test
    fun decorationAndMnemonic_consumedInKeyView() {
        val keyView = source(
            "app/src/main/java/com/jobeen/hime/input/keyboard/key/KeyView.kt",
        )
        assertTrue("Decoration.isEnabled" in keyView)
        assertTrue("Mnemonic.isEnabled" in keyView)
    }

    @Test
    fun twoPanels_clickableAndWired() {
        val controls = source(
            "app/src/main/java/com/jobeen/hime/ui/screen/SettingsControls.kt",
        )
        assertTrue("onSelectLeft" in controls && "onSelectRight" in controls)
        val keyboard = source(
            "app/src/main/java/com/jobeen/hime/ui/screen/KeyboardSettingsScreen.kt",
        )
        assertTrue(keyboard.split("onSelectLeft").size - 1 >= 3)
    }

    @Test
    fun wifiPlaceholderEntry_removed() {
        val dock = source("app/src/main/java/com/jobeen/hime/ui/screen/HimeDock.kt")
        assertFalse("wifi_transfer" in dock)
        val main = source("app/src/main/java/com/jobeen/hime/ui/screen/MainScreen.kt")
        assertFalse("wifi_transfer" in main)
        assertTrue("rowClicks.getValue(\"candidates\")" in main)
        assertTrue("rowClicks.getValue(\"layout_editor\")" in main)
    }

    @Test
    fun externalPack_boundedAndSensitiveDisclosure() {
        val converter = source(
            "app/src/main/java/com/jobeen/hime/skin/compat/ExternalSkinPackConverter.kt",
        )
        assertTrue("isExternalPack" in converter)
        assertTrue("MAX_ARCHIVE_BYTES" in converter)
        assertFalse("读完剩余以便继续下一条目" in converter)
        val theme = source(
            "app/src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt",
        )
        assertTrue("sensitive_actions_present" in theme)
        assertTrue("未自动激活" in theme)
    }
}
