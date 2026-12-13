// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.secfix

import com.jobeen.hime.base.speech.cloud.AuthHeaderDecl
import com.jobeen.hime.base.speech.cloud.KeystoreSecretStore
import com.jobeen.hime.base.speech.cloud.PluginContract
import com.jobeen.hime.base.speech.cloud.PluginMeta
import com.jobeen.hime.base.speech.cloud.PluginSettingDecl
import com.jobeen.hime.base.speech.cloud.PluginStore
import com.jobeen.hime.base.speech.cloud.PrefsStore
import com.jobeen.hime.base.speech.cloud.RhinoSession
import com.jobeen.hime.base.speech.cloud.ScriptBudgetExceeded
import com.jobeen.hime.base.speech.cloud.SettingType
import com.jobeen.hime.base.speech.cloud.SsrfGuardDns
import java.io.File
import java.net.InetAddress
import java.net.UnknownHostException
import java.nio.file.Files
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A 组：插件密钥/设置隔离、升级 diff、SSRF 守卫、脚本堆预算。 */
class APluginCloudTest {

    private class FakePrefs : PrefsStore {
        val map = LinkedHashMap<String, Any>()
        override fun getString(key: String, default: String?): String? =
            map[key] as? String ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun getBoolean(key: String, default: Boolean): Boolean =
            map[key] as? Boolean ?: default
        override fun putBoolean(key: String, value: Boolean) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }

    @Test
    fun secretStore_legacyCollidingEntry_isNotReadableByEitherPlugin() {
        val prefs = FakePrefs()
        // 旧拼接形态：foo 的 api_key 与 foo_api 的 key 同键。
        prefs.putString("secret_cloudvoice_foo_api_key", "enc:v1:legacy")
        val store = KeystoreSecretStore(prefs)
        assertFalse(store.has("foo", "api_key"))
        assertFalse(store.has("foo_api", "key"))
    }

    @Test
    fun secretStore_clear_removesNewAndLegacyButNotOtherPlugin() {
        val prefs = FakePrefs()
        prefs.putString("secret_cloudvoice_v2_3_foo_api_key", "enc:v1:new")
        prefs.putString("secret_cloudvoice_foo_api_key", "enc:v1:legacy")
        prefs.putString("secret_cloudvoice_v2_7_foo_api_key", "enc:v1:other")
        val store = KeystoreSecretStore(prefs)
        assertTrue(store.has("foo", "api_key"))
        store.clear("foo", "api_key")
        assertFalse(store.has("foo", "api_key"))
        assertFalse(prefs.keys().contains("secret_cloudvoice_foo_api_key"))
        assertTrue(store.has("foo_api", "key"))
    }

    private fun installPlugin(filesDir: File, id: String, settingKey: String) {
        val dir = File(filesDir, "cloud_plugins/$id").apply { mkdirs() }
        File(dir, "plugin.js").writeText("")
        File(dir, "meta.json").writeText(
            """{"id":"$id","version":"1","hosts":["example.com"],""" +
                """"capabilities":["voice.asr"],"sampleRate":16000,""" +
                """"settings":[{"key":"$settingKey","type":"TEXT","label":"x",""" +
                """"options":[],"defaultValue":""}],"authHeaders":[]}""",
        )
    }

    @Test
    fun pluginSettings_collidingTuples_doNotCrossRead() {
        val filesDir = Files.createTempDirectory("a-plugin-settings").toFile()
        installPlugin(filesDir, "foo", "a_b")
        installPlugin(filesDir, "foo_a", "b")
        val store = PluginStore(filesDir, FakePrefs())
        store.setSetting("foo", "a_b", "one")
        store.setSetting("foo_a", "b", "two")
        assertEquals("one", store.getSettings("foo")["a_b"])
        assertEquals("two", store.getSettings("foo_a")["b"])
    }

    @Test
    fun pluginSettings_legacyUnique_migratesAmbiguousDoesNot() {
        val filesDir = Files.createTempDirectory("a-plugin-legacy").toFile()
        installPlugin(filesDir, "foo", "a_b")
        val prefs = FakePrefs()
        prefs.putString("plugin_settings_foo_a_b", "old")
        val store = PluginStore(filesDir, prefs)
        assertEquals("old", store.getSettings("foo")["a_b"])
        assertFalse(prefs.keys().contains("plugin_settings_foo_a_b"))

        val filesDir2 = Files.createTempDirectory("a-plugin-legacy2").toFile()
        installPlugin(filesDir2, "foo", "a_b")
        installPlugin(filesDir2, "foo_a", "b")
        val prefs2 = FakePrefs()
        prefs2.putString("plugin_settings_foo_a_b", "old")
        val store2 = PluginStore(filesDir2, prefs2)
        assertEquals("", store2.getSettings("foo")["a_b"])
        assertEquals("", store2.getSettings("foo_a")["b"])
    }

    @Test
    fun pluginDiff_settingTypeAndAuthFieldChange_areNotIdentical() {
        fun meta(type: SettingType, field: String) = PluginMeta(
            id = "p1",
            version = "1",
            hosts = listOf("example.com"),
            capabilities = listOf("voice.asr"),
            settings = listOf(
                PluginSettingDecl("api_key", SettingType.SECRET, "密钥"),
                PluginSettingDecl("other_key", SettingType.SECRET, "另一密钥"),
                PluginSettingDecl("mode", type, "模式"),
            ),
            authHeaders = listOf(AuthHeaderDecl("Authorization", field, "Bearer ")),
        )
        val diff = PluginContract.diff(
            meta(SettingType.TEXT, "api_key"),
            meta(SettingType.SELECT, "other_key"),
        )
        assertFalse(diff.isIdentical)
        assertEquals(listOf("mode"), diff.settingsChanged)
        assertEquals(listOf("Authorization"), diff.authChanged)
    }

    private fun dnsOf(vararg addresses: InetAddress): SsrfGuardDns =
        SsrfGuardDns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = addresses.toList()
        })

    private fun addr(vararg bytes: Int): InetAddress =
        InetAddress.getByAddress(bytes.map { it.toByte() }.toByteArray())

    @Test
    fun ssrfGuard_blocksCgnatMulticastAndNat64Private() {
        assertThrows(UnknownHostException::class.java) {
            dnsOf(addr(100, 64, 1, 1)).lookup("evil.example.com")
        }
        assertThrows(UnknownHostException::class.java) {
            dnsOf(addr(224, 0, 0, 1)).lookup("evil.example.com")
        }
        // NAT64 64:ff9b::10.0.0.1 内嵌私网 IPv4。
        val nat64 = addr(0, 0x64, 0xff, 0x9b, 0, 0, 0, 0, 0, 0, 0, 0, 10, 0, 0, 1)
        assertThrows(UnknownHostException::class.java) {
            dnsOf(nat64).lookup("evil.example.com")
        }
        assertThrows(UnknownHostException::class.java) {
            dnsOf(addr(192, 0, 2, 1)).lookup("evil.example.com")
        }
    }

    @Test
    fun ssrfGuard_allowsPublicAndFiltersMixed() {
        val public = addr(8, 8, 8, 8)
        assertEquals(listOf(public), dnsOf(public).lookup("ok.example.com"))
        assertEquals(
            listOf(public),
            dnsOf(addr(100, 64, 1, 1), public).lookup("ok.example.com"),
        )
    }

    @Test
    fun rhino_heapGrowthBeyondBudget_isStopped() {
        // 注入 4MiB 小阈值 + 基线前 GC，确定触发：净堆采样
        // （totalMemory-freeMemory 相对基线）在全量套件 JVM 里会被
        // GC 回收基线未回收垃圾抵消——CI 实测原构造保留约 100MB
        // 仍未触发 64MiB 生产阈值（余量仅约 36MB，被回收吃掉）。
        // 小阈值下炸弹保留量约 32MB，为预算 8 倍，且基线经 GC 后
        // 近乎纯活集，回收噪声不可能抵消，触发与否只取决于机制本身。
        RhinoSession.create(maxHeapGrowthBytes = 4L * 1024 * 1024).use { session ->
            System.gc()
            // 对照：预算内小分配（保留约 0.2MB）正常完成，
            // 证明小阈值不是无条件抛错。
            session.eval(
                "var keep=[]; for (var i=0;i<4;i++) {" +
                    " var s=''; for (var j=0;j<5000;j++) s+='0123456789';" +
                    " s.charCodeAt(s.length-1); keep.push(s); }",
                "heap-within-budget",
                30_000L,
            )
            System.gc()
            assertThrows(ScriptBudgetExceeded::class.java) {
                session.eval(
                    "var a=[]; for (var i=0;i<64;i++) {" +
                        " var s=''; for (var j=0;j<50000;j++) s+='0123456789';" +
                        " s.charCodeAt(s.length-1); a.push(s); }",
                    "heap-bomb",
                    30_000L,
                )
            }
        }
    }
}
