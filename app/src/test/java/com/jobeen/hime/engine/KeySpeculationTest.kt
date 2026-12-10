package com.jobeen.hime.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.1-12 按键推测计算：通用状态机单测（照搬来源 KeySpeculationTest 的 8 例）。
 *
 * FakeEngine：编码即字符串，R = 先算后的原始输入。RED 先行：本轮机器内存不足，
 * Gradle 未执行（见报告），以下测试已写、未跑，不许写成已通过。
 */
class KeySpeculationTest {

    /** FakeEngine：编码即字符串；process 记调用次数，可模拟拒收/上屏/恢复失败。 */
    private class FakeOps(
        var input: String = "",
        var revision: Long = 0L,
    ) : SpeculationOps<String> {
        var processCalls = 0
        var restoreCalls = 0
        var commitOnProcess = false
        var rejectProcess = false
        var failRestore = false
        var committedFlag = false
        val reports = mutableListOf<String>()

        override suspend fun input(): String = input

        override suspend fun process(keycode: Int): Boolean {
            processCalls++
            committedFlag = false
            if (rejectProcess) return false
            if (commitOnProcess) {
                committedFlag = true
                input = ""
                return true
            }
            input += keycode.toChar()
            return true
        }

        override suspend fun result(): String = input

        override suspend fun committed(before: String): Boolean = committedFlag

        override suspend fun restore(input: String): Boolean {
            restoreCalls++
            if (failRestore) return false
            this.input = input
            return true
        }

        override suspend fun revision(): Long = revision

        override fun report(reason: String) {
            reports += reason
        }
    }

    private fun specWith(input: String = "") = FakeOps(input) to KeySpeculation<String>()

    @Test
    fun tapTakesResultWithoutReprocessing() = runBlocking {
        val (ops, spec) = specWith("ni")
        assertTrue(spec.begin(ops, 'h'.code, "", ""))
        assertEquals(1, ops.processCalls)
        val result = spec.take(ops, 'h'.code, 0, "", "")
        assertEquals("nih", result)
        assertEquals(1, ops.processCalls)
        assertEquals("nih", ops.input())
        assertEquals(1L, spec.counters.hits)
    }

    @Test
    fun otherAccessRevertsBefore() = runBlocking {
        val (ops, spec) = specWith("ni")
        assertTrue(spec.begin(ops, 'h'.code, "", ""))
        spec.revert(ops, "select")
        assertEquals("ni", ops.input())
        assertEquals(1, ops.restoreCalls)
        assertEquals(1L, spec.counters.reverts)
        assertNull(spec.take(ops, 'h'.code, 0, "", ""))
    }

    @Test
    fun mismatchedTakeReturnsNullAndRestores() = runBlocking {
        // 异键
        run {
            val (ops, spec) = specWith("ni")
            spec.begin(ops, 'h'.code, "", "")
            assertNull(spec.take(ops, 'a'.code, 0, "", ""))
            assertEquals("ni", ops.input())
        }
        // 修饰键
        run {
            val (ops, spec) = specWith("ni")
            spec.begin(ops, 'h'.code, "", "")
            assertNull(spec.take(ops, 'h'.code, 1, "", ""))
            assertEquals("ni", ops.input())
        }
        // tag 不一致
        run {
            val (ops, spec) = specWith("ni")
            spec.begin(ops, 'h'.code, "t1", "")
            assertNull(spec.take(ops, 'h'.code, 0, "t2", ""))
            assertEquals("ni", ops.input())
        }
        // 版本号变化
        run {
            val (ops, spec) = specWith("ni")
            spec.begin(ops, 'h'.code, "", "")
            ops.revision = 7L
            assertNull(spec.take(ops, 'h'.code, 0, "", ""))
            assertEquals("ni", ops.input())
        }
        // 背后被改编码：上报并仍恢复
        run {
            val (ops, spec) = specWith("ni")
            spec.begin(ops, 'h'.code, "", "")
            ops.input = "wo"
            assertNull(spec.take(ops, 'h'.code, 0, "", ""))
            assertEquals("ni", ops.input())
            assertTrue(ops.reports.isNotEmpty())
        }
    }

    @Test
    fun committedKeyNeverPends() = runBlocking {
        val (ops, spec) = specWith("ni")
        ops.commitOnProcess = true
        assertFalse(spec.begin(ops, 'h'.code, "", ""))
        assertEquals("ni", ops.input())
        assertEquals(1, ops.restoreCalls)
        assertEquals(1L, spec.counters.declined)
        assertNull(spec.take(ops, 'h'.code, 0, "", ""))
    }

    @Test
    fun rejectedKeyNeverPendsAndDoesNotRestore() = runBlocking {
        val (ops, spec) = specWith("ni")
        ops.rejectProcess = true
        assertFalse(spec.begin(ops, 'h'.code, "", ""))
        assertEquals("ni", ops.input())
        assertEquals(0, ops.restoreCalls)
        assertEquals(1L, spec.counters.declined)
    }

    @Test
    fun firstLetterRestoresToEmpty() = runBlocking {
        val (ops, spec) = specWith("")
        assertTrue(spec.begin(ops, 'n'.code, "", ""))
        assertEquals("n", ops.input())
        spec.revert(ops, "delete")
        assertEquals("", ops.input())
    }

    @Test
    fun newBeginReplacesOldPending() = runBlocking {
        // 新按下替换旧挂起：旧挂起先撤回（编码回到 ""），再算新键
        val (ops, spec) = specWith("")
        assertTrue(spec.begin(ops, 'n'.code, "", ""))
        assertTrue(spec.begin(ops, 'i'.code, "", ""))
        assertEquals("i", ops.input())
        assertEquals(2, ops.processCalls)
        // 旧键已不在挂起中，取旧键不命中且撤回新挂起
        assertNull(spec.take(ops, 'n'.code, 0, "", ""))
        assertEquals("", ops.input())
        assertNull(spec.take(ops, 'i'.code, 0, "", ""))
        // 新挂起本身可取用
        val (ops2, spec2) = specWith("")
        spec2.begin(ops2, 'n'.code, "", "")
        spec2.begin(ops2, 'i'.code, "", "")
        assertEquals("i", spec2.take(ops2, 'i'.code, 0, "", ""))
    }

    @Test
    fun dropDoesNotTouchEngine() = runBlocking {
        val (ops, spec) = specWith("ni")
        assertTrue(spec.begin(ops, 'h'.code, "", ""))
        val processCalls = ops.processCalls
        val restoreCalls = ops.restoreCalls
        spec.drop()
        assertEquals(processCalls, ops.processCalls)
        assertEquals(restoreCalls, ops.restoreCalls)
        assertNull(spec.take(ops, 'h'.code, 0, "", ""))
    }
}
