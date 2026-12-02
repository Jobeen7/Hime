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
 * JS 插件 manifest（F16 插件目录格式，F16b 预设沿用同一形态）。
 *
 * 字段与校验口径与 F16 卡规定的 manifest 一致：插件在注册调用里自报
 * id／名称／版本／域名／能力／应用入口，宿主只按声明执行——连接只允许
 * 声明的域名，设置页只渲染声明的字段。meta 是外来代码的自述，不是宿主
 * 保证：安装时逐项校验，非法声明直接拒装，不静默丢弃冒充可用。
 * 域名为空表示插件不声明静态域名（例如 llm-assistant：端点由用户在
 * 设置里填写，宿主按实际地址逐项授权）；空 hosts 本身合法，不代表可
 * 任意联网。
 */
data class JsPluginMeta(
    val id: String,
    val name: String,
    val version: String,
    /** 已归一化（小写、去掉末尾点）的域名；脚本声明的非法域名已被丢弃。 */
    val hosts: List<String>,
    /** 脚本声明里被判为非法的域名，仅用于向用户解释域名列表为何变少。 */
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
        const val PROVIDER_ID_PREFIX = "js:"
        const val DEFAULT_SAMPLE_RATE = 16000

        /** 输入法程序的插件源码上限（256 KiB）：超过它更可能是选错了文件，早点拒绝比求值崩掉好解释。 */
        const val MAX_SCRIPT_BYTES = 256 * 1024

        /** 域名归一化后可接受的形状：允许 IP 与单段主机名（自建服务常是 http://192.168.x.x:port）。 */
        private val HOST_PATTERN = Regex("^[a-z0-9]([a-z0-9._-]*[a-z0-9])?$")

        /** 插件 id 会成为偏好键与注册表 id 的一段，限制字符集避免路径与键名歧义。 */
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
         * 解析 manifest JSON。解析失败或结构非法返回 null（不是空对象）：
         * 空对象会被误当成「一个 id 为空的插件」，这里要区分「脚本没注册
         * 插件」与「返回的东西根本不是合法 manifest」。非法应用 id 或
         * 未知权限同样返回 null，不抛异常。
         */
        fun parse(json: String): JsPluginMeta? {
            val obj = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
            val rawHosts = (obj["hosts"] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonPrimitive)?.contentOrNull
            }
            val normalized = LinkedHashSet<String>()
            val rejected = mutableListOf<String>()
            rawHosts.forEach { raw ->
                val host = normalizeHost(raw)
                if (host == null) rejected += raw else normalized += host
            }
            val features = (obj["features"] as? JsonArray).orEmpty().mapNotNull { element ->
                (element as? JsonObject)?.let { feature ->
                    val type = feature["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (type.isBlank()) return@let null
                    JsPluginFeature(
                        type = type,
                        id = feature["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        label = feature["label"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        sampleRate = feature["sampleRate"]?.jsonPrimitive?.intOrNull,
                    )
                }
            }
            val apps = (obj["apps"] as? JsonArray).orEmpty().map { element ->
                val app = runCatching { element.jsonObject }.getOrNull() ?: return null
                val appId = app["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (!isValidId(appId)) return null
                val permissions = (app["permissions"] as? JsonArray)
                    .orEmpty().map { runCatching { it.jsonPrimitive.content }.getOrNull() ?: return null }.toSet()
                if (permissions.any { it !in JsPluginApp.PERMISSIONS }) return null
                JsPluginApp(
                    id = appId,
                    label = app["label"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { appId },
                    permissions = permissions,
                )
            }
            if (apps.map { it.id }.distinct().size != apps.size) return null
            return JsPluginMeta(
                id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty().trim(),
                name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim(),
                version = obj["version"]?.jsonPrimitive?.contentOrNull.orEmpty().trim(),
                hosts = normalized.toList(),
                rejectedHosts = rejected,
                features = features,
                apps = apps,
            )
        }
    }
}

data class JsPluginFeature(
    /** `voice.asr` 是当前唯一被支持的 feature 类型。 */
    val type: String,
    val id: String,
    val label: String,
    val sampleRate: Int?,
)

/**
 * 一条已安装插件的持久化记录。
 *
 * 只存元信息与来源文件名，**脚本正文单独存文件**：元信息要去重、要列表、
 * 要判断冲突，混在同一个 JSON 里会让每次列表刷新都读一遍几十 KB 的脚本文本。
 */
data class JsPluginRecord(
    val meta: JsPluginMeta,
    /** 来源文件名，只用于界面展示「来源」，不参与路径计算。 */
    val sourceName: String,
    /** 安装时间戳；内置预设为 0（种子安装，不区分用户导入时间）。 */
    val importedAt: Long,
    /** Content-addressed script；内置预设恒有值（脚本字节的 SHA-256）。 */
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
    /** 工具栏命令名：插件应用以 `js.<appId>` 挂进工具栏动作。 */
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
