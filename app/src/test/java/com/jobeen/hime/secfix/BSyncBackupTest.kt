// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.secfix

import com.jobeen.hime.data.backup.BackupManager
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.merge.AiHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B 组：备份还原的凭据绑定、密钥剔除、皮肤去激活、AI 端点/重试。 */
class BSyncBackupTest {

    private fun provider(baseURL: String, apiPath: String, token: String = "") = AIProvider(
        id = "p1", name = "p", baseURL = baseURL, apiPath = apiPath, apiToken = token,
    )

    @Test
    fun retainedToken_onlyWhenEndpointUnchanged() {
        val local = provider("https://api.example.com", "/v1", "secret-token")
        assertEquals(
            "secret-token",
            BackupManager.retainedLocalToken(provider("https://api.example.com/", "/v1"), local),
        )
        // 备份把端点改指向别处：token 不跟随。
        assertEquals(
            "",
            BackupManager.retainedLocalToken(provider("https://evil.example.com", "/v1"), local),
        )
        assertEquals(
            "",
            BackupManager.retainedLocalToken(provider("https://api.example.com", "/other"), local),
        )
        assertEquals("", BackupManager.retainedLocalToken(provider("https://api.example.com", "/v1"), null))
    }

    @Test
    fun backupExcluded_secretKeys() {
        assertTrue(BackupManager.isBackupExcludedPrefKey("cloud_voice", "secret_cloudvoice_x_y"))
        assertTrue(BackupManager.isBackupExcludedPrefKey("js_toolbar_plugins", "secret_cloudvoice_toolbar~61_62"))
        assertTrue(BackupManager.isBackupExcludedPrefKey("user_dict_sync", "password"))
        assertFalse(BackupManager.isBackupExcludedPrefKey("merge_prefs", "fuzzy_sound"))
    }

    @Test
    fun deviceLocalTables_skippedOnRestore() {
        assertTrue(BackupManager.isSkippedPrefsFile("clipboard_sync"))
        assertTrue(BackupManager.isSkippedPrefsFile("assistant_connection"))
        assertTrue(BackupManager.isSkippedPrefsFile("cloud_voice"))
        assertFalse(BackupManager.isSkippedPrefsFile("merge_prefs"))
    }

    @Test
    fun stripSkinActivation_onlyCatalog() {
        val json = """{"entries":[{"id":"a","activated":true},{"id":"b","activated": false}]}"""
        val out = String(
            BackupManager.stripSkinActivation("skin_library/skins.json", json.toByteArray()),
            Charsets.UTF_8,
        )
        assertFalse(out.contains("\"activated\":true"))
        val other = BackupManager.stripSkinActivation("skin_library/layout.json", json.toByteArray())
        assertEquals(json, String(other, Charsets.UTF_8))
    }

    @Test
    fun staleInterruptedRestore_expires() {
        val now = 100L * 24 * 60 * 60 * 1000
        assertTrue(BackupManager.isStaleInterruptedRestore(now - 8L * 24 * 60 * 60 * 1000, now))
        assertFalse(BackupManager.isStaleInterruptedRestore(now - 1000, now))
    }

    @Test
    fun aiEndpoint_userinfoAndQuery_rejected() {
        fun req(endpoint: String) = AiHttp.Request(endpoint, "hi", 100)
        assertTrue(AiHttp.validateTransport(req("https://trusted.example@evil.example/v1")) != null)
        assertTrue(AiHttp.validateTransport(req("https://api.example.com/v1?x=1")) != null)
        assertTrue(AiHttp.validateTransport(req("https:///v1")) != null)
        assertEquals(null, AiHttp.validateTransport(req("https://api.example.com/v1")))
    }

    @Test
    fun aiRetry_sameIdempotencyKey() {
        val keys = mutableListOf<String>()
        var calls = 0
        val client = object : AiHttp.Client {
            override fun send(r: AiHttp.Request): AiHttp.Response {
                keys += r.idempotencyKey
                calls++
                return if (calls < 3) {
                    AiHttp.Response(false, "", 502)
                } else {
                    AiHttp.Response(true, "ok", 200)
                }
            }
        }
        val resp = AiHttp.withRetry(client, AiHttp.Request("https://api.example.com/v1", "hi", 100))
        assertTrue(resp.ok)
        assertEquals(3, keys.size)
        assertTrue(keys.all { it.isNotBlank() })
        assertEquals(1, keys.distinct().size)
    }
}
