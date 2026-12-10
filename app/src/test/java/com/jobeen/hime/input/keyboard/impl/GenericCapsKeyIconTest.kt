// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.impl

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-H4 守门（虎鹅对照 M-4）：自定义布局的大写键须三态跟随状态重绘。
 * 现状：`GenericLayoutKeyboard` 全文无 `capsKeyView`／`CapsState`／
 * 主题图标刷新，大写键建键时按 NONE 画、点按后永不刷新；且引擎侧不
 * 消费 `CapsAction`，自定义布局按大写键目前完全无状态。修法：复用
 * Qwerty 的状态机（`transformAction`／`capsIconStateOf`）在
 * Generic 侧建态、按 Press 动作找大写键、状态变化时刷新其主题图标，
 * 并以 `isUppercased` 让字母分发跟随状态（图标不说谎）。
 */
class GenericCapsKeyIconTest {

    @Test fun genericLayout_tracksCapsStateAndRefreshesIcon() {
        val source = mainSource("input/keyboard/impl/GenericLayoutKeyboard.kt")
        assertTrue(source.contains("capsKeyView"))
        assertTrue(source.contains("CapsState"))
        assertTrue(source.contains("transformAction"))
        assertTrue(source.contains("capsIconStateOf"))
        assertTrue(source.contains("updateCapsKeyIcon"))
        assertTrue(source.contains("isUppercased"))
        assertTrue(source.contains("onMomentaryShiftDown"))
        assertTrue(source.contains("onMomentaryShiftUp"))
        // 大写键按 Press 动作认（自定义布局的大写键图标未必是出厂 none 图，
        // 不按 drawable src 认）。
        assertTrue(source.contains("KeyboardAction.CapsAction"))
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
