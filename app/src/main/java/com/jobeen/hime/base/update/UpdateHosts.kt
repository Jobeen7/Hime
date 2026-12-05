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
import java.io.ByteArrayOutputStream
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

    /** Hosts 源文件上限 1MB：源站失控或被投毒时不无界入内存。 */
    internal const val MAX_HOSTS_BYTES = 1L * 1024 * 1024

    /** 映射域名条数上限：1MB 源文件也装不下无限多域名。 */
    internal const val MAX_HOSTS_ENTRIES = 10_000

    /**
     * Hosts 文本解析（纯函数）：每行 `IP 域名 [域名...]`，`#` 后为
     * 注释；空行与不足两段的行跳过；同一域名多 IP 去重保留。
     * 首段必须是 IPv4/IPv6 字面量，非字面量整行丢弃——否则
     * 落盘的值会在 DNS 查询时被当成主机名再解析一次。
     */
    fun parseHostsMapping(content: String): Map<String, List<String>> {
        val map = linkedMapOf<String, MutableList<String>>()
        var droppedNonIp = 0
        content.lineSequence().forEach { line ->
            val stripped = line.substringBefore('#').trim()
            if (stripped.isBlank()) return@forEach
            val parts = stripped.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.size < 2) return@forEach
            val ip = parts[0]
            if (!isIpLiteral(ip)) {
                droppedNonIp++
                return@forEach
            }
            parts.drop(1).forEach { host ->
                if (map.size >= MAX_HOSTS_ENTRIES && host !in map) return@forEach
                val list = map.getOrPut(host) { mutableListOf() }
                if (ip !in list) list += ip
            }
        }
        if (droppedNonIp > 0) {
            Timber.w("Hosts 映射丢弃 %d 行非 IP 字面量首段", droppedNonIp)
        }
        return map
    }

    /** 纯语法校验，绝不走 DNS：字面量才算 IP，主机名一律不算。 */
    internal fun isIpLiteral(value: String): Boolean =
        if (':' in value) isIpv6Literal(value) else isIpv4Literal(value)

    private fun isIpv4Literal(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { p ->
            p.isNotEmpty() && p.length <= 3 && p.all { it in '0'..'9' } &&
                // 前导 0 会被解析器当八进制，"01.2.3.4" 不是十进制 IP
                (p.length == 1 || p[0] != '0') && p.toInt() <= 255
        }
    }

    private fun isIpv6Literal(value: String): Boolean {
        // 区域标识（%eth0）不参与校验
        val s = value.substringBefore('%')
        if (s.isEmpty() || s.count { it == ':' } == 0) return false
        // 末段内嵌 IPv4（如 ::ffff:1.2.3.4）占两组
        var v4Groups = 0
        var body = s
        if ('.' in s) {
            val lastColon = s.lastIndexOf(':')
            if (lastColon < 0 || !isIpv4Literal(s.substring(lastColon + 1))) return false
            v4Groups = 2
            body = s.substring(0, lastColon)
            if (body.isEmpty()) return false
        }
        val doubleColon = body.indexOf("::")
        if (doubleColon >= 0 && body.indexOf("::", doubleColon + 2) >= 0) return false
        fun groups(part: String): List<String>? {
            if (part.isEmpty()) return emptyList()
            val g = part.split(':')
            if (g.any { it.isEmpty() || it.length > 4 || !it.all { c -> c.isDigit() || c in 'a'..'f' || c in 'A'..'F' } }) {
                return null
            }
            return g
        }
        val head = if (doubleColon >= 0) body.substring(0, doubleColon) else body
        val tail = if (doubleColon >= 0) body.substring(doubleColon + 2) else null
        val headGroups = groups(head) ?: return false
        val tailGroups = if (tail == null) emptyList() else groups(tail) ?: return false
        val total = headGroups.size + tailGroups.size + v4Groups
        return if (doubleColon >= 0) total <= 7 else total == 8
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
            val body = response.body ?: throw IOException("Hosts 源响应体为空")
            val text = readBoundedBody(body)
            val mapping = parseHostsMapping(text)
            // 落盘前再验一次：解析层已拦非字面量，这里是最后一道关，
            // 旧版已落盘的脏映射也进不了新配置。
            val clean = mapping.mapValues { (_, ips) -> ips.filter(::isIpLiteral) }
                .filterValues { it.isNotEmpty() }
            saveConfig(
                prefs,
                config.copy(mapping = clean, updatedAt = System.currentTimeMillis()),
            )
            clean.size
        }
    }

    /** 流式有界读：超 [MAX_HOSTS_BYTES] 即抛错，不整包无界入内存。 */
    private fun readBoundedBody(body: okhttp3.ResponseBody): String {
        if (body.contentLength() > MAX_HOSTS_BYTES) {
            throw IOException("Hosts 源文件过大：超过 1MB 上限")
        }
        val out = ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buf = ByteArray(8 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_HOSTS_BYTES) {
                    throw IOException("Hosts 源文件过大：超过 1MB 上限")
                }
                out.write(buf, 0, n)
            }
        }
        return out.toString(Charsets.UTF_8.name())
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
            // 只认 IP 字面量：旧配置里残留的主机名不得再走系统 DNS，
            // 无有效字面量时直接回落系统解析。
            val configured = mapping[hostname].orEmpty().filter(UpdateHosts::isIpLiteral)
            if (configured.isEmpty()) {
                return Dns.SYSTEM.lookup(hostname)
            }
            val resolved = configured.mapNotNull { ip ->
                runCatching { InetAddress.getByName(ip) }.getOrNull()
            }
            return resolved.ifEmpty { Dns.SYSTEM.lookup(hostname) }
        }
    }
}
