// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * Archify 分层守门（2026-12-14 核实修复批）：工具类不得回流错层包，
 * 已删死类型不得复活。断言类路径而非源码文本；旧包名以字符串拼接
 * 构造，避免守门自身成为引用方（沿 DeadLayerRemovalGuardTest 口径）。
 */
class ArchifyLayerGuardTest {

    private fun assertPackageOf(className: String, expectedPackage: String) {
        assertEquals(expectedPackage, Class.forName(className).`package`?.name)
    }

    private fun assertClassAbsent(name: String) {
        try {
            Class.forName(name)
            fail("class should be absent: $name")
        } catch (expected: ClassNotFoundException) {
            // 期望：已搬走或已删除。
        }
    }

    @Test
    fun atomicFiles_livesInBaseUtil() {
        assertPackageOf("com.jobeen.hime.base.util.AtomicFiles", "com.jobeen.hime.base.util")
        assertClassAbsent("com.jobeen.hime.skin.store." + "AtomicFiles")
    }

    @Test
    fun diagLog_livesInBaseLog() {
        assertPackageOf("com.jobeen.hime.base.log.DiagLog", "com.jobeen.hime.base.log")
        assertPackageOf("com.jobeen.hime.base.log.DiagLogCore", "com.jobeen.hime.base.log")
        assertPackageOf("com.jobeen.hime.base.log.DiagLevel", "com.jobeen.hime.base.log")
        assertClassAbsent("com.jobeen.hime.skin.diag." + "DiagLog")
        assertClassAbsent("com.jobeen.hime.skin.diag." + "DiagLogCore")
        assertClassAbsent("com.jobeen.hime.skin.diag." + "DiagLevel")
    }

    @Test
    fun deadTypes_areAbsent() {
        assertClassAbsent("com.jobeen.hime.input.panel." + "FloatingCandidateWindow")
        assertClassAbsent("com.jobeen.hime.input.panel." + "CandidateGestureExecutor")
        assertClassAbsent("com.jobeen.hime.input.panel." + "FloatingCandidatePolicy")
        assertClassAbsent("com.jobeen.hime.ui." + "RimeActivity")
    }
}
