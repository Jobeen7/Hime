package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptInputPathTest {

    @Test
    fun script_trigger_routes_when_enabled() {
        val d = InputPathRouter.decideCommit("/script len", false, false, false, true)
        assertEquals(InputPathRouter.RouteAction.SCRIPT, d.action)
        assertEquals("len", d.payloadText)
    }

    @Test
    fun script_trigger_passes_when_gate_off() {
        val d = InputPathRouter.decideCommit("/script len", false, false, false, false)
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun script_empty_payload_passes() {
        val d = InputPathRouter.decideCommit("/script ", false, false, false, true)
        assertEquals(InputPathRouter.RouteAction.PASS_THROUGH, d.action)
    }

    @Test
    fun builtin_runs_whitelist() {
        val out = ScriptExecutor.runBuiltin(listOf("echo", "len", "upper"), "ab")
        assertEquals(ScriptSandbox.Code.OK, out.code)
        assertEquals("ab 2 AB", out.value)
    }

    @Test
    fun builtin_denies_non_whitelist() {
        val out = ScriptExecutor.runBuiltin(listOf("rm"), "x")
        assertTrue(out.code != ScriptSandbox.Code.OK)
    }
}
