// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.window

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.testsupport.FakePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 诊断“最后已知状态”持久化（审计第 2 项）：切方案／切键盘时把最后
 * 已知值写进 prefs（与 KeyboardManager 偏好同文件 keyboard_settings），
 * 导出快照节读此三键；从未写过时读不到，导出侧写“未知”（工人 A）。
 *
 * JVM 单测（无 Robolectric）：只测 Context 入参的写／读函数；对象内
 * switchToResolvedWithType 提交点一处漏斗的接线（一
 * 行 runCatching 调用）走代码评审＋grep 核对，沿用
 * SchemeKeyboardMemoryTest“存储与落盘在 KeyboardStateManager 内”
 * 的口径——JVM 单测无 Application，appContext 取不到，对象级端到
 * 端无法在 JVM 单测里证明。
 *
 * 只记 id／名等元数据，不记用户输入、候选词、剪贴板、词库、凭据。
 */
class DiagLastKnownStateTest {

    private class FakeContext : ContextWrapper(null) {
        val files = mutableMapOf<String, FakePrefs>()

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            files.getOrPut(name) { FakePrefs() }

        fun snapshot(name: String): Map<String, *> =
            files[name]?.values?.toMap().orEmpty()
    }

    // ---------- 键名钉死（工人 A 的导出侧读同一批常量，改名须两单同步） ----------

    @Test
    fun keys_matchContractWithExportSide() {
        assertEquals("diag_last_schema_id", KeyboardStateManager.KEY_DIAG_LAST_SCHEMA_ID)
        assertEquals("diag_last_keyboard_name", KeyboardStateManager.KEY_DIAG_LAST_KEYBOARD_NAME)
        assertEquals("diag_last_keyboard_type", KeyboardStateManager.KEY_DIAG_LAST_KEYBOARD_TYPE)
    }

    // ---------- 切方案后 prefs 有值 ----------

    @Test
    fun schema_persistedAndReadBack() {
        val context = FakeContext()
        persistDiagSnapshot(context, "wanxiang", "T9", "pinyin")

        assertEquals("wanxiang", readDiagLastKnownSchemaId(context))
        assertTrue(
            context.snapshot(KeyboardManager.PREFS_NAME)
                .containsKey("diag_last_schema_id")
        )
        assertEquals(
            "wanxiang",
            context.snapshot(KeyboardManager.PREFS_NAME)["diag_last_schema_id"]
        )
    }

    @Test
    fun schema_lastWriteWins() {
        val context = FakeContext()
        persistDiagSnapshot(context, "wanxiang", "T9", "pinyin")
        persistDiagSnapshot(context, "wanxiang_pro", "T9", "pinyin")

        assertEquals("wanxiang_pro", readDiagLastKnownSchemaId(context))
    }

    @Test
    fun schema_nullId_doesNotWrite() {
        val context = FakeContext()
        persistDiagSnapshot(context, null, "T9", "pinyin")

        assertNull(readDiagLastKnownSchemaId(context))
        assertFalse(
            context.snapshot(KeyboardManager.PREFS_NAME)
                .containsKey("diag_last_schema_id")
        )
    }

    // ---------- 切键盘后 prefs 有值 ----------

    @Test
    fun keyboard_persistedAndReadBack() {
        val context = FakeContext()
        persistDiagSnapshot(context, "wanxiang_t9", "T9", "pinyin")

        assertEquals("T9", readDiagLastKnownKeyboardName(context))
        assertEquals("pinyin", readDiagLastKnownKeyboardType(context))
        assertEquals(
            "T9",
            context.snapshot(KeyboardManager.PREFS_NAME)["diag_last_keyboard_name"]
        )
        assertEquals(
            "pinyin",
            context.snapshot(KeyboardManager.PREFS_NAME)["diag_last_keyboard_type"]
        )
    }

    @Test
    fun keyboard_lastWriteWins() {
        val context = FakeContext()
        persistDiagSnapshot(context, "wanxiang_t9", "T9", "pinyin")
        persistDiagSnapshot(context, "wanxiang", "Qwerty", "alphabetic")

        assertEquals("Qwerty", readDiagLastKnownKeyboardName(context))
        assertEquals("alphabetic", readDiagLastKnownKeyboardType(context))
    }

    @Test
    fun keyboard_nullType_writesNameOnly() {
        val context = FakeContext()
        persistDiagSnapshot(context, "wanxiang_t9", "T9", null)

        assertEquals("T9", readDiagLastKnownKeyboardName(context))
        assertNull(readDiagLastKnownKeyboardType(context))
        assertFalse(
            context.snapshot(KeyboardManager.PREFS_NAME)
                .containsKey("diag_last_keyboard_type")
        )
    }

    @Test
    fun keyboard_nullName_writesNothing() {
        val context = FakeContext()
        persistDiagSnapshot(context, "wanxiang_t9", null, "pinyin")

        assertNull(readDiagLastKnownSchemaId(context))
        assertNull(readDiagLastKnownKeyboardName(context))
        assertNull(readDiagLastKnownKeyboardType(context))
        assertFalse(
            context.snapshot(KeyboardManager.PREFS_NAME)
                .containsKey("diag_last_keyboard_name")
        )
        assertFalse(
            context.snapshot(KeyboardManager.PREFS_NAME)
                .containsKey("diag_last_keyboard_type")
        )
    }

    // ---------- 从未切过时读不到 ----------

    @Test
    fun neverSwitched_allReadsNull() {
        val context = FakeContext()
        assertNull(readDiagLastKnownSchemaId(context))
        assertNull(readDiagLastKnownSchemaId(context))
        assertNull(readDiagLastKnownKeyboardName(context))
        assertNull(readDiagLastKnownKeyboardType(context))
        assertTrue(context.snapshot(KeyboardManager.PREFS_NAME).isEmpty())
    }
}
