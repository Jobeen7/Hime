// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 插件 `describe()` 声明出来的一项设置。
 *
 * 纯数据，不依赖 Android：设置界面按它渲染控件，会话启动时按它合并用户
 * 已保存的值拼成插件运行的入参。两者共用同一份声明，才不会出现
 * “设置页改了但运行没生效”。
 */
data class JsPluginField(
    /** text / secret / select / switch / number */
    val kind: String,
    val key: String,
    val label: String,
    val description: String,
    val defaultValue: String,
    val options: List<JsPluginFieldOption> = emptyList(),
    val allowCustom: Boolean = false,
    val visibleWhen: JsonObject? = null,
) {
    val isSecret: Boolean get() = kind == KIND_SECRET

    companion object {
        const val KIND_TEXT = "text"
        const val KIND_SECRET = "secret"
        const val KIND_SELECT = "select"
        const val KIND_SWITCH = "switch"
        const val KIND_NUMBER = "number"
    }
}

data class JsPluginFieldOption(val label: String, val value: String)

object JsPluginFields {

    /**
     * 解析 `describe()` 返回的声明数组。
     *
     * 容错优先：插件是第三方代码，出现不认识的 kind、缺字段、非数组时宁可跳过该项，
     * 也不让整页设置崩掉——设置页打不开的插件等于不可用。
     */
    const val MAX_FIELDS = 64
    private const val MAX_OPTIONS = 64
    private const val MAX_JSON_CHARS = 256 * 1024
    private const val MAX_KEY_CHARS = 64
    private const val MAX_TEXT_CHARS = 1000
    private const val MAX_VISIBLE_DEPTH = 8
    private val KEY_PATTERN = Regex("^[A-Za-z0-9][A-Za-z0-9._-]*$")

    fun parse(json: String): List<JsPluginField> {
        if (json.length > MAX_JSON_CHARS) return emptyList()
        val array = runCatching { Json.parseToJsonElement(json).jsonArray }.getOrNull() ?: return emptyList()
        val seen = HashSet<String>()
        return array.take(MAX_FIELDS).mapNotNull { element ->
            (element as? JsonObject)?.let(::parseField)?.takeIf { seen.add(it.key) }
        }
    }

    private fun parseField(obj: JsonObject): JsPluginField? {
        // key 字符集受限：它进存储键与运行入参，冒号等分隔符会串键。
        val key = obj["key"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.length <= MAX_KEY_CHARS && KEY_PATTERN.matches(it) } ?: return null
        val kind = obj["kind"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val options = (obj["options"] as? JsonArray)?.take(MAX_OPTIONS)?.mapNotNull { element ->
            (element as? JsonObject)?.let { option ->
                val value = option["value"]?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.length <= MAX_TEXT_CHARS } ?: return@let null
                val label = (option["label"]?.jsonPrimitive?.contentOrNull ?: value).take(MAX_TEXT_CHARS)
                JsPluginFieldOption(label, value)
            }
        }.orEmpty()
        return JsPluginField(
            kind = kind,
            key = key,
            label = (obj["label"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: key)
                .take(MAX_TEXT_CHARS),
            description = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty().take(MAX_TEXT_CHARS),
            defaultValue = obj["default"]?.jsonPrimitive?.contentOrNull.orEmpty().take(MAX_TEXT_CHARS),
            options = options,
            allowCustom = obj["allowCustom"]?.jsonPrimitive?.booleanOrNull == true,
            visibleWhen = obj["visibleWhen"] as? JsonObject,
        )
    }

    /** 汇总显示用：单选用本地化选项名，不用机器值；未知值回落原文，不让旧值消失。 */
    fun displayValue(field: JsPluginField, value: String?): String {
        val raw = value.orEmpty()
        return field.options.firstOrNull { it.value == raw }?.label ?: raw
    }

    /** 递归判断 `visibleWhen`：`{key,value}` 与 `{all:[...]}` 两种形态。 */
    fun isVisible(field: JsPluginField, values: Map<String, String>): Boolean =
        matches(field.visibleWhen, values)

    private fun matches(condition: JsonObject?, values: Map<String, String>, depth: Int = 0): Boolean {
        if (condition == null) return true
        if (depth > MAX_VISIBLE_DEPTH) return true
        val all = condition["all"]
        if (all is JsonArray) {
            return all.take(MAX_FIELDS).all { element -> matches(element as? JsonObject, values, depth + 1) }
        }
        val key = condition["key"]?.jsonPrimitive?.contentOrNull ?: return true
        val expected = condition["value"]?.jsonPrimitive?.contentOrNull ?: return true
        // 取不到被依赖的值时保持可见：藏起一个用户根本没法让它出现的设置，
        // 比多显示一项更难排查（例如依赖的是密钥字段，值永不下发）。
        val actual = values[key] ?: return true
        return actual == expected
    }

    /**
     * 把已保存的值与声明默认值合并成“当前值”视图。
     *
     * 只收普通项：密钥绝不进入这份 map，也就绝不会被塞进插件运行入参——
     * 插件拿到的只有联网时按字段名取用的凭证，值由宿主在建立连接时注入。
     */
    fun currentValues(fields: List<JsPluginField>, stored: Map<String, String>): Map<String, String> {
        val values = LinkedHashMap<String, String>(fields.size)
        fields.forEach { field ->
            if (field.isSecret) return@forEach
            values[field.key] = stored[field.key] ?: field.defaultValue
        }
        return values
    }
}
