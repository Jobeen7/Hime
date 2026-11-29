// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.speech.cloud.PluginContract
import com.jobeen.hime.base.speech.cloud.SUPPORTED_SAMPLE_RATE
import com.jobeen.hime.base.speech.cloud.PluginHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JsStagePolicyTest {

    @Test
    fun execution_budgets_match_voice_host() {
        assertEquals(PluginHost.EVENT_BUDGET_MS, JsStagePolicy.EVENT_EXEC_MS)
        assertEquals(PluginHost.BACKGROUND_BUDGET_MS, JsStagePolicy.BACKGROUND_EXEC_MS)
        assertEquals(50L, JsStagePolicy.executionMs(JsStagePolicy.Stage.EVENT))
        assertEquals(500L, JsStagePolicy.executionMs(JsStagePolicy.Stage.BACKGROUND))
        assertEquals(50L, JsStagePolicy.executionMs(JsStagePolicy.Stage.AUDIO))
        assertEquals(50L, JsStagePolicy.executionMs(JsStagePolicy.Stage.MESSAGE))
        assertEquals(500L, JsStagePolicy.executionMs(JsStagePolicy.Stage.INIT))
        assertEquals(500L, JsStagePolicy.executionMs(JsStagePolicy.Stage.START))
        assertEquals(500L, JsStagePolicy.executionMs(JsStagePolicy.Stage.STOP))
    }

    @Test
    fun wait_budgets_are_per_stage() {
        assertEquals(2_000L, JsStagePolicy.waitMs(JsStagePolicy.Stage.INIT))
        assertEquals(10_000L, JsStagePolicy.waitMs(JsStagePolicy.Stage.START))
        assertEquals(3_000L, JsStagePolicy.waitMs(JsStagePolicy.Stage.AUDIO))
        assertEquals(5_000L, JsStagePolicy.waitMs(JsStagePolicy.Stage.MESSAGE))
        assertEquals(35_000L, JsStagePolicy.waitMs(JsStagePolicy.Stage.STOP))
        assertEquals(180_000L, JsStagePolicy.waitMs(JsStagePolicy.Stage.CALL))
        assertEquals(5_000L, JsStagePolicy.waitMs(JsStagePolicy.Stage.CALLBACK))
        // 等待上限不得当执行超时：等待远大于执行
        assertTrue(
            JsStagePolicy.waitMs(JsStagePolicy.Stage.CALL) >
                JsStagePolicy.executionMs(JsStagePolicy.Stage.CALL),
        )
        assertTrue(
            JsStagePolicy.waitMs(JsStagePolicy.Stage.START) >
                JsStagePolicy.executionMs(JsStagePolicy.Stage.START),
        )
    }

    @Test
    fun all_stages_have_positive_budgets() {
        assertEquals(9, JsStagePolicy.allBudgets().size)
        for (b in JsStagePolicy.allBudgets()) {
            assertTrue(b.executionMs > 0)
            assertTrue(b.waitMs > 0)
        }
    }

    @Test
    fun hosts_reject_empty_overlimit_duplicate_and_wildcard() {
        assertEquals("NO_HOSTS", JsStagePolicy.validateHosts(emptyList()))
        assertEquals(
            "HOSTS_TOO_MANY",
            JsStagePolicy.validateHosts(List(33) { "h$it.example.com" }),
        )
        assertEquals(
            "HOSTS_DUPLICATE",
            JsStagePolicy.validateHosts(listOf("example.com", "EXAMPLE.com")),
        )
        assertEquals(
            "HOSTS_WILDCARD_DENIED",
            JsStagePolicy.validateHosts(listOf("*.example.com")),
        )
        assertEquals(
            "HOSTS_WILDCARD_DENIED",
            JsStagePolicy.validateHosts(listOf("*")),
        )
    }

    @Test
    fun hosts_reject_bad_format_strictly() {
        // M3 后：无 TLD 单标签走内网白名单分支，不再判格式错
        assertNull(JsStagePolicy.validateHosts(listOf("no-tld")))
        assertEquals("HOSTS_FORMAT", JsStagePolicy.validateHosts(listOf("-bad.example.com")))
        assertEquals("HOSTS_FORMAT", JsStagePolicy.validateHosts(listOf("bad-.example.com")))
        assertEquals("HOSTS_FORMAT", JsStagePolicy.validateHosts(listOf("example.com:443")))
        assertEquals("HOSTS_FORMAT", JsStagePolicy.validateHosts(listOf("example.com/path")))
        assertNull(JsStagePolicy.validateHosts(listOf("example.com", "api.test.org")))
        assertEquals(32, JsStagePolicy.MAX_HOSTS)
    }

    @Test
    fun hosts_allow_intranet_branch() {
        // M3：localhost/IP/无 TLD 内网放行
        assertNull(JsStagePolicy.validateHosts(listOf("localhost")))
        assertNull(JsStagePolicy.validateHosts(listOf("127.0.0.1", "192.168.1.8")))
        assertNull(JsStagePolicy.validateHosts(listOf("::1")))
        assertNull(JsStagePolicy.validateHosts(listOf("printer")))
        assertTrue(JsStagePolicy.isExactHost("10.0.0.5"))
        assertTrue(JsStagePolicy.isExactHost("localhost"))
        assertFalse(JsStagePolicy.isExactHost("example.com:443"))
    }

    @Test
    fun exact_match_no_subdomain_inheritance() {
        val hosts = listOf("example.com")
        assertTrue(JsStagePolicy.canRequest(hosts, "example.com"))
        assertTrue(JsStagePolicy.canRequest(hosts, "EXAMPLE.COM"))
        assertFalse(JsStagePolicy.canRequest(hosts, "sub.example.com"))
        assertFalse(JsStagePolicy.canRequest(hosts, "evil-example.com"))
        assertFalse(JsStagePolicy.canRequest(hosts, "*.example.com"))
        assertFalse(JsStagePolicy.canRequest(hosts, ""))
    }

    @Test
    fun voice_gate_requires_capability_and_sample_rate() {
        assertEquals(
            "NO_VOICE_FEATURE",
            JsStagePolicy.validateVoiceGate(emptyList(), 16000),
        )
        assertEquals(
            "NO_VOICE_FEATURE",
            JsStagePolicy.validateVoiceGate(listOf("other.cap"), 16000),
        )
        assertEquals(
            "UNSUPPORTED_SAMPLE_RATE",
            JsStagePolicy.validateVoiceGate(listOf("voice.asr"), 8000),
        )
        assertNull(JsStagePolicy.validateVoiceGate(listOf("voice.asr"), 16000))
        assertEquals(SUPPORTED_SAMPLE_RATE, JsStagePolicy.SUPPORTED_SAMPLE_RATE)
        assertEquals(PluginContract.CAPABILITY_VOICE_ASR, JsStagePolicy.CAPABILITY_VOICE_ASR)
    }

    @Test
    fun runtime_host_uses_unified_hosts_and_voice_gate() {
        val toolbar = JsRuntimeHost.Manifest("tb", "1.0", listOf("example.com"), 2000)
        assertNull(JsRuntimeHost.validate(toolbar))
        assertEquals(
            "no_hosts",
            JsRuntimeHost.validate(toolbar.copy(allowedDomains = emptyList())),
        )
        val voice = toolbar.copy(
            voiceExtension = true,
            capabilities = listOf("voice.asr"),
            sampleRate = 16000,
        )
        assertNull(JsRuntimeHost.validate(voice))
        assertEquals(
            "no_voice_feature",
            JsRuntimeHost.validate(voice.copy(capabilities = emptyList())),
        )
        assertEquals(
            "unsupported_sample_rate",
            JsRuntimeHost.validate(voice.copy(sampleRate = 8000)),
        )
        // 工具栏扩展不强制语音门
        assertNull(JsRuntimeHost.validate(toolbar.copy(capabilities = emptyList())))
        assertEquals(
            JsStagePolicy.executionMs(JsStagePolicy.Stage.AUDIO),
            JsRuntimeHost.stageExecutionMs(JsStagePolicy.Stage.AUDIO),
        )
        assertEquals(
            JsStagePolicy.waitMs(JsStagePolicy.Stage.CALL),
            JsRuntimeHost.stageWaitMs(JsStagePolicy.Stage.CALL),
        )
    }
}
