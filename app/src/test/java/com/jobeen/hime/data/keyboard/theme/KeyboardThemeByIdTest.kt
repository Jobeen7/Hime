// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.keyboard.theme

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * E1 m20：未知主题 id 回落 DEFAULT（暗夜）且记诊断
 * （DiagLog 未初始化时 JVM 单测里是 no-op，只断言回落行为本身；
 * 日志行由代码审查确认：byId 内 DiagLog.w("theme",
 * "theme_id_unknown_fallback_default")）。
 */
class KeyboardThemeByIdTest {

    @Test
    fun unknownId_fallsBackToDefault() {
        assertEquals(KeyboardTheme.DEFAULT, KeyboardTheme.byId("no-such-theme"))
        assertEquals(KeyboardTheme.DEFAULT, KeyboardTheme.byId(""))
    }

    @Test
    fun knownId_resolves() {
        assertEquals("amoled", KeyboardTheme.byId("amoled").id)
    }
}
