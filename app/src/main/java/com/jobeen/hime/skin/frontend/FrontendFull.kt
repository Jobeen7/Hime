package com.jobeen.hime.skin.frontend

import org.json.JSONArray
import org.json.JSONObject

/**
 * 默认调色板：包内 resources.arsc 的品牌色资源（default/night
 * 两配置坐实值，只读解包提取）。dex 无 hex 默认色常量，主题
 * 默认色由此调色板派生（见 ThemeOverrides.DEFAULT_*）。
 */
data class DefaultPalette(
    val primary: Int, val onPrimary: Int, val primaryContainer: Int,
    val onPrimaryContainer: Int, val secondary: Int, val onSecondary: Int,
    val surface: Int, val onSurface: Int, val onSurfaceVariant: Int,
    val outline: Int,
) {
    companion object {
        val LIGHT = DefaultPalette(
            primary = 0xFF6F4A3A.toInt(), onPrimary = 0xFFFFFFFF.toInt(),
            primaryContainer = 0xFFF5DCCF.toInt(), onPrimaryContainer = 0xFF2A160E.toInt(),
            secondary = 0xFF76594C.toInt(), onSecondary = 0xFFFFFFFF.toInt(),
            surface = 0xFFFFF8F6.toInt(), onSurface = 0xFF211A17.toInt(),
            onSurfaceVariant = 0xFF52443E.toInt(), outline = 0xFF85736B.toInt(),
        )
        val DARK = DefaultPalette(
            primary = 0xFFE9BBA6.toInt(), onPrimary = 0xFF42291F.toInt(),
            primaryContainer = 0xFF583D30.toInt(), onPrimaryContainer = 0xFFF5DCCF.toInt(),
            secondary = 0xFFE3BFB0.toInt(), onSecondary = 0xFF412B22.toInt(),
            surface = 0xFF191210.toInt(), onSurface = 0xFFF1DFD8.toInt(),
            onSurfaceVariant = 0xFFD6C3BB.toInt(), outline = 0xFF9F8980.toInt(),
        )
    }
}

/** icon 字段的 svg:/xml: 内联图稿（编辑说明口径）。 */
data class IconArtwork(val viewport: Float, val paths: List<BuiltinIcons.PathSpec>) {
    companion object {
        fun parse(spec: String?): IconArtwork? {
            if (spec.isNullOrEmpty()) return null
            val body = when {
                spec.startsWith("svg:") -> spec.removePrefix("svg:")
                spec.startsWith("xml:") -> spec.removePrefix("xml:")
                else -> return null
            }
            val viewport = Regex("""viewBox\s*=\s*"[\d.]+\s+[\d.]+\s+([\d.]+)""")
                .find(body)?.groupValues?.get(1)?.toFloatOrNull()
                ?: Regex("""viewportWidth\s*=\s*"([\d.]+)"""")
                    .find(body)?.groupValues?.get(1)?.toFloatOrNull()
                ?: 24f
            val paths = mutableListOf<BuiltinIcons.PathSpec>()
            for (m in Regex("""<path\b[^>]*>""").findAll(body)) {
                val tag = m.value
                fun attr(vararg names: String): String? = names.firstNotNullOfOrNull { n ->
                    Regex("""(?:android:)?$n\s*=\s*"([^"]*)"""").find(tag)?.groupValues?.get(1)
                }
                val d = attr("pathData", "d") ?: continue
                paths += BuiltinIcons.PathSpec(
                    pathData = d,
                    fillColor = ThemeOverrides.parseColor(attr("fillColor", "fill")) ?: 0,
                    strokeColor = ThemeOverrides.parseColor(attr("strokeColor", "stroke")) ?: 0,
                    strokeWidth = attr("strokeWidth")?.toFloatOrNull() ?: 0f,
                )
            }
            if (paths.isEmpty()) return null
            return IconArtwork(viewport, paths)
        }
    }
}

/** key 图片色：backgroundImage/pressedImage 字段值分类。 */
data class KeyImageSpec(
    val kind: Kind, val color: Int = 0, val file: String = "",
    val artwork: IconArtwork? = null,
) {
    enum class Kind { COLOR, FILE, ARTWORK }

    companion object {
        fun parse(value: String?): KeyImageSpec? {
            if (value.isNullOrEmpty()) return null
            ThemeOverrides.parseColor(value)?.let { return KeyImageSpec(Kind.COLOR, color = it) }
            IconArtwork.parse(value)?.let { return KeyImageSpec(Kind.ARTWORK, artwork = it) }
            return KeyImageSpec(Kind.FILE, file = value)
        }
    }
}

/** soundEffect 字段（编辑说明：STANDARD/SPACEBAR/DELETE/RETURN）。 */
enum class SoundEffectKind {
    STANDARD, SPACEBAR, DELETE, RETURN;

    companion object {
        fun forKey(key: JSONObject): SoundEffectKind {
            key.optString("soundEffect").takeIf { it.isNotEmpty() }?.let { name ->
                runCatching { valueOf(name.uppercase()) }.getOrNull()?.let { return it }
            }
            return when (key.optString("ref")) {
                "rime.space", "rime.KP_Space" -> SPACEBAR
                "rime.BackSpace", "rime.Delete", "rime.KP_Delete" -> DELETE
                "rime.Return", "rime.KP_Enter" -> RETURN
                else -> STANDARD
            }
        }
    }
}

/** 插件宿主能力表（dex 能力字符串坐实，脱敏命名）。 */
object PluginCapabilities {
    // dex 坐实：editor.*/clipboard.read|write|sync/credentials.list/
    // network.request|lan；其余以未授权错误串坐实（脱敏命名）
    val ALL: Set<String> = setOf(
        "editor.read_text", "editor.read_selection", "editor.commit",
        "editor.composition", "clipboard.read", "clipboard.write",
        "clipboard.sync", "credentials.list", "network.request",
        "network.lan", "storage.get", "storage.set",
        "credential.use", "service.invoke", "service.discover",
        "background.wake", "voice.asr", "dialog.show", "keyboard.surface",
    )
}

/**
 * 插件授权：声明（manifest capabilities）与授权分离，默认未
 * 授权；未声明能力不可授（dex "Cannot grant an undeclared
 * capability" 口径）。持久化由宿主存前端偏好。
 */
class PluginAuthorization {
    private val declared = mutableMapOf<String, Set<String>>()
    private val granted = mutableMapOf<String, MutableSet<String>>()

    fun declare(pluginId: String, capabilities: Collection<String>) {
        declared[pluginId] = capabilities.filter { it in PluginCapabilities.ALL }.toSet()
    }

    fun grant(pluginId: String, capability: String): Boolean {
        if (capability !in (declared[pluginId] ?: emptySet())) return false
        granted.getOrPut(pluginId) { mutableSetOf() } += capability
        return true
    }

    fun revoke(pluginId: String, capability: String) {
        granted[pluginId]?.remove(capability)
    }

    fun isGranted(pluginId: String, capability: String): Boolean =
        capability in (granted[pluginId] ?: emptySet())

    fun missing(pluginId: String): List<String> =
        (declared[pluginId] ?: emptySet()).filter { !isGranted(pluginId, it) }.sorted()

    fun grantedOf(pluginId: String): Set<String> = granted[pluginId]?.toSet() ?: emptySet()
    fun restore(pluginId: String, capabilities: Collection<String>) {
        capabilities.forEach { grant(pluginId, it) }
    }
}

/** 插件定义（plugin.js register 定义口径，脱敏）。 */
data class PluginDefinition(
    val id: String, val name: String, val version: String,
    val capabilities: List<String>, val apps: List<App>,
    val services: List<Service>,
) {
    data class App(val id: String, val label: String) {
        val command: String get() = "js.$id"
    }

    data class Service(
        val id: String, val version: Int, val label: String,
        val inputSchema: JSONObject?,
    )

    companion object {
        fun parse(obj: JSONObject): PluginDefinition? {
            val id = obj.optString("id").takeIf { it.isNotEmpty() } ?: return null
            val caps = buildList {
                obj.optJSONArray("capabilities")?.let { a ->
                    for (i in 0 until a.length()) add(a.optString(i))
                }
            }.filter { it in PluginCapabilities.ALL }
            val apps = buildList {
                obj.optJSONArray("apps")?.let { a ->
                    for (i in 0 until a.length()) {
                        val o = a.optJSONObject(i) ?: continue
                        val appId = o.optString("id").takeIf { it.isNotEmpty() } ?: continue
                        add(App(appId, o.optString("label", appId)))
                    }
                }
            }
            val services = buildList {
                obj.optJSONArray("services")?.let { a ->
                    for (i in 0 until a.length()) {
                        val o = a.optJSONObject(i) ?: continue
                        val sid = o.optString("id").takeIf { it.isNotEmpty() } ?: continue
                        add(Service(sid, o.optInt("version", 1),
                            o.optString("label", sid), o.optJSONObject("inputSchema")))
                    }
                }
            }
            return PluginDefinition(id, obj.optString("name", id),
                obj.optString("version", "1"), caps, apps, services)
        }
    }
}

/**
 * 插件服务注册表：同 id+version 重复注册拒绝；调用校验
 * inputSchema（object/required/基础类型）与大小上限
 * （dex "Plugin service input is too large" 口径）。
 */
class PluginServiceRegistry {
    sealed interface Result {
        data class Ok(val output: JSONObject) : Result
        data object NotRegistered : Result
        data class Invalid(val reason: String) : Result
        data class Failed(val kind: String) : Result
    }

    private data class Entry(
        val owner: String, val service: PluginDefinition.Service,
        val handler: (JSONObject) -> JSONObject,
    )

    private val entries = mutableMapOf<String, Entry>()

    fun register(owner: String, service: PluginDefinition.Service,
                 handler: (JSONObject) -> JSONObject): Boolean {
        val key = "${service.id}@${service.version}"
        if (key in entries) return false
        entries[key] = Entry(owner, service, handler)
        return true
    }

    fun registered(): List<String> = entries.keys.sorted()

    fun call(owner: String, serviceId: String, version: Int, input: JSONObject): Result {
        val entry = entries["$serviceId@$version"] ?: return Result.NotRegistered
        if (input.toString().length > MAX_INPUT_CHARS) return Result.Invalid("input too large")
        validate(entry.service.inputSchema, input)?.let { return Result.Invalid(it) }
        return runCatching { Result.Ok(entry.handler(input)) }
            .getOrElse { Result.Failed(it.javaClass.simpleName) }
    }

    private fun validate(schema: JSONObject?, input: JSONObject): String? {
        if (schema == null) return null
        if (schema.optString("type", "object") != "object") return "schema must describe an object"
        schema.optJSONArray("required")?.let { req ->
            for (i in 0 until req.length()) {
                val field = req.optString(i)
                if (!input.has(field) || input.isNull(field)) return "missing required: $field"
            }
        }
        schema.optJSONObject("properties")?.let { props ->
            val it = props.keys()
            while (it.hasNext()) {
                val field = it.next()
                if (!input.has(field) || input.isNull(field)) continue
                val type = props.optJSONObject(field)?.optString("type") ?: continue
                val v = input.opt(field)
                val ok = when (type) {
                    "string" -> v is String
                    "number" -> v is Number
                    "boolean" -> v is Boolean
                    "object" -> v is JSONObject
                    "array" -> v is JSONArray
                    else -> true
                }
                if (!ok) return "field $field must be $type"
            }
        }
        return null
    }

    companion object { const val MAX_INPUT_CHARS = 64 * 1024 }
}

/**
 * AI 布局编辑对话协议（包内 editing.md 口径）：回复 JSON
 * {message, operations, read?}；read 最多 6 轮，keys≤24，
 * capability 条目≤64；operations 1–40（LayoutEditing 执行）。
 */
object AiEditProtocol {
    const val MAX_READ_ROUNDS = 6
    const val MAX_READ_KEYS = 24
    const val MAX_CAPABILITY_ENTRIES = 64

    data class ReadRequest(
        val keys: List<String> = emptyList(),
        val capabilityNames: List<String> = emptyList(),
        val diagnostics: Boolean = false,
        val guides: List<String> = emptyList(),
    )

    data class Response(
        val message: String, val operations: JSONArray?, val read: ReadRequest?,
    )

    class Session {
        var readRounds = 0
            private set

        fun nextReadRound(): Boolean {
            if (readRounds >= MAX_READ_ROUNDS) return false
            readRounds++
            return true
        }
    }

    fun parseResponse(text: String): Response? {
        val obj = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return null
        if (!obj.has("message") && !obj.has("operations") && !obj.has("read")) return null
        val readObj = obj.optJSONObject("read")
        val read = readObj?.let {
            fun strs(name: String): List<String> = buildList {
                it.optJSONArray(name)?.let { a ->
                    for (i in 0 until a.length()) add(a.optString(i))
                }
            }
            val keys = strs("keys")
            if (keys.size > MAX_READ_KEYS) return null
            val caps = strs("capabilityNames")
            if (caps.size > MAX_CAPABILITY_ENTRIES) return null
            ReadRequest(keys, caps, it.optBoolean("diagnostics"), strs("guides"))
        }
        return Response(obj.optString("message"), obj.optJSONArray("operations"), read)
    }

    /** read 应答：键定义摘要 + 能力清单（脱敏，图标图稿不外发）。 */
    fun answerRead(
        doc: LayoutDocument, read: ReadRequest,
        appCommands: List<String> = AppCommands.ALL.map { it.name },
        pluginApps: List<String> = emptyList(),
    ): JSONObject {
        val out = JSONObject()
        if (read.keys.isNotEmpty()) {
            val keys = JSONObject()
            read.keys.forEach { name ->
                val def = doc.keys[name] ?: doc.builtinKey(name)
                keys.put(name, def?.let { stripArtwork(it) } ?: JSONObject.NULL)
            }
            out.put("keys", keys)
        }
        if (read.capabilityNames.isNotEmpty()) {
            val caps = JSONObject()
            read.capabilityNames.forEach { category ->
                caps.put(category, JSONArray(when (category) {
                    "appCommands" -> appCommands
                    "pluginApps" -> pluginApps
                    "builtinIcons" -> BuiltinIcons.ids().sorted()
                    "builtinKeys" -> listOf(
                        "hime.Shift", "hime.LayoutNumpad", "hime.LayoutDefault",
                        "hime.SelectAll", "hime.Undo", "hime.Redo", "hime.Cut",
                        "hime.Copy", "hime.Paste", "hime.KP_Enter", "hime.Spacer",
                    )
                    "pluginHostCapabilities" -> PluginCapabilities.ALL.sorted()
                    "toolbarContainers" -> listOf("keyboard_tools")
                    else -> emptyList()
                }))
            }
            out.put("capabilities", caps)
        }
        if (read.diagnostics) {
            out.put("diagnostics", JSONObject()
                .put("layouts", JSONArray(doc.layoutIds()))
                .put("keyCount", doc.keys.size))
        }
        return out
    }

    private fun stripArtwork(obj: JSONObject): JSONObject {
        val copy = JSONObject(obj.toString())
        val icon = copy.optString("icon")
        if (icon.startsWith("svg:") || icon.startsWith("xml:")) copy.put("icon", "custom")
        return copy
    }
}

/** 剪贴板分词（tokenize_clipboard）：CJK 单字、拉丁词、数字、符号。 */
object ClipboardTokenizer {
    fun tokenize(text: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c.isWhitespace() -> i++
                c.isLetterOrDigit() && c.code < 128 -> {
                    var j = i
                    while (j < text.length && text[j].isLetterOrDigit() && text[j].code < 128) j++
                    out += text.substring(i, j); i = j
                }
                else -> { out += c.toString(); i++ }
            }
        }
        return out
    }
}

/** 键盘/分体调节状态（keyboard_adjust/split_adjust 落前端偏好）。 */
object AdjustState {
    fun clampHeightPercent(v: Float): Float = v.coerceIn(0.1f, 0.9f)
    fun clampSplitRatio(v: Float): Float = v.coerceIn(0.2f, 0.8f)
}

/** 候选展开网格模型（CandidateStyle expanded 字段口径）。 */
object CandidateGridModel {
    fun columnsForWidth(widthPx: Int, cellPx: Int): Int =
        if (cellPx <= 0) 1 else (widthPx / cellPx).coerceAtLeast(1)

    fun shouldLoadMore(loaded: Int, visibleEnd: Int, hasMore: Boolean,
                       style: CandidateStyle): Boolean =
        hasMore && loaded - visibleEnd <= style.expandedBatchSize / 4
}


/**
 * 插件宿主注入脚本（dex 宿主脚本结构坐实，脱敏为 hime.*）：
 * 插件经 hime.plugin.register 注册，app/service/clipboardSync
 * 分别注册；能力经 hime.capabilities 调用，宿主按授权拦截。
 * 运行时复用仓内 Rhino 沙箱（JsToolbarRuntime），不另建引擎。
 */
object PluginHostScript {
    const val SOURCE = """
globalThis.hime = {
  plugin: { register(definition) { globalThis.__himeDefinition = definition; } },
  app: { register(definition) { (globalThis.__himeApps = globalThis.__himeApps || []).push(definition); } },
  service: { register(definition) {
    var list = globalThis.__himeServices = globalThis.__himeServices || [];
    if (list.some(function(s){ return s.id === definition.id; }))
      throw new Error("duplicate plugin service");
    list.push(definition);
  } },
  clipboardSync: { register(definition) {
    if (globalThis.__himeClipboardSync)
      throw new Error("only one clipboard sync provider may be registered");
    globalThis.__himeClipboardSync = definition;
  } },
  ui: {
    text: function(key, label) { __himeField({key:key,label:label,type:"text"}); },
    secret: function(key, label) { __himeField({key:key,label:label,type:"secret"}); },
    select: function(key, label, options) { __himeField({key:key,label:label,type:"select",options:options}); },
    serviceSelect: function(key, label, serviceId, version) {
      __himeField({key:key,label:label,type:"service_select",serviceId:serviceId,serviceVersion:version});
    },
    switch: function(key, label) { __himeField({key:key,label:label,type:"switch"}); },
    number: function(key, label, defaultValue) {
      __himeField({key:key,label:label,type:"number",default:defaultValue});
    }
  },
  locale: "zh-CN",
  capabilities: globalThis.__himeNative || {}
};
function __himeField(f) { (globalThis.__himeFields = globalThis.__himeFields || []).push(f); }
"""
}
