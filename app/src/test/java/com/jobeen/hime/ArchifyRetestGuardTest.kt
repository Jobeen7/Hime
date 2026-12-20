// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Archify 复测（2026-12-20）成立项接线守门：源码级断言防回归。 */
class ArchifyRetestGuardTest {

    private fun source(path: String): String {
        val f = File(path).takeIf { it.isFile } ?: File("app/$path")
        assertTrue("$path not found", f.isFile)
        return f.readText()
    }

    @Test
    fun inlineInputModeKeyInRefreshTable() {
        val window = source(
            "src/main/java/com/jobeen/hime/input/keyboard/window/KeyboardWindowView.kt",
        )
        assertTrue(window.contains("CandidateManager.KEY_INLINE_INPUT_MODE"))
        val manager = source(
            "src/main/java/com/jobeen/hime/data/manager/CandidateManager.kt",
        )
        assertTrue(manager.contains("KEY_INLINE_INPUT_MODE = \"candidate.inline_input_mode\""))
    }

    @Test
    fun hcSliderDragNotBlockedByTapDetector() {
        val controls = source("src/main/java/com/jobeen/hime/ui/screen/SettingsControls.kt")
        val slider = controls.substringAfter("fun HcSlider(").substringBefore("/** 步进器药丸")
        assertFalse(slider.contains("detectTapGestures {"))
        assertTrue(slider.contains("awaitPointerEventScope"))
    }
    @Test
    fun heightDialogPreviewScalesAndSkinOverrideDisablesSlider() {
        val screen = source("src/main/java/com/jobeen/hime/ui/screen/KeyboardSettingsScreen.kt")
        val dialog = screen.substringAfter("private fun KeyboardHeightDialog")
            .substringBefore("/** 外部皮肤「滑动参数设置」")
        assertFalse(dialog.contains(".height(24.dp)"))
        assertTrue(dialog.contains("enabled = overridePercent == null"))
        assertTrue(dialog.contains("smallestScreenWidthDp >= 600"))
        assertFalse(dialog.contains("isTablet = false"))
    }

    @Test
    fun skinCacheInvalidateHasCallSiteAndGenerationKey() {
        val installer = source(
            "src/main/java/com/jobeen/hime/skin/pack/SkinBundleInstaller.kt",
        )
        assertTrue(installer.contains("KeyboardSkinRuntime.invalidate()"))
        val runtime = source(
            "src/main/java/com/jobeen/hime/skin/runtime/KeyboardSkinRuntime.kt",
        )
        assertTrue(runtime.contains("KeyboardSkinStore.generation"))
    }

    @Test
    fun prismRadioHasRoleAndMinTouchTarget() {
        val prism = source(
            "src/main/java/com/jobeen/hime/ui/theme/prism/PrismComponents.kt",
        )
        val radio = prism.substringAfter("fun PrismRadio(")
            .substringBefore("/** 发丝分割线")
        assertTrue(radio.contains("Role.RadioButton"))
        assertTrue(radio.contains("minimumInteractiveComponentSize"))
    }
}
