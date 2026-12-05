// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import android.content.SharedPreferences
import androidx.core.content.edit
import com.jobeen.hime.base.net.HttpClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Hosts 下载（C14）：方案更新用的自定义 Hosts 映射。
 *
 * Hosts 实现（配置模型 + 映射解析 + 自定义 DNS + 源文件下载），
 * Hime 原生命名；只管方案/数据
 * 更新的域名解析，不碰应用自身版本更新（D07）。
 *
 * 失败必须诚实：源地址非 https、源站 HTTP 失败、响应体为空
 * 时一律抛 [IOException] 带明文原因，调用方（设置页）原样
 * 展示，不静默回落、不谎报成功。源文件本身只走 HTTPS 下载，
 * 它改写的是更新下载的 DNS，绝不能明文传输。
 *
 * WorkManager 后台下载件（HostsDownloadWorker /
 * HostsDownloads / DownloadPublisher）不移植：那是把整包
 * 发布到系统下载目录的 APK 下载通道，与 D07 的应用版本下载
 * 重叠；Hime 无 WorkManager 依赖，本项的 Hosts 映射只影响
 * OkHttp 的 DNS 解析，不新增依赖、不另建下载通道。
 * 大文件断点续传见 [ResumableDownload]。
 */
@Serializable
data class HostsConfig(
    @SerialName("source_url") val sourceUrl: String = "",
    @SerialName("enabled") val enabled: Boolean = false,
    @SerialName("mapping") val mapping: Map<String, List<String>> = emptyMap(),
    @SerialName("updated_at") val updatedAt: Long = 0L,
)

object UpdateHosts {

    internal const val KEY_HOSTS_CONFIG = "update_hosts_config_v1"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Hosts 源文件下载专用 client：只读源文件本身，不走它要改写的映射。 */
    private val fetchClient: OkHttpClient by lazy {
        HttpClientFactory.noSslDowngrade()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    internal fun encodeConfig(config: HostsConfig): String = json.encodeToString(config)

    internal fun decodeConfig(raw: String): HostsConfig {
        if (raw.isBlank()) return HostsConfig()
        return try {
            json.decodeFromString<HostsConfig>(raw)
        } catch (t: Throwable) {
            Timber.w(t, "Failed to parse hosts config preference")
            HostsConfig()
        }
    }

    fun loadConfig(prefs: SharedPreferences): HostsConfig =
        decodeConfig(prefs.getString(KEY_HOSTS_CONFIG, null).orEmpty())

    fun saveConfig(prefs: SharedPreferences, config: HostsConfig) {
        prefs.edit { putString(KEY_HOSTS_CONFIG, encodeConfig(config)) }
    }

    /**
     * 开关与源地址一次写清，至多让下次更新检查重查一次：
     * 无变化时 no-op，离开设置页不反复使更新缓存失效。
     * 空源地址不覆盖已存源地址。
     */
    fun saveHostsSettings(prefs: SharedPreferences, enabled: Boolean, sourceUrl: String) {
        val config = loadConfig(prefs)
        val trimmed = sourceUrl.trim()
        val newSource = if (trimmed.isEmpty()) config.sourceUrl else trimmed
        if (enabled == config.enabled && newSource == config.sourceUrl) return
        saveConfig(prefs, config.copy(enabled = enabled, sourceUrl = newSource))
    }

    /**
     * Hosts 文本解析（纯函数）：每行 `IP 域名 [域名...]`，`#` 后为
     * 注释；空行与不足两段的行跳过；同一域名多 IP 去重保留。
     */
    fun parseHostsMapping(content: String): Map<String, List<String>> {
        val map = linkedMapOf<String, MutableList<String>>()
        content.lineSequence().forEach { line ->
            val stripped = line.substringBefore('#').trim()
            if (stripped.isBlank()) return@forEach
            val parts = stripped.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.size < 2) return@forEach
            val ip = parts[0]
            parts.drop(1).forEach { host ->
                val list = map.getOrPut(host) { mutableListOf() }
                if (ip !in list) list += ip
            }
        }
        return map
    }

    /**
     * 从源地址下载 Hosts 映射并落盘，返回映射的域名条数。
     * 失败一律抛 [IOException]（调用方诚实展示）：
     * 非 https 源地址、HTTP 非 2xx、空响应体。
     * 本函数只读源文件，不读映射本身的 DNS 覆盖。
     */
    suspend fun updateHostsMapping(prefs: SharedPreferences): Int =
        updateHostsMapping(fetchClient, prefs)

    internal suspend fun updateHostsMapping(
        client: OkHttpClient,
        prefs: SharedPreferences,
    ): Int {
        val config = loadConfig(prefs)
        if (!config.sourceUrl.trim().startsWith("https://")) {
            throw IOException("Hosts 源地址须为 https:// 开头")
        }
        return updateHostsMappingFromUrl(client, prefs, config.sourceUrl.trim(), config)
    }

    /**
     * 下载并落盘的内部入口：[sourceUrl] 由调用方保证已校验
     * （生产入口是上面的 https 强校验；单测用本地 http 源）。
     */
    internal suspend fun updateHostsMappingFromUrl(
        client: OkHttpClient,
        prefs: SharedPreferences,
        sourceUrl: String,
        config: HostsConfig = loadConfig(prefs),
    ): Int = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(sourceUrl)
            .addHeader("User-Agent", "hime-update")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Hosts 源请求失败：HTTP ${response.code}")
            }
            val body = response.body?.string()
                ?: throw IOException("Hosts 源响应体为空")
            val mapping = parseHostsMapping(body)
            saveConfig(
                prefs,
                config.copy(mapping = mapping, updatedAt = System.currentTimeMillis()),
            )
            mapping.size
        }
    }

    /** 映射为空时直接复用原 client，不为此重建连接池与调度器。 */
    fun clientWithHosts(base: OkHttpClient, mapping: Map<String, List<String>>): OkHttpClient {
        if (mapping.isEmpty()) return base
        return base.newBuilder().dns(HostsDns(mapping)).build()
    }

    /** 按当前配置（仅启用时）给更新 client 换上 Hosts DNS。 */
    fun httpClientWithConfiguredHosts(base: OkHttpClient, prefs: SharedPreferences): OkHttpClient {
        val config = loadConfig(prefs)
        val mapping = if (config.enabled) config.mapping else emptyMap()
        return clientWithHosts(base, mapping)
    }

    private class HostsDns(
        private val mapping: Map<String, List<String>>,
    ) : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val configured = mapping[hostname].orEmpty()
            if (configured.isEmpty()) {
                return Dns.SYSTEM.lookup(hostname)
            }
            return configured.map { ip -> InetAddress.getByName(ip) }
        }
    }
}
