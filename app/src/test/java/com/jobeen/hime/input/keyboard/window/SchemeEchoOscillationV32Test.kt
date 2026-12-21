// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.window

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.0.1.32 真机（Lee 2026-12-20 20:13 + 诊断包）：方案
 * wanxiang_t9 已选，键盘在 T9↔Qwerty 间约每秒横跳、最终停
 * 26 键英文面。根因：显式切方案落 T9 后，引擎 Schema 回声
 * 消息走非显式 switchTo，全局 alphabetic+英文偏好把方案布局
 * 否决回 Qwerty；反复点选即反复横跳。
 * 收起键（20:16）：底栏系统导航区（左切换输入法/右收起）
 * 点击无反应——键盘卡高度含 bottomInset，底图铺进导航区，
 * 点击落进 IME 窗口被吞，须在该区把点击转回系统动作。
 */
class SchemeEchoOscillationV32Test {

    @Test
    fun engineSchemaEcho_sameScheme_doesNotSwitchLayout() {
        assertEquals(
            EngineSchemaSwitchAction.EchoSkip,
            engineSchemaSwitchAction("wanxiang_t9", "wanxiang_t9"),
        )
    }

    @Test
    fun engineSchemaNewScheme_explicitSwitch() {
        assertEquals(
            EngineSchemaSwitchAction.ExplicitSwitch,
            engineSchemaSwitchAction("wanxiang_lite", "wanxiang_t9"),
        )
        assertEquals(
            EngineSchemaSwitchAction.ExplicitSwitch,
            engineSchemaSwitchAction(null, "wanxiang_t9"),
        )
    }

    @Test
    fun bottomNavStrip_rightTapHides_leftTapSwitches() {
        // 窗口高 1000、导航区 100：y=950 在区内。
        assertEquals(
            BottomNavAction.Hide,
            bottomNavAction(x = 950f, y = 950f, width = 1000, height = 1000, bottomInset = 100, ignoreInsets = false),
        )
        assertEquals(
            BottomNavAction.SwitchIme,
            bottomNavAction(x = 50f, y = 950f, width = 1000, height = 1000, bottomInset = 100, ignoreInsets = false),
        )
        assertEquals(
            BottomNavAction.None,
            bottomNavAction(x = 500f, y = 950f, width = 1000, height = 1000, bottomInset = 100, ignoreInsets = false),
        )
    }

    @Test
    fun bottomNavStrip_aboveStripOrIgnoreInsets_noAction() {
        assertEquals(
            BottomNavAction.None,
            bottomNavAction(x = 950f, y = 800f, width = 1000, height = 1000, bottomInset = 100, ignoreInsets = false),
        )
        assertEquals(
            BottomNavAction.None,
            bottomNavAction(x = 950f, y = 950f, width = 1000, height = 1000, bottomInset = 100, ignoreInsets = true),
        )
        assertEquals(
            BottomNavAction.None,
            bottomNavAction(x = 950f, y = 950f, width = 1000, height = 1000, bottomInset = 0, ignoreInsets = false),
        )
    }
}
