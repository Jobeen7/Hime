// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.diag

import com.jobeen.hime.testsupport.FakeContext
import com.jobeen.hime.testsupport.FakePrefs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「诊断模式」开关偏好（Jime 同口径）：默认关闭，读写同一键
 *（[DiagPrefs.KEY_DIAGNOSTIC_MODE]），PerfMonitor 门控监听同一键即时生效。
 * 开关本身的 UI 组合需真机复核（不在此测）。
 */
class DiagPrefsTest {

    private fun ctx() = FakeContext(FakePrefs())

    @Test
    fun defaultOff() {
        assertFalse(DiagPrefs.isDiagnosticMode(ctx()))
    }

    @Test
    fun setOn_persists() {
        val c = ctx()
        DiagPrefs.setDiagnosticMode(c, true)
        assertTrue(DiagPrefs.isDiagnosticMode(c))
    }

    @Test
    fun setOff_clears() {
        val c = ctx()
        DiagPrefs.setDiagnosticMode(c, true)
        DiagPrefs.setDiagnosticMode(c, false)
        assertFalse(DiagPrefs.isDiagnosticMode(c))
    }
}
