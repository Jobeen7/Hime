// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import android.content.SharedPreferences
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * C14 Hosts 下载：映射解析 + 源文件下载 + 失败诚实报错。
 * 源站用 OkHttp 拦截器伪造（本沙箱禁直连 TCP，127.0.0.1 的
 * HttpServer 会被出口代理拦截，不可用真 socket）。
 */
class UpdateHostsTest {

    // ---- 内存版 SharedPreferences（JUnit-only、无 Robolectric/Mockito） ----

    private class FakePrefs : SharedPreferences {
        val values = mutableMapOf<String, Any?>()
        override fun getAll(): Map<String, *> = values.toMap()
        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
            @Suppress("UNCHECKED_CAST") (values[key] as? Set<String> ?: defValues)
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long =
            values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float =
            values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = key in values
        override fun edit(): SharedPreferences.Editor = FakeEditor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = Unit

        private inner class FakeEditor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var cleared = false
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: Set<String>?) = apply { pending[k] = v }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { cleared = true; pending.clear() }
            override fun commit(): Boolean {
                if (cleared) values.clear()
                for ((k, v) in pending) {
                    if (v == null) values.remove(k) else values[k] = v
                }
                return true
            }
            override fun apply() {
                commit()
            }
        }
    }

    /** 伪造源站：指定状态码与响应体，不走真 socket。 */
    private fun fakeClient(status: Int, body: String): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(status).message(if (status == 200) "OK" else "Not Found")
                .body(body.toByteArray().toResponseBody("text/plain".toMediaType()))
                .build()
        }.build()

    @Test
    fun parseHostsMapping_skipsCommentsBlanksAndMalformedLines() {
        val content = """
            # 注释行
            127.0.0.1 localhost

            1.2.3.4 github.com api.github.com # 行尾注释
            5.6.7.8 github.com
            只有一段
            9.9.9.9  single.example
        """.trimIndent()
        val mapping = UpdateHosts.parseHostsMapping(content)
        assertEquals(listOf("127.0.0.1"), mapping["localhost"])
        assertEquals(listOf("1.2.3.4", "5.6.7.8"), mapping["github.com"])
        assertEquals(listOf("1.2.3.4"), mapping["api.github.com"])
        assertEquals(listOf("9.9.9.9"), mapping["single.example"])
        assertTrue("只有一段" !in mapping)
    }

    @Test
    fun parseHostsMapping_dropsNonIpLiteralFirstSegment() {
        val content = """
            evil.example github.com
            999.1.1.1 bad1.example
            0x7f.0.0.1 bad2.example
            2130706433 bad3.example
            01.2.3.4 bad4.example
            1.2.3.4 ok.example
            ::1 v6.example
            2001:db8::1 v6b.example
            ::ffff:1.2.3.4 v6c.example
        """.trimIndent()
        val mapping = UpdateHosts.parseHostsMapping(content)
        assertEquals(listOf("1.2.3.4"), mapping["ok.example"])
        assertEquals(listOf("::1"), mapping["v6.example"])
        assertEquals(listOf("2001:db8::1"), mapping["v6b.example"])
        assertEquals(listOf("::ffff:1.2.3.4"), mapping["v6c.example"])
        assertTrue("github.com" !in mapping)
        assertTrue("bad1.example" !in mapping)
        assertTrue("bad2.example" !in mapping)
        assertTrue("bad3.example" !in mapping)
        assertTrue("bad4.example" !in mapping)
    }

    @Test
    fun isIpLiteral_rejectsMalformedIpv6() {
        assertTrue(UpdateHosts.isIpLiteral("::"))
        assertTrue(UpdateHosts.isIpLiteral("1::"))
        assertTrue(UpdateHosts.isIpLiteral("1:2:3:4:5:6:7:8"))
        assertTrue(!UpdateHosts.isIpLiteral("1::2::3"))
        assertTrue(!UpdateHosts.isIpLiteral("12345::"))
        assertTrue(!UpdateHosts.isIpLiteral("1:2:3:4:5:6:7"))
        assertTrue(!UpdateHosts.isIpLiteral("1:2:3:4:5:6:7:8:9"))
        assertTrue(!UpdateHosts.isIpLiteral("::ffff:999.1.1.1"))
        assertTrue(!UpdateHosts.isIpLiteral("example.com"))
        assertTrue(!UpdateHosts.isIpLiteral(""))
    }

    @Test
    fun parseHostsMapping_capsEntriesAtLimit() {
        val content = buildString {
            repeat(UpdateHosts.MAX_HOSTS_ENTRIES + 500) { i ->
                append("1.2.3.4 host$i.example\n")
            }
        }
        assertEquals(UpdateHosts.MAX_HOSTS_ENTRIES, UpdateHosts.parseHostsMapping(content).size)
    }

    @Test
    fun updateHostsMapping_dropsHostnameValuesBeforePersist() = runBlocking {
        val prefs = FakePrefs()
        val body = "evil.example github.com\n1.2.3.4 ok.example\n"
        val url = "http://127.0.0.1/hosts"
        val count = UpdateHosts.updateHostsMappingFromUrl(
            fakeClient(200, body),
            prefs,
            url,
            HostsConfig(sourceUrl = url),
        )
        assertEquals(1, count)
        val saved = UpdateHosts.loadConfig(prefs)
        assertTrue("github.com" !in saved.mapping)
        assertEquals(listOf("1.2.3.4"), saved.mapping["ok.example"])
    }

    @Test
    fun updateHostsMapping_oversizedBodyThrows() = runBlocking {
        val prefs = FakePrefs()
        val body = "1.2.3.4 host.example\n".repeat(60_000) // 约 1.3MB，超 1MB 上限
        val url = "http://127.0.0.1/hosts"
        try {
            UpdateHosts.updateHostsMappingFromUrl(
                fakeClient(200, body),
                prefs,
                url,
                HostsConfig(sourceUrl = url),
            )
            fail("超 1MB 的源文件必须抛错，不许无界整读")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("1MB"))
        }
        assertTrue(UpdateHosts.loadConfig(prefs).mapping.isEmpty())
    }

    @Test
    fun hostsDns_lookupIgnoresNonLiteralValues() {
        val base = OkHttpClient()
        val client = UpdateHosts.clientWithHosts(
            base,
            mapOf("example.com" to listOf("bad-hostname", "1.2.3.4")),
        )
        val resolved = client.dns.lookup("example.com")
        assertEquals(listOf("1.2.3.4"), resolved.map { it.hostAddress })
    }

    @Test
    fun parseHostsMapping_deduplicatesSameIp() {
        val mapping = UpdateHosts.parseHostsMapping(
            "1.1.1.1 example.com\n1.1.1.1 example.com\n",
        )
        assertEquals(listOf("1.1.1.1"), mapping["example.com"])
    }

    @Test
    fun configRoundTripThroughJson() {
        val config = HostsConfig(
            sourceUrl = "https://mirror.example/hosts",
            enabled = true,
            mapping = mapOf("github.com" to listOf("1.2.3.4")),
            updatedAt = 123L,
        )
        assertEquals(config, UpdateHosts.decodeConfig(UpdateHosts.encodeConfig(config)))
    }

    @Test
    fun corruptConfigDecodesToDefaultRatherThanThrow() {
        assertEquals(HostsConfig(), UpdateHosts.decodeConfig("{not json"))
        assertEquals(HostsConfig(), UpdateHosts.decodeConfig(""))
    }

    @Test
    fun updateHostsMapping_fetchesAndPersistsMapping() = runBlocking {
        val prefs = FakePrefs()
        val body = "1.2.3.4 github.com\n5.6.7.8 api.github.com\n"
        val url = "http://127.0.0.1/hosts"
        val count = UpdateHosts.updateHostsMappingFromUrl(
            fakeClient(200, body),
            prefs,
            url,
            HostsConfig(sourceUrl = url),
        )
        assertEquals(2, count)
        val saved = UpdateHosts.loadConfig(prefs)
        assertEquals(listOf("1.2.3.4"), saved.mapping["github.com"])
        assertTrue(saved.updatedAt > 0L)
    }

    @Test
    fun updateHostsMapping_httpErrorIsHonestFailure() = runBlocking {
        val prefs = FakePrefs()
        val url = "http://127.0.0.1/hosts"
        try {
            UpdateHosts.updateHostsMappingFromUrl(
                fakeClient(404, ""),
                prefs,
                url,
                HostsConfig(sourceUrl = url),
            )
            fail("HTTP 404 必须抛错、不许静默当成功")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("404"))
        }
        assertTrue(UpdateHosts.loadConfig(prefs).mapping.isEmpty())
    }

    @Test
    fun updateHostsMapping_nonHttpsSourceIsRefused() = runBlocking {
        val prefs = FakePrefs()
        UpdateHosts.saveConfig(
            prefs,
            HostsConfig(sourceUrl = "http://mirror.example/hosts"),
        )
        try {
            UpdateHosts.updateHostsMapping(OkHttpClient(), prefs)
            fail("http 源地址必须被拒，不许明文下载改写 DNS 的映射")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("https"))
        }
    }
}
