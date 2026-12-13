// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.ai

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.ai.SseParser
import com.jobeen.hime.data.merge.Assistant
import com.jobeen.hime.skin.image.SkinImageStoreLogic
import com.jobeen.hime.skin.model.KeyStyleRole
import com.jobeen.hime.skin.model.SkinStyle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * §3.2-2 AI 主题助手协议层（纯函数，可 JVM 单测）：
 * 快照 → 提示词 → 非流式生成 → extractJson → 白名单解析 → 补丁。
 *
 * 只取 THEME 模式的机制：Hime 没有自定义键盘编辑器，CUSTOM 模式
 * 不移植；THEME 模式的字段表翻译成 Hime 模型（[SkinStyle] 10 个
 * 编辑器角色 + [ThemeDraft] 补丁键名），不照搬来源 snake_case 字段。
 *
 * 隐私边界：快照只含外观参数 + 按键 label/binding（前 80 个），
 * 不含输入内容、候选词、剪贴板、词典内容。
 */
object AiThemeAssist {
    const val MAX_REQUEST = 2000
    const val MAX_TOKENS = 1800
    const val TEMPERATURE = 0.2
    const val MAX_KEYS = 80
    const val MAX_CHANGES = 14
    const val MAX_WARNINGS = 8
    const val MAX_USER_MESSAGE_CHARS = 16000

    /** 快照里的单键（坐标寻址，与单键补丁同一口径；binding 是绑定名，不是输入内容）。 */
    data class SnapshotKey(
        val layoutId: String,
        val row: Int,
        val column: Int,
        val label: String,
        val binding: String,
    )

    /**
     * System prompt（Hime 版终稿）：只列 Hime 实际可改的字段。
     * Hime 无键盘高度/候选栏高度等字段，提示词里不列没有的字段；
     * 单键寻址是 (布局，行，列) 坐标，不是名字匹配。
     */
    val SYSTEM_PROMPT: String = """
        你是 Hime 输入法的主题助手。根据当前外观快照和用户需求，输出一个 JSON 主题补丁。
        只输出 JSON，不要解释。JSON 结构：
        {"summary":"一句话中文说明","colors":{角色名:"#RRGGBB"},"darkColors":{角色名:"#RRGGBB"},"backgroundColor":"#RRGGBB 或 null","backgroundImage":"资产 id 或 null","keySizeSp":数字,"cornerRadiusDp":数字,"keyBorderWidthDp":数字,"shadowDp":数字,"shadowDyDp":数字,"keyHMarginDp":数字,"keyVMarginDp":数字,"keyPatches":{布局名:{"行:列":{单键字段:"值"}}}}
        可改的颜色角色（只能用这 12 个）：panel、key、control、accent、text、secondaryText、accentText、pressed、selected、border、specialKeyText、candidateText。
        colors 改当前配色槽，darkColors 改深色槽；只改当前槽（快照 schemeId 所示），另一槽保持不变，不要把两槽写成一样。
        数值范围：keySizeSp 16-28，cornerRadiusDp 0-16，keyBorderWidthDp 0-2，shadowDp 0-8，shadowDyDp 0-4，keyHMarginDp 0-6，keyVMarginDp 0-6；越界值会被忽略。
        单键字段（只能用这些）：face、pressed、text、altText、border、icon、pressedBorder、lowerEdge、pressedLowerEdge、pressedText；值是颜色串。
        keyPatches 只改快照 keys 里列出的键，按"行:列"定位；不要编造快照里没有的键。
        不在上面列表里的字段一律不要写。颜色用 #RRGGBB 或 #AARRGGBB 大写。
    """.trimIndent()

    /** 当前外观快照 JSON：仅外观参数 + 按键 label/binding（上限 80 个）。 */
    fun buildSnapshotJson(
        themeId: String,
        schemeId: String,
        style: SkinStyle,
        keys: List<SnapshotKey>,
    ): String {
        val obj = buildJsonObject {
            put("themeId", themeId)
            put("schemeId", schemeId)
            put("colors", buildJsonObject {
                for ((k, v) in style.colors) put(k, v)
            })
            put("darkColors", buildJsonObject {
                for ((k, v) in style.darkColors) put(k, v)
            })
            style.backgroundColor?.let { put("backgroundColor", it) }
            style.backgroundImage?.let { put("backgroundImage", it) }
            style.typography.keySize?.let { put("keySizeSp", it) }
            style.keycap.cornerRadius?.let { put("cornerRadiusDp", it) }
            style.keycap.borderWidth?.let { put("keyBorderWidthDp", it) }
            style.keycap.shadowDp?.let { put("shadowDp", it) }
            style.keycap.shadowDyDp?.let { put("shadowDyDp", it) }
            style.spacing.visualInsetX?.let { put("keyHMarginDp", it) }
            style.spacing.visualInsetY?.let { put("keyVMarginDp", it) }
            put("keys", buildJsonArray {
                for (key in keys.take(MAX_KEYS)) {
                    add(buildJsonObject {
                        put("layout", key.layoutId)
                        put("row", key.row)
                        put("column", key.column)
                        put("label", key.label)
                        put("binding", key.binding)
                    })
                }
            })
        }
        return Json.encodeToString(JsonObject.serializer(), obj)
    }

    /** User 消息：快照 + 用户一句话需求（需求原文只进 user 消息，不进可执行位置）。 */
    fun userMessage(snapshotJson: String, request: String): String =
        "当前外观快照（只含外观参数与按键 label/binding，不含输入内容）：\n" +
            snapshotJson + "\n\n用户需求：" + request.trim()

    /** JSON 抽取结果。 */
    sealed interface ExtractResult {
        data class Ok(val value: JsonObject) : ExtractResult
        data class Fail(val reason: String) : ExtractResult
    }

    /**
     * 从模型回复里抠出第一个配平的 JSON 对象：
     * 去 `<think>` 块、容忍围栏代码块与前后叙述、字符串内括号不误判。
     */
    fun extractJson(raw: String): ExtractResult {
        val withoutThink = raw.replace(Regex("(?s)<think>.*?</think>"), "")
        val start = withoutThink.indexOf('{')
        if (start < 0) return ExtractResult.Fail("no_json")
        var depth = 0
        var inString = false
        var escaped = false
        var i = start
        while (i < withoutThink.length) {
            val c = withoutThink[i]
            if (inString) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inString = false
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            val text = withoutThink.substring(start, i + 1)
                            val parsed = runCatching {
                                JsonUtil.lenient.parseToJsonElement(text) as? JsonObject
                            }.getOrNull()
                            return if (parsed != null) ExtractResult.Ok(parsed)
                            else ExtractResult.Fail("incomplete_json")
                        }
                    }
                }
            }
            i++
        }
        return ExtractResult.Fail("incomplete_json")
    }

    /**
     * 回复正文抽取（不走文本助手的清洗链：`cleanReply` 有 8000 字符
     * 截断，1800 tokens 的 JSON 未必装得下）：
     * SSE 拼 delta、整包 JSON 取 message.content、纯文本原样返回。
     */
    fun extractReplyContent(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        if (t.startsWith("data:") || t.contains("\ndata:")) {
            val parts = StringBuilder()
            for (line in raw.lines()) {
                val data = SseParser.sseData(line) ?: continue
                if (data.isEmpty() || data == "[DONE]") continue
                val el = runCatching {
                    JsonUtil.lenient.parseToJsonElement(data) as? JsonObject
                }.getOrNull() ?: continue
                val text = SseParser.deltaContent(el) ?: SseParser.messageContent(el)
                if (!text.isNullOrEmpty()) parts.append(text)
            }
            return parts.toString()
        }
        if (t.startsWith("{")) {
            val el = runCatching {
                JsonUtil.lenient.parseToJsonElement(t) as? JsonObject
            }.getOrNull()
            if (el != null) {
                val text = SseParser.messageContent(el) ?: SseParser.deltaContent(el)
                if (text != null) return text
            }
        }
        return Assistant.cleanReply(raw)
    }

    /** 白名单解析结果：补丁（编辑器补丁键名）+ 警告 + 一句话说明 + 变更清单。 */
    data class ParsedPatch(
        val patch: JsonObject,
        val warnings: List<String>,
        val summary: String,
        val changes: List<String>,
    )

    /**
     * 白名单解析：未知字段、非法颜色、越界数字一律警告 + 忽略，
     * 其余字段照常进补丁（不是整单失败）；数值越界只忽略，不收敛。
     * 补丁键名沿用编辑器既有口径（与手动编辑同一套键）。
     */
    fun parseThemePatch(obj: JsonObject): ParsedPatch {
        val warnings = mutableListOf<String>()
        val changes = mutableListOf<String>()
        val summary = (obj["summary"] as? JsonPrimitive)?.contentOrNull
            ?.trim()?.take(200).orEmpty()
        fun addChange(text: String) {
            if (changes.size < MAX_CHANGES) changes += text.take(200)
        }
        fun warn(text: String) {
            if (warnings.size < MAX_WARNINGS) warnings += text.take(200)
        }

        // 先逐项校验、收进局部表，再一次性拼补丁（缺键不警告）。
        val keptSlots = linkedMapOf<String, Map<String, String>>()
        for ((slot, label) in listOf("colors" to "浅色", "darkColors" to "深色")) {
            if (!obj.containsKey(slot)) continue
            val table = obj[slot] as? JsonObject
            if (table == null) {
                warn("$slot：不是对象，已忽略")
                continue
            }
            val kept = linkedMapOf<String, String>()
            for ((role, value) in table) {
                if (role !in SkinStyle.COLOR_ROLES) {
                    warn("$slot.$role：未知角色，已忽略")
                    continue
                }
                val hex = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (hex == null || !SkinStyle.isValidHex(hex)) {
                    warn("$slot.$role：非法色值，已忽略")
                    continue
                }
                val normalized = hex.uppercase()
                kept[role] = normalized
                addChange("$label $role → $normalized")
            }
            if (kept.isNotEmpty()) keptSlots[slot] = kept
        }
        val ranges = mapOf(
            "keySizeSp" to 16.0..28.0,
            "cornerRadiusDp" to 0.0..16.0,
            "keyBorderWidthDp" to 0.0..2.0,
            "shadowDp" to 0.0..8.0,
            "shadowDyDp" to 0.0..4.0,
            "keyHMarginDp" to 0.0..6.0,
            "keyVMarginDp" to 0.0..6.0,
        )
        val keptNumbers = linkedMapOf<String, Double>()
        for ((field, range) in ranges) {
            val value = obj[field] ?: continue
            val prim = value as? JsonPrimitive
            if (prim == null || prim.isString) {
                warn("$field：非数字，已忽略")
                continue
            }
            val num = prim.doubleOrNull
            if (num == null) {
                warn("$field：非数字，已忽略")
                continue
            }
            if (num !in range) {
                warn("$field：越界（$num 不在 $range），已忽略")
                continue
            }
            keptNumbers[field] = num
            addChange("$field → $num")
        }
        val keptBackground = linkedMapOf<String, JsonElement>()
        for (field in listOf("backgroundColor", "backgroundImage")) {
            val value = obj[field] ?: continue
            when (value) {
                is JsonNull -> {
                    keptBackground[field] = JsonNull
                    addChange("$field → 清除")
                }
                is JsonPrimitive -> if (value.isString) {
                    // F-20：backgroundImage 复用 SkinImageStoreLogic.isSafeAssetId
                    // 校验——非法资产 id（如 ../../etc/passwd）警告+忽略，
                    // 不再原样进覆盖层文件（下游是否拦截此前未核实，此处先拦）。
                    if (field == "backgroundImage" &&
                        !SkinImageStoreLogic.isSafeAssetId(value.content)
                    ) {
                        warn("$field：非法资产 id，已忽略")
                    } else if (field == "backgroundColor" &&
                        !SkinStyle.isValidHex(value.content)
                    ) {
                        warn("$field：非法色值，已忽略")
                    } else {
                        keptBackground[field] = JsonPrimitive(value.content)
                        addChange("$field → ${value.content}")
                    }
                } else {
                    warn("$field：不是字符串，已忽略")
                }
                else -> warn("$field：不是字符串，已忽略")
            }
        }
        var keptKeyPatches: JsonObject? = null
        if (obj.containsKey("keyPatches")) {
            val keyPatches = obj["keyPatches"] as? JsonObject
            if (keyPatches == null) {
                warn("keyPatches：不是对象，已忽略")
            } else {
                var keyCount = 0
                var overCapWarned = false
                val keptLayouts = linkedMapOf<String, JsonObject>()
                for ((layoutId, byKey) in keyPatches) {
                    if (layoutId.length > 64) {
                        warn("keyPatches：布局名过长，已忽略")
                        continue
                    }
                    if (keptLayouts.size >= 16 && layoutId !in keptLayouts) {
                        warn("keyPatches：布局过多，超出部分已忽略")
                        continue
                    }
                    val byKeyObj = byKey as? JsonObject
                    if (byKeyObj == null) {
                        warn("keyPatches.$layoutId：不是对象，已忽略")
                        continue
                    }
                    val keptKeys = linkedMapOf<String, JsonObject>()
                    for ((rc, fields) in byKeyObj) {
                        val parts = rc.split(":")
                        val r = parts.getOrNull(0)?.toIntOrNull()
                        val c = parts.getOrNull(1)?.toIntOrNull()
                        if (parts.size != 2 || r == null || c == null ||
                            r !in 0..63 || c !in 0..63
                        ) {
                            warn("keyPatches.$layoutId.$rc：定位非法，已忽略")
                            continue
                        }
                        val fieldsObj = fields as? JsonObject
                        if (fieldsObj == null) {
                            warn("keyPatches.$layoutId.$rc：不是对象，已忽略")
                            continue
                        }
                        val keptFields = linkedMapOf<String, String?>()
                        for ((field, v) in fieldsObj) {
                            if (KeyStyleRole.byJsonName(field) == null) {
                                warn("keyPatches.$layoutId.$rc.$field：未知单键字段，已忽略")
                                continue
                            }
                            val prim = (v as? JsonPrimitive)?.takeIf { it.isString }
                            when {
                                v is JsonNull -> keptFields[field] = null
                                prim == null ->
                                    warn("keyPatches.$layoutId.$rc.$field：不是字符串，已忽略")
                                !SkinStyle.isValidHex(prim.content) ->
                                    warn("keyPatches.$layoutId.$rc.$field：非法色值，已忽略")
                                else -> keptFields[field] = prim.content.uppercase()
                            }
                        }
                        if (keptFields.isEmpty()) continue
                        if (keyCount >= MAX_KEYS) {
                            if (!overCapWarned) {
                                warn("keyPatches：单键补丁超过 $MAX_KEYS 个，超出部分已忽略")
                                overCapWarned = true
                            }
                            continue
                        }
                        keyCount++
                        keptKeys[rc] = buildJsonObject {
                            for ((f, v) in keptFields) {
                                if (v == null) put(f, JsonNull) else put(f, v)
                            }
                        }
                        for ((f, v) in keptFields) {
                            addChange("$layoutId $rc $f → ${v ?: "清除"}")
                        }
                    }
                    if (keptKeys.isNotEmpty()) keptLayouts[layoutId] = JsonObject(keptKeys)
                }
                if (keptLayouts.isNotEmpty()) keptKeyPatches = JsonObject(keptLayouts)
            }
        }
        // 顶层未知键警告（已知键：summary/colors/darkColors/数值/背景/keyPatches）。
        val known = setOf(
            "summary", "colors", "darkColors", "backgroundColor", "backgroundImage",
            "keySizeSp", "cornerRadiusDp", "keyBorderWidthDp", "shadowDp", "shadowDyDp",
            "keyHMarginDp", "keyVMarginDp", "keyPatches",
        )
        for (key in obj.keys) {
            if (key !in known) warn("$key：未知字段，已忽略")
        }
        val patch = buildJsonObject {
            for ((slot, kept) in keptSlots) {
                put(slot, buildJsonObject {
                    for ((k, v) in kept) put(k, v)
                })
            }
            for ((field, num) in keptNumbers) put(field, JsonPrimitive(num))
            for ((field, v) in keptBackground) put(field, v)
            keptKeyPatches?.let { put("keyPatches", it) }
        }
        return ParsedPatch(patch = patch, warnings = warnings, summary = summary, changes = changes)
    }
}
