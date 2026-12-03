// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class ScriptExecutorTest {
    private val cmds = listOf(ScriptExtension.Command("echo", 1), ScriptExtension.Command("upper", 1), ScriptExtension.Command("len", 1), ScriptExtension.Command("evil", 0))
    @Test fun execOk() { val o = ScriptExecutor.exec(cmds, listOf("echo", "upper"), mapOf("echo" to "hi", "upper" to "ab")); assertEquals(ScriptSandbox.Code.OK, o.code); assertEquals("hi AB", o.value) }
    @Test fun denied() { val o = ScriptExecutor.exec(cmds, listOf("evil"), emptyMap()); assertEquals(ScriptSandbox.Code.DENIED, o.code) }
    @Test fun unknownDenied() { val o = ScriptExecutor.exec(cmds, listOf("nosuch"), emptyMap()); assertEquals(ScriptSandbox.Code.DENIED, o.code) }
    @Test fun len() { val o = ScriptExecutor.exec(cmds, listOf("len"), mapOf("len" to "hello")); assertEquals("5", o.value) }
    @Test fun badManifestDenied() { val o = ScriptExecutor.exec(listOf(ScriptExtension.Command("echo", 99)), listOf("echo"), mapOf("echo" to "hi")); assertEquals(ScriptSandbox.Code.BAD_ARG, o.code) }
    @Test fun emptyManifestDenied() { val o = ScriptExecutor.exec(emptyList(), listOf("echo"), emptyMap()); assertEquals(ScriptSandbox.Code.BAD_ARG, o.code) }
    @Test fun tooMany() { val o = ScriptExecutor.exec(cmds, List(65) { "echo" }, mapOf("echo" to "hi")); assertEquals(ScriptSandbox.Code.TOO_MANY, o.code) }
    @Test fun nowRealClock_fixedDate() {
        val cmdsNow = listOf(ScriptExtension.Command("now", 0))
        val o = ScriptExecutor.exec(cmdsNow, listOf("now"), emptyMap(), java.util.Date(0))
        assertEquals(ScriptSandbox.Code.OK, o.code)
        assertNotEquals("t", o.value)
        assertTrue(o.value.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")))
    }
    @Test fun nowUsesInjectedTime() {
        val cmdsNow = listOf(ScriptExtension.Command("now", 0))
        val a = ScriptExecutor.exec(cmdsNow, listOf("now"), emptyMap(), java.util.Date(0))
        val b = ScriptExecutor.exec(cmdsNow, listOf("now"), emptyMap(), java.util.Date(86400000L))
        assertNotEquals(a.value, b.value)
    }
}
