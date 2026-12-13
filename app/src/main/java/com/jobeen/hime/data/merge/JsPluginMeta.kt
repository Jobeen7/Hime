// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * JS 工具栏插件 manifest（F16 管理层）。
 *
 * 格式即插件 `register({...})` 自报的 JSON：id／名称／版本／域名／能力／
 * 工具栏应用入口。外来代码的自述不是宿主保证：每一项都要在
 * [JsPluginImportPolicy] 里过一遍再落盘；宿主只做三件事——校验形状、
 * 把声明摆给用户确认、之后按声明执行（联网只允许声明的域名，
 * 设置页只渲染声明的字段）。
 *
 * 域名归一化（小写、去末尾点）与非法域名丢弃计入 [rejectedHosts]；
 * 工具栏插件可以零域名（纯本地变换），只有声明语音能力或声明
 * 联网权限的应用才要求非空域名（见导入策略）。
 */
data class JsPluginMeta(
    val id: String,
    val name: String,
    val version: String,
    /** 已归一化（小写、去掉末尾点）的域名；脚本声明的非法域名已被丢弃。 */
    val hosts: List<String>,
    /** 脚本声明里被判为非法的域名，仅用于向用户解释“为什么域名列表比脚本里写的少”。 */
    val rejectedHosts: List<String>,
    val features: List<JsPluginFeature>,
    val apps: List<JsPluginApp> = emptyList(),
) {
    val voiceAsr: JsPluginFeature? get() = features.firstOrNull { it.type == FEATURE_VOICE_ASR }

    val sampleRate: Int get() = voiceAsr?.sampleRate ?: DEFAULT_SAMPLE_RATE

    val providerId: String get() = PROVIDER_ID_PREFIX + id

    /** 列表与设置页标题用；脚本没给 name 时退回 id。 */
    val displayName: String get() = name.ifBlank { id }

    companion object {
        const val FEATURE_VOICE_ASR = "voice.asr"
        const val FEATURE_TOOLBAR = "toolbar"
        const val PROVIDER_ID_PREFIX = "js:"
        const val DEFAULT_SAMPLE_RATE = 16000

        /**
         * 插件源码上限（256 KiB）。既是单次求值预算，也是“用户导入一个文件”的
         * 合理体积上限——超过它更可能是选错了文件（APK、压缩包），
         * 早点拒绝比求值崩掉好解释。
         */
        const val MAX_SCRIPT_BYTES = 256 * 1024

        /** 域名归一化后可接受的形状：允许 IP 与单段主机名（自建服务常是 http://192.168.x.x:port）。 */
        private val HOST_PATTERN = Regex("^[a-z0-9]([a-z0-9._-]*[a-z0-9])?$")

        /** 插件 id 会成为文件名与注册表 id 的一段，限制字符集避免路径与键名歧义。 */
        private val ID_PATTERN = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")

        fun isValidId(id: String): Boolean = ID_PATTERN.matches(id)

        /**
         * 域名归一化。返回 null 表示这个声明不可用（带端口、带协议、通配符等），
         * 调用方据此把它计入 rejectedHosts 而不是放行。
         */
        fun normalizeHost(raw: String): String? {
            val host = raw.trim().lowercase().trimEnd('.')
            if (host.isEmpty()) return null
            if (!HOST_PATTERN.matches(host)) return null
            return host
        }

        /**
         * 解析 `register({...})` 捕获值的 JSON 文本。
         *
         * 解析失败返回 null（不是空对象）：空对象会被误当成“一个 id 为空的插件”，
         * 而这里要区分“脚本没注册插件”与“返回的东西根本不是 JSON”。
         */
        const val MAX_HOSTS = 32
        private const val MAX_FEATURES = 16
        private const val MAX_APPS = 16
        private const val MAX_TEXT_CHARS = 200
        private const val MAX_HOST_CHARS = 253

        fun parse(json: String): JsPluginMeta? {
            if (json.length > MAX_SCRIPT_BYTES) return null
            val obj = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
            val hostsArray = (obj["hosts"] as? JsonArray).orEmpty()
            if (hostsArray.size > MAX_HOSTS) return null
            val rawHosts = hostsArray.mapNotNull {
                (it as? JsonPrimitive)?.contentOrNull?.takeIf { h -> h.length <= MAX_HOST_CHARS }
            }
            val normalized = LinkedHashSet<String>()
            val rejected = mutableListOf<String>()
            rawHosts.forEach { raw ->
                val host = normalizeHost(raw)
                if (host == null) rejected += raw else normalized += host
            }
            val featuresArray = (obj["features"] as? JsonArray).orEmpty()
            if (featuresArray.size > MAX_FEATURES) return null
            val features = featuresArray.mapNotNull { element ->
                (element as? JsonObject)?.let { feature ->
                    val type = feature["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (type.isBlank()) return@let null
                    JsPluginFeature(
                        type = type.take(MAX_TEXT_CHARS),
                        id = feature["id"]?.jsonPrimitive?.contentOrNull.orEmpty().take(MAX_TEXT_CHARS),
                        label = feature["label"]?.jsonPrimitive?.contentOrNull.orEmpty().take(MAX_TEXT_CHARS),
                        sampleRate = feature["sampleRate"]?.jsonPrimitive?.intOrNull,
                    )
                }
            }
            val appsArray = (obj["apps"] as? JsonArray).orEmpty()
            if (appsArray.size > MAX_APPS) return null
            val apps = runCatching {
                appsArray.map { element ->
                    val app = element.jsonObject
                    val appId = app["id"]?.jsonPrimitive?.content.orEmpty()
                    require(isValidId(appId)) { "Invalid app ID" }
                    val permissions = (app["permissions"] as? JsonArray)
                        .orEmpty().map { it.jsonPrimitive.content }.toSet()
                    require(permissions.all { it in JsPluginApp.PERMISSIONS }) { "Unsupported app permission" }
                    JsPluginApp(
                        id = appId,
                        label = app["label"]?.jsonPrimitive?.content.orEmpty().take(MAX_TEXT_CHARS).ifBlank { appId },
                        permissions = permissions,
                    )
                }.also { require(it.map(JsPluginApp::id).distinct().size == it.size) }
            }.getOrNull() ?: return null
            return JsPluginMeta(
                id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty().trim(),
                name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim().take(MAX_TEXT_CHARS),
                version = obj["version"]?.jsonPrimitive?.contentOrNull.orEmpty().trim().take(MAX_TEXT_CHARS),
                hosts = normalized.toList(),
                rejectedHosts = rejected,
                features = features,
                apps = apps,
            )
        }
    }
}

data class JsPluginFeature(
    /** `voice.asr` 为语音能力；`toolbar` 为工具栏应用能力。 */
    val type: String,
    val id: String,
    val label: String,
    val sampleRate: Int?,
)

/**
 * 一条已导入插件的持久化记录。
 *
 * 只存元信息与来源文件名，**脚本正文单独存文件**：元信息要去重、要列表、
 * 要判断冲突，混在同一个 JSON 里会让每次列表刷新都读一遍几十 KB 的脚本文本。
 */
data class JsPluginRecord(
    val meta: JsPluginMeta,
    /** 用户选择的文件名，只用于界面展示“来源”，不参与路径计算。 */
    val sourceName: String,
    val importedAt: Long,
    /** 内容寻址摘要；null 保持旧版 <id>.js 导入可读。 */
    val scriptDigest: String? = null,
) {
    fun encode(): String = buildJsonObject {
        put("id", meta.id)
        put("name", meta.name)
        put("version", meta.version)
        put("apps", buildJsonArray { meta.apps.forEach { add(it.toJson()) } })
        put("source", sourceName)
        put("importedAt", importedAt)
        scriptDigest?.let { put("scriptDigest", it) }
        put(
            "hosts",
            buildJsonArray { meta.hosts.forEach { add(JsonPrimitive(it)) } },
        )
        put(
            "features",
            buildJsonArray {
                meta.features.forEach { feature ->
                    add(
                        buildJsonObject {
                            put("type", feature.type)
                            put("id", feature.id)
                            put("label", feature.label)
                            feature.sampleRate?.let { put("sampleRate", it) }
                        },
                    )
                }
            },
        )
    }.toString()

    companion object {
        fun decode(json: String): JsPluginRecord? {
            val obj = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
            val meta = JsPluginMeta.parse(json) ?: return null
            val digest = obj["scriptDigest"]?.jsonPrimitive?.contentOrNull
            if (digest != null && !digest.matches(Regex("[0-9a-f]{64}"))) return null
            return JsPluginRecord(
                scriptDigest = digest,
                meta = meta,
                sourceName = obj["source"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                importedAt = obj["importedAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
            )
        }
    }
}

data class JsPluginApp(
    val id: String,
    val label: String,
    val permissions: Set<String>,
) {
    /** 工具栏动作命令：`js.<appId>`。 */
    val command: String get() = "js.$id"

    fun toJson() = buildJsonObject {
        put("id", id)
        put("label", label)
        put("permissions", buildJsonArray {
            permissions.sorted().forEach { add(JsonPrimitive(it)) }
        })
    }

    companion object {
        val PERMISSIONS = setOf(
            "editor.read_selection",
            "editor.read_text",
            "editor.composition",
            "editor.commit",
            "network.request",
            "credentials.list",
        )
    }
}
