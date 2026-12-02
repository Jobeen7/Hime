// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import android.content.SharedPreferences
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * C14 Hosts 下载：映射解析 + 源文件下载 + 失败诚实报错。
 * 下载用 JDK 内置 HttpServer（不新增 MockWebServer 依赖）。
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

    /** HttpServer 不是 Closeable：测试内用 try-finally 停服务。 */
    private suspend fun <R> HttpServer.useServer(block: suspend (HttpServer) -> R): R {
        try {
            return block(this)
        } finally {
            stop(0)
        }
    }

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
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).useServer { server ->
            server.createContext("/hosts") { exchange ->
                val bytes = body.toByteArray()
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()
            val url = "http://127.0.0.1:${server.address.port}/hosts"
            val count = UpdateHosts.updateHostsMappingFromUrl(
                OkHttpClient(),
                prefs,
                url,
                HostsConfig(sourceUrl = url),
            )
            assertEquals(2, count)
            val saved = UpdateHosts.loadConfig(prefs)
            assertEquals(listOf("1.2.3.4"), saved.mapping["github.com"])
            assertTrue(saved.updatedAt > 0L)
        }
    }

    @Test
    fun updateHostsMapping_httpErrorIsHonestFailure() = runBlocking {
        val prefs = FakePrefs()
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).useServer { server ->
            server.createContext("/hosts") { exchange ->
                exchange.sendResponseHeaders(404, -1)
                exchange.responseBody.close()
            }
            server.start()
            val url = "http://127.0.0.1:${server.address.port}/hosts"
            try {
                UpdateHosts.updateHostsMappingFromUrl(
                    OkHttpClient(),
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
