// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.secfix

import com.jobeen.hime.data.merge.HostFetcher
import com.jobeen.hime.data.merge.JsPluginMeta
import com.jobeen.hime.data.merge.JsStagePolicy
import com.jobeen.hime.data.merge.JsToolbarRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** H 组：JS 插件明文门——公网 IP 不算内网、明文须总开关、密钥不走明文。 */
class HCleartextGateTest {

    @Test
    fun privateOrLocalHost_rejectsPublicIpLiterals() {
        assertTrue(JsStagePolicy.isPrivateOrLocalHost("192.168.1.8"))
        assertTrue(JsStagePolicy.isPrivateOrLocalHost("10.0.0.5"))
        assertTrue(JsStagePolicy.isPrivateOrLocalHost("172.16.0.1"))
        assertTrue(JsStagePolicy.isPrivateOrLocalHost("127.0.0.1"))
        assertTrue(JsStagePolicy.isPrivateOrLocalHost("169.254.1.1"))
        assertTrue(JsStagePolicy.isPrivateOrLocalHost("::1"))
        assertTrue(JsStagePolicy.isPrivateOrLocalHost("fd00::1"))
        assertTrue(JsStagePolicy.isPrivateOrLocalHost("localhost"))
        assertTrue(JsStagePolicy.isPrivateOrLocalHost("printer"))
        assertFalse(JsStagePolicy.isPrivateOrLocalHost("8.8.8.8"))
        assertFalse(JsStagePolicy.isPrivateOrLocalHost("172.32.0.1"))
        assertFalse(JsStagePolicy.isPrivateOrLocalHost("2001:db8::1"))
        assertFalse(JsStagePolicy.isPrivateOrLocalHost("example.com"))
    }

    private fun meta(host: String): JsPluginMeta {
        val script = """
            register({id: 'lan-tool', version: '1.0.0', hosts: ['$host'], features: [],
              apps: [{id: 'go', label: 'x', permissions: ['network.request']}]});
            function run(t) { return t; }
        """.trimIndent()
        val inspected = JsToolbarRuntime().inspect(script)
        check(inspected is JsToolbarRuntime.ImportResult.Success) { "inspect failed: $inspected" }
        return inspected.meta
    }

    private fun fetchScript(url: String) = """
        register({id: 'lan-tool', version: '1.0.0', hosts: ['192.168.1.8'], features: [],
          apps: [{id: 'go', label: 'x', permissions: ['network.request']}]});
        function run(t) { return hime.fetch('$url', 'apiKey'); }
    """.trimIndent()

    @Test
    fun httpLan_deniedWhenCleartextSwitchOff() {
        val runtime = JsToolbarRuntime(
            fetcher = HostFetcher { _, _ -> error("must not fetch") },
            cleartextAllowed = { false },
        )
        val outcome = runtime.run(meta("192.168.1.8"), fetchScript("http://192.168.1.8/x"), "hi") {
            error("must not commit")
        }
        check(outcome is JsToolbarRuntime.RunOutcome.Denied) { "$outcome" }
        assertTrue(outcome.reason.contains("plain http is disabled"))
    }

    @Test
    fun httpLan_allowedWhenSwitchOn_butSecretNeverSent() {
        val seen = mutableListOf<Pair<String, String?>>()
        val runtime = JsToolbarRuntime(
            fetcher = HostFetcher { url, auth -> seen += url to auth; "ok" },
            secretLookup = { _, _ -> "sk-secret" },
            cleartextAllowed = { true },
        )
        val outcome = runtime.run(meta("192.168.1.8"), fetchScript("http://192.168.1.8/x"), "hi") {}
        check(outcome is JsToolbarRuntime.RunOutcome.Success) { "$outcome" }
        assertEquals(listOf("http://192.168.1.8/x" to null), seen)
    }
}
