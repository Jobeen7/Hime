package com.jobeen.hime.skin.frontend

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * JSON 键盘布局文档（移植格式，脱敏命名）：根 type 以
 * `.keyboard-layout` 结尾，含 keys 定义表与 layouts 布局表；
 * 键以 ref 引用定义、override 局部覆盖，布局为 sections
 * （rows 行式 / grid 网格）。字段口径以包内默认布局与
 * 编辑说明解包结论为准。
 */
class LayoutDocument(
    val keys: Map<String, JSONObject>,
    val layouts: Map<String, JSONObject>,
    val theme: JSONObject?,
    val raw: JSONObject,
) {
    fun layoutIds(): List<String> = layouts.keys.toList()

    /** 按方案 id、方案名、default 顺序选布局（包内口径）。 */
    fun selectLayout(schemaId: String?, schemaName: String?): String =
        listOfNotNull(schemaId, schemaName, "default")
            .firstOrNull { layouts.containsKey(it) }
            ?: layouts.keys.firstOrNull() ?: "default"

    /** 解析放置键：ref 链继承 < override < 直接字段。 */
    fun resolveKey(placement: JSONObject, depth: Int = 0): JSONObject {
        if (depth > 16) return JSONObject()
        val out = JSONObject()
        val ref = placement.optString("ref").takeIf { it.isNotEmpty() }
        if (ref != null) {
            val def = keys[ref] ?: builtinKey(ref)
            if (def != null) mergeInto(out, resolveKey(def, depth + 1))
            else out.put("ref", ref)
        }
        placement.optJSONObject("override")?.let { mergeInto(out, it) }
        val direct = JSONObject(placement.toString())
        direct.remove("override")
        mergeInto(out, direct)
        return out
    }

    private fun mergeInto(dst: JSONObject, src: JSONObject) {
        val it = src.keys()
        while (it.hasNext()) {
            val k = it.next()
            val v = src.opt(k)
            val dv = dst.opt(k)
            if (v is JSONObject && dv is JSONObject) mergeInto(dv, v)
            else if (v == JSONObject.NULL) dst.remove(k)
            else dst.put(k, v)
        }
    }

    /** 内置键引用（rime.* / hime.*）的默认定义。 */
    fun builtinKey(ref: String): JSONObject? = when {
        ref.startsWith("rime.") -> {
            val name = ref.removePrefix("rime.")
            JSONObject().apply {
                put("ref", ref)
                put("label", builtinLabel(name))
                put("keyType", if (name.length == 1 && name[0].isLetterOrDigit()) "LETTER" else "FUNCTION")
                put("tap", JSONObject().put("ref", ref))
            }
        }
        ref == "hime.Shift" -> JSONObject(
            """{"ref":"hime.Shift","label":"⇧","icon":"shift","keyType":"FUNCTION","modifier":"SHIFT"}""",
        )
        ref == "hime.Spacer" -> JSONObject("""{"ref":"hime.Spacer","label":"","keyType":"FUNCTION"}""")
        ref == "hime.LayoutNumpad" -> JSONObject(
            """{"label":"123","keyType":"FUNCTION","tap":{"type":"switch_layout","layout":"numpad"}}""",
        )
        ref == "hime.LayoutDefault" -> JSONObject(
            """{"label":"ABC","keyType":"FUNCTION","tap":{"type":"switch_layout","layout":"default"}}""",
        )
        ref == "hime.Redo" -> JSONObject(
            """{"label":"↷","keyType":"FUNCTION","tap":{"type":"app","command":"redo"}}""",
        )
        ref == "hime.Undo" -> JSONObject(
            """{"label":"↶","keyType":"FUNCTION","tap":{"type":"app","command":"undo"}}""",
        )
        else -> null
    }

    private fun builtinLabel(name: String): String = when (name) {
        "space" -> "空格"
        "comma" -> ","
        "period" -> "."
        "Return" -> "↵"
        "BackSpace" -> "⌫"
        "KP_Add" -> "+"; "KP_Subtract" -> "−"; "KP_Multiply" -> "×"
        "KP_Divide" -> "÷"; "KP_Equal" -> "="; "KP_Decimal" -> "."
        "KP_Enter" -> "↵"
        else -> if (name.startsWith("KP_")) name.removePrefix("KP_") else name
    }

    companion object {
        fun parse(text: String): LayoutDocument? = runCatching {
            val root = JSONObject(text)
            val type = root.optString("type")
            if (!type.endsWith(".keyboard-layout")) return null
            val keys = LinkedHashMap<String, JSONObject>()
            root.optJSONObject("keys")?.let { o ->
                val it = o.keys()
                while (it.hasNext()) { val k = it.next(); o.optJSONObject(k)?.let { keys[k] = it } }
            }
            // definitions.keys 并入（本地定义优先于共享定义口径的简化）。
            root.optJSONObject("definitions")?.optJSONObject("keys")?.let { o ->
                val it = o.keys()
                while (it.hasNext()) { val k = it.next(); if (k !in keys) o.optJSONObject(k)?.let { keys[k] = it } }
            }
            val layouts = LinkedHashMap<String, JSONObject>()
            root.optJSONObject("layouts")?.let { o ->
                val it = o.keys()
                while (it.hasNext()) { val k = it.next(); o.optJSONObject(k)?.let { layouts[k] = it } }
            }
            if (layouts.isEmpty()) return null
            LayoutDocument(keys, layouts, root.optJSONObject("theme"), root)
        }.getOrNull()
    }
}

/** 键类型配色（包内 KeyTypeColors / ThemeOverrides 字段口径）。 */
data class KeyTypeColors(val textColor: Int, val background: Int, val pressed: Int)

data class ThemeOverrides(
    val keyboardColor: Int,
    val keyTypes: Map<String, KeyTypeColors>,
) {
    fun colorsFor(keyType: String): KeyTypeColors =
        keyTypes[keyType] ?: keyTypes["LETTER"] ?: DEFAULT_LIGHT.keyTypes.getValue("LETTER")

    companion object {
        val DEFAULT_LIGHT = ThemeOverrides(
            keyboardColor = Color.rgb(209, 212, 217),
            keyTypes = mapOf(
                "LETTER" to KeyTypeColors(Color.rgb(20, 20, 20), Color.WHITE, Color.rgb(190, 196, 205)),
                "FUNCTION" to KeyTypeColors(Color.rgb(20, 20, 20), Color.rgb(172, 178, 188), Color.rgb(145, 152, 165)),
                "ACTION" to KeyTypeColors(Color.WHITE, Color.rgb(0, 122, 255), Color.rgb(0, 95, 210)),
            ),
        )
        val DEFAULT_DARK = ThemeOverrides(
            keyboardColor = Color.rgb(28, 28, 30),
            keyTypes = mapOf(
                "LETTER" to KeyTypeColors(Color.WHITE, Color.rgb(58, 58, 62), Color.rgb(92, 92, 98)),
                "FUNCTION" to KeyTypeColors(Color.WHITE, Color.rgb(38, 38, 42), Color.rgb(70, 70, 76)),
                "ACTION" to KeyTypeColors(Color.WHITE, Color.rgb(0, 122, 255), Color.rgb(0, 95, 210)),
            ),
        )

        /** 文档 theme 覆盖：keyboardColor + keyTypes.<TYPE>.{text,background,pressed}。 */
        fun fromDocument(doc: LayoutDocument?, dark: Boolean): ThemeOverrides {
            val base = if (dark) DEFAULT_DARK else DEFAULT_LIGHT
            val t = doc?.theme ?: return base
            val side = t.optJSONObject(if (dark) "dark" else "light") ?: t
            val kb = parseColor(side.optString("keyboardColor")) ?: base.keyboardColor
            val types = base.keyTypes.toMutableMap()
            side.optJSONObject("keyTypes")?.let { o ->
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next(); val v = o.optJSONObject(k) ?: continue
                    val cur = types[k] ?: types.getValue("LETTER")
                    types[k] = KeyTypeColors(
                        parseColor(v.optString("text")) ?: parseColor(v.optString("textColor")) ?: cur.textColor,
                        parseColor(v.optString("background")) ?: cur.background,
                        parseColor(v.optString("pressed")) ?: parseColor(v.optString("pressedColor")) ?: cur.pressed,
                    )
                }
            }
            return ThemeOverrides(kb, types)
        }

        /** #RRGGBB 或 #AARRGGBB（alpha 在前，包内口径）。 */
        fun parseColor(s: String?): Int? {
            if (s.isNullOrEmpty() || !s.startsWith("#")) return null
            val hex = s.substring(1)
            val v = hex.toLongOrNull(16) ?: return null
            return when (hex.length) {
                6 -> (0xFF000000L or v).toInt()
                8 -> v.toInt()
                else -> null
            }
        }
    }
}

/** 长按弹窗配置（popup-profile：schemas.<名>.<键>.normal/shifted）。 */
class PopupProfile(private val schemas: Map<String, Map<String, Pair<List<String>, List<String>>>>) {
    fun popupFor(key: String, shifted: Boolean, schema: String? = null): List<String> {
        val table = schemas[schema] ?: schemas["default"] ?: return emptyList()
        val pair = table[key] ?: return emptyList()
        return if (shifted) pair.second else pair.first
    }

    companion object {
        fun parse(text: String): PopupProfile? = runCatching {
            val root = JSONObject(text)
            if (!root.optString("type").endsWith(".popup-profile")) return null
            val out = mutableMapOf<String, Map<String, Pair<List<String>, List<String>>>>()
            val schemas = root.optJSONObject("schemas") ?: return null
            val sit = schemas.keys()
            while (sit.hasNext()) {
                val sName = sit.next(); val table = schemas.optJSONObject(sName) ?: continue
                val map = mutableMapOf<String, Pair<List<String>, List<String>>>()
                val kit = table.keys()
                while (kit.hasNext()) {
                    val k = kit.next(); val v = table.optJSONObject(k) ?: continue
                    fun arr(a: JSONArray?) = buildList {
                        if (a != null) for (i in 0 until a.length()) add(a.optString(i))
                    }
                    map[k] = arr(v.optJSONArray("normal")) to arr(v.optJSONArray("shifted"))
                }
                out[sName] = map
            }
            PopupProfile(out)
        }.getOrNull()
    }
}

/** 布局导入与激活存储：校验 type 后原子落盘，失败不破坏现行布局。 */
object FrontendLayoutStore {
    private const val MAX_BYTES = 4 * 1024 * 1024

    private fun dir(context: Context) = File(context.filesDir, "frontend").apply { mkdirs() }
    private fun activeFile(context: Context) = File(dir(context), "active-layout.json")
    private fun popupFile(context: Context) = File(dir(context), "active-popup.json")

    fun importLayout(context: Context, bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return false
        val text = bytes.toString(Charsets.UTF_8)
        LayoutDocument.parse(text) ?: return false
        return writeAtomic(activeFile(context), text)
    }

    fun importPopup(context: Context, bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return false
        val text = bytes.toString(Charsets.UTF_8)
        PopupProfile.parse(text) ?: return false
        return writeAtomic(popupFile(context), text)
    }

    fun isLayoutBytes(bytes: ByteArray): Boolean =
        bytes.size in 1..MAX_BYTES &&
            LayoutDocument.parse(bytes.toString(Charsets.UTF_8)) != null

    fun isPopupBytes(bytes: ByteArray): Boolean =
        bytes.size in 1..MAX_BYTES &&
            PopupProfile.parse(bytes.toString(Charsets.UTF_8)) != null

    private fun writeAtomic(file: File, text: String): Boolean = runCatching {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) { file.writeText(text); tmp.delete() }
        true
    }.getOrDefault(false)

    /** 当前文档：用户导入优先，否则内置默认布局。 */
    fun activeDocument(context: Context): LayoutDocument? {
        val f = activeFile(context)
        if (f.isFile) LayoutDocument.parse(f.readText())?.let { return it }
        return runCatching {
            context.assets.open("frontend/layouts/default.json")
                .bufferedReader().use { LayoutDocument.parse(it.readText()) }
        }.getOrNull()
    }

    fun activePopup(context: Context): PopupProfile? {
        val f = popupFile(context)
        if (f.isFile) PopupProfile.parse(f.readText())?.let { return it }
        return runCatching {
            context.assets.open("frontend/popups/default.json")
                .bufferedReader().use { PopupProfile.parse(it.readText()) }
        }.getOrNull()
    }
}
