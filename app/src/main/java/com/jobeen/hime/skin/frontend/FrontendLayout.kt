package com.jobeen.hime.skin.frontend

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * JSON 键盘布局文档（移植格式，脱敏命名）：根 type 以
 * `.keyboard-layout` 结尾，含 keys 定义表与 layouts 布局表；
 * 键以 ref 引用定义、override 局部覆盖，布局为 sections
 * （rows 行式 / grid 网格）。字段口径以包内默认布局、编辑
 * 说明与 dex 坐实符号为准（只读解包，非源码对照）。
 */
class LayoutDocument(
    val keys: Map<String, JSONObject>,
    val layouts: Map<String, JSONObject>,
    val theme: JSONObject?,
    val raw: JSONObject,
    val definitions: Definitions = Definitions.EMPTY,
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
            val def = keys[ref] ?: definitions.keys[ref] ?: builtinKey(ref)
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

    /** 内置键引用（rime.* / hime.*）的默认定义（包内参考表口径）。 */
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
        ref == "hime.SelectAll" -> appKey("Sel", "select_all")
        ref == "hime.Undo" -> appKey("Undo", "undo")
        ref == "hime.Redo" -> appKey("Redo", "redo")
        ref == "hime.Cut" -> appKey("Cut", "cut")
        ref == "hime.Copy" -> appKey("Copy", "copy")
        ref == "hime.Paste" -> appKey("Paste", "paste")
        ref == "hime.KP_Enter" -> JSONObject(
            """{"label":"Enter","icon":"enter","keyType":"ACTION","tap":{"ref":"rime.KP_Enter"}}""",
        )
        else -> null
    }

    private fun appKey(label: String, command: String) = JSONObject().apply {
        put("label", label); put("keyType", "FUNCTION")
        put("tap", JSONObject().put("type", "app").put("command", command))
    }

    private fun builtinLabel(name: String): String = when (name) {
        "space" -> "空格"
        "comma" -> ","; "period" -> "."; "semicolon" -> ";"; "colon" -> ":"
        "minus" -> "-"; "equal" -> "="; "grave" -> "`"; "quoteleft" -> "`"
        "slash" -> "/"; "apostrophe" -> "'"; "quoteright" -> "'"
        "backslash" -> "\\"; "bracketleft" -> "["; "bracketright" -> "]"
        "exclam" -> "!"; "at" -> "@"; "numbersign" -> "#"; "dollar" -> "$"
        "percent" -> "%"; "asciicircum" -> "^"; "ampersand" -> "&"
        "asterisk" -> "*"; "parenleft" -> "("; "parenright" -> ")"
        "quotedbl" -> "\""; "underscore" -> "_"; "plus" -> "+"
        "less" -> "<"; "greater" -> ">"; "braceleft" -> "{"; "braceright" -> "}"
        "bar" -> "|"; "asciitilde" -> "~"; "question", "Question" -> "?"
        "ApostropheShift" -> "\""
        "Return" -> "↵"; "BackSpace" -> "⌫"; "Tab" -> "Tab"; "Escape" -> "Esc"
        "Delete" -> "Del"; "Insert" -> "Ins"; "Home" -> "Home"; "End" -> "End"
        "Page_Up", "Prior" -> "PgUp"; "Page_Down", "Next" -> "PgDn"
        "Left" -> "←"; "Right" -> "→"; "Up" -> "↑"; "Down" -> "↓"
        "Caps_Lock" -> "⇪"; "Shift_L", "Shift_R" -> "⇧"
        "Control_L", "Control_R" -> "Ctrl"; "Alt_L", "Alt_R" -> "Alt"
        "Meta_L", "Meta_R" -> "Meta"; "Menu" -> "Menu"; "Print" -> "PrtSc"
        "Pause" -> "Pause"; "Scroll_Lock" -> "ScrLk"; "Num_Lock" -> "Num"
        "KP_Add" -> "+"; "KP_Subtract" -> "−"; "KP_Multiply" -> "×"
        "KP_Divide" -> "÷"; "KP_Equal" -> "="; "KP_Decimal" -> "."
        "KP_Enter" -> "↵"; "KP_Space" -> "空格"; "KP_Tab" -> "Tab"
        "KP_Home" -> "Home"; "KP_End" -> "End"; "KP_Left" -> "←"
        "KP_Right" -> "→"; "KP_Up" -> "↑"; "KP_Down" -> "↓"
        "KP_Page_Up", "KP_Prior" -> "PgUp"; "KP_Page_Down", "KP_Next" -> "PgDn"
        "KP_Insert" -> "Ins"; "KP_Delete" -> "Del"; "KP_Separator" -> ","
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
            val definitions = Definitions.parse(root.optJSONObject("definitions"))
            // definitions.keys 并入（本地定义优先于共享定义口径的简化）。
            definitions.keys.forEach { (k, v) -> if (k !in keys) keys[k] = v }
            val layouts = LinkedHashMap<String, JSONObject>()
            root.optJSONObject("layouts")?.let { o ->
                val it = o.keys()
                while (it.hasNext()) { val k = it.next(); o.optJSONObject(k)?.let { layouts[k] = it } }
            }
            if (layouts.isEmpty()) return null
            LayoutDocument(keys, layouts, root.optJSONObject("theme"), root, definitions)
        }.getOrNull()
    }
}

/** 共享/本地定义库：keys/actions/macros/icons（包内 definitions 口径）。 */
class Definitions(
    val keys: Map<String, JSONObject>,
    val actions: Map<String, JSONObject>,
    val macros: Map<String, JSONArray>,
    val icons: Map<String, String>,
) {
    companion object {
        val EMPTY = Definitions(emptyMap(), emptyMap(), emptyMap(), emptyMap())

        fun parse(obj: JSONObject?): Definitions {
            if (obj == null) return EMPTY
            fun objMap(name: String): Map<String, JSONObject> {
                val o = obj.optJSONObject(name) ?: return emptyMap()
                val out = LinkedHashMap<String, JSONObject>()
                val it = o.keys()
                while (it.hasNext()) { val k = it.next(); o.optJSONObject(k)?.let { out[k] = it } }
                return out
            }
            val macros = LinkedHashMap<String, JSONArray>()
            obj.optJSONObject("macros")?.let { o ->
                val it = o.keys()
                while (it.hasNext()) { val k = it.next(); o.optJSONArray(k)?.let { macros[k] = it } }
            }
            val icons = LinkedHashMap<String, String>()
            obj.optJSONObject("icons")?.let { o ->
                val it = o.keys()
                while (it.hasNext()) { val k = it.next(); icons[k] = o.optString(k) }
            }
            return Definitions(objMap("keys"), objMap("actions"), macros, icons)
        }

        /** 独立 definitions 文档（type 以 .definitions 结尾）。 */
        fun parseDocument(text: String): Definitions? = runCatching {
            val root = JSONObject(text)
            if (!root.optString("type").endsWith(".definitions")) return null
            parse(root)
        }.getOrNull()
    }
}

/** 键类型配色（dex KeyTypeColors 字段口径）。 */
data class KeyTypeColors(
    val textColor: Int,
    val background: Int,
    val pressed: Int,
    val border: Int? = null,
    val shadow: Int? = null,
    val hint: Int? = null,
    val hintTop: Int? = null,
    val hintBottom: Int? = null,
    val hintLeft: Int? = null,
    val hintRight: Int? = null,
    val backgroundImage: String? = null,
    val pressedImage: String? = null,
)

/** 候选样式（dex CandidateStyle 字段与默认值）。 */
data class CandidateStyle(
    val heightDp: Int = 40,
    val textSizeSp: Float = 18f,
    val commentTextSizeSp: Float = 10f,
    val verticalPaddingDp: Int = 2,
    val horizontalPaddingDp: Int = 10,
    val chipGapDp: Int = 3,
    val cornerRadiusDp: Int = 12,
    val expandedLoadAheadDp: Int = 240,
    val expandedBatchSize: Int = 60,
)

/** 长按弹窗菜单样式（dex PopupMenuStyle 默认值）。 */
data class PopupMenuStyle(
    val focusedTextScale: Float = 1.2f,
    val minCellSizeDp: Int = 44,
    val cellTextPaddingDp: Int = 20,
    val itemCornerRadiusDp: Int = 22,
    val horizontalPaddingDp: Int = 2,
    val verticalPaddingDp: Int = 2,
    val outerPaddingDp: Int = 5,
)

/**
 * 主题覆盖（dex ThemeOverrides/InputPanelTheme 字段口径）。
 * 默认色为 dex 反汇编常量坐实的两套静态色（浅/深）；
 * resources 品牌调色板（DefaultPalette）为设置页/编辑器色。
 * 文档 theme 给值时按字段原样生效。
 */
data class ThemeOverrides(
    val keyboardColor: Int,
    val keyTypes: Map<String, KeyTypeColors>,
    val candidateBarColor: Int? = null,
    val keyTextColor: Int? = null,
    val keyHintTextColor: Int? = null,
    val keyBackgroundColor: Int? = null,
    val keyPressedColor: Int? = null,
    val keyBorderColor: Int? = null,
    val keyShadowColor: Int? = null,
    val candidateTextColor: Int? = null,
    val candidateCommentColor: Int? = null,
    val candidateBackgroundColor: Int? = null,
    val candidatePressedColor: Int? = null,
    val candidateHighlightColor: Int? = null,
    val candidateHighlightTextColor: Int? = null,
    val candidateHighlightCommentColor: Int? = null,
    val candidateLabelColor: Int? = null,
    val candidateHighlightLabelColor: Int? = null,
    val toolTextColor: Int? = null,
    val preeditTextColor: Int? = null,
    val preeditBackgroundColor: Int? = null,
    val preeditHighlightColor: Int? = null,
    val popupTextColor: Int? = null,
    val popupBackgroundColor: Int? = null,
    val accentColor: Int? = null,
    val keyBorderEnabled: Boolean? = null,
    val keyStrokeEnabled: Boolean? = null,
    val candidateStyle: CandidateStyle = CandidateStyle(),
    val popupMenuStyle: PopupMenuStyle = PopupMenuStyle(),
) {
    fun colorsFor(keyType: String): KeyTypeColors =
        keyTypes[keyType] ?: keyTypes["LETTER"] ?: DEFAULT_LIGHT.keyTypes.getValue("LETTER")

    companion object {
        // 内置静态默认色：dex 反汇编常量坐实（浅/深两套，证据报告 1.2）
        val DEFAULT_LIGHT = ThemeOverrides(
            keyboardColor = 0xFFFAFAFA.toInt(),
            keyTypes = mapOf(
                "LETTER" to KeyTypeColors(0xFF212121.toInt(), 0xFFFFFFFF.toInt(),
                    0x1F000000, border = 0x1F000000, shadow = 0xFFC2C2C2.toInt(),
                    hint = 0xFF808080.toInt()),
                "FUNCTION" to KeyTypeColors(0xFF212121.toInt(), 0xFFE1E1E1.toInt(),
                    0x1F000000, hint = 0xFF808080.toInt()),
                "ACTION" to KeyTypeColors(0xFFFFFFFF.toInt(), 0xFF4285F4.toInt(),
                    0xFF3B78E7.toInt(), hint = 0xB3FFFFFF.toInt()),
            ),
            candidateBarColor = 0xFFEEEEEE.toInt(),
            keyTextColor = 0xFF212121.toInt(), keyHintTextColor = 0xFF808080.toInt(),
            keyBackgroundColor = 0xFFFFFFFF.toInt(), keyPressedColor = 0x1F000000,
            keyBorderColor = 0x1F000000, keyShadowColor = 0xFFC2C2C2.toInt(),
            candidateTextColor = 0xFF212121.toInt(),
            candidateCommentColor = 0xFF6E6E6E.toInt(),
            candidateBackgroundColor = 0xFFEEEEEE.toInt(),
            candidatePressedColor = 0x1F000000,
            candidateHighlightColor = 0xFFD2E3FC.toInt(),
            candidateHighlightTextColor = 0xFF212121.toInt(),
            candidateHighlightCommentColor = 0xFF6E6E6E.toInt(),
            candidateLabelColor = 0xFF6E6E6E.toInt(),
            candidateHighlightLabelColor = 0xFF212121.toInt(),
            toolTextColor = 0xFF212121.toInt(),
            preeditTextColor = 0xCCFFFFFF.toInt(),
            preeditBackgroundColor = 0xFF4285F4.toInt(),
            preeditHighlightColor = 0xFF212121.toInt(),
            popupTextColor = 0xFFEEEEEE.toInt(),
            popupBackgroundColor = 0xFF4285F4.toInt(),
            accentColor = 0xFF4285F4.toInt(),
            keyBorderEnabled = true, keyStrokeEnabled = false,
        )
        val DEFAULT_DARK = ThemeOverrides(
            keyboardColor = 0xFF2D2D2D.toInt(),
            keyTypes = mapOf(
                "LETTER" to KeyTypeColors(0xFFFAFAFA.toInt(), 0xFF464646.toInt(),
                    0x33FFFFFF, border = 0x1FFFFFFF, shadow = 0xFF252525.toInt(),
                    hint = 0xFFB8B8B8.toInt()),
                "FUNCTION" to KeyTypeColors(0xFFFAFAFA.toInt(), 0xFF373737.toInt(),
                    0x33FFFFFF, hint = 0xFFB8B8B8.toInt()),
                "ACTION" to KeyTypeColors(0xFFFFFFFF.toInt(), 0xFF5E97F6.toInt(),
                    0xFF4A85E4.toInt(), hint = 0xB3FFFFFF.toInt()),
            ),
            candidateBarColor = 0xFF373737.toInt(),
            keyTextColor = 0xFFFAFAFA.toInt(), keyHintTextColor = 0xFFB8B8B8.toInt(),
            keyBackgroundColor = 0xFF464646.toInt(), keyPressedColor = 0x33FFFFFF,
            keyBorderColor = 0x1FFFFFFF, keyShadowColor = 0xFF252525.toInt(),
            candidateTextColor = 0xFFFAFAFA.toInt(),
            candidateCommentColor = 0xFFACACAC.toInt(),
            candidateBackgroundColor = 0xFF373737.toInt(),
            candidatePressedColor = 0x33FFFFFF,
            candidateHighlightColor = 0xFF3D4A6B.toInt(),
            candidateHighlightTextColor = 0xFFFAFAFA.toInt(),
            candidateHighlightCommentColor = 0xFFACACAC.toInt(),
            candidateLabelColor = 0xFFACACAC.toInt(),
            candidateHighlightLabelColor = 0xFFFAFAFA.toInt(),
            toolTextColor = 0xFFFAFAFA.toInt(),
            preeditTextColor = 0xCC2D2D2D.toInt(),
            preeditBackgroundColor = 0xFF5E97F6.toInt(),
            preeditHighlightColor = 0xFFFAFAFA.toInt(),
            popupTextColor = 0xFF373737.toInt(),
            popupBackgroundColor = 0xFF5E97F6.toInt(),
            accentColor = 0xFF5E97F6.toInt(),
            keyBorderEnabled = true, keyStrokeEnabled = false,
        )

        /** 文档 theme 覆盖：light/dark 分侧，字段名按 dex 口径。 */
        fun fromDocument(doc: LayoutDocument?, dark: Boolean): ThemeOverrides {
            val base = if (dark) DEFAULT_DARK else DEFAULT_LIGHT
            val t = doc?.theme ?: return base
            val side = t.optJSONObject(if (dark) "dark" else "light") ?: t
            fun c(name: String): Int? = parseColor(side.optString(name))
            val types = base.keyTypes.toMutableMap()
            val typeObj = side.optJSONObject("keyTypeColors") ?: side.optJSONObject("keyTypes")
            typeObj?.let { o ->
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next(); val v = o.optJSONObject(k) ?: continue
                    val cur = types[k] ?: types.getValue("LETTER")
                    fun vc(vararg names: String): Int? =
                        names.firstNotNullOfOrNull { parseColor(v.optString(it)) }
                    types[k] = KeyTypeColors(
                        textColor = vc("textColor", "text") ?: cur.textColor,
                        background = vc("backgroundColor", "background") ?: cur.background,
                        pressed = vc("pressedColor", "pressed") ?: cur.pressed,
                        border = vc("borderColor", "border") ?: cur.border,
                        shadow = vc("shadowColor", "shadow") ?: cur.shadow,
                        hint = vc("hintTextColor", "hint") ?: cur.hint,
                        hintTop = vc("hintTextColorTop", "hintTop") ?: cur.hintTop,
                        hintBottom = vc("hintTextColorBottom", "hintBottom") ?: cur.hintBottom,
                        hintLeft = vc("hintTextColorLeft", "hintLeft") ?: cur.hintLeft,
                        hintRight = vc("hintTextColorRight", "hintRight") ?: cur.hintRight,
                        backgroundImage = v.optString("backgroundImage").takeIf { it.isNotEmpty() }
                            ?: cur.backgroundImage,
                        pressedImage = v.optString("pressedImage").takeIf { it.isNotEmpty() }
                            ?: cur.pressedImage,
                    )
                }
            }
            val cs = side.optJSONObject("candidateStyle")?.let { o ->
                CandidateStyle(
                    heightDp = o.optInt("heightDp", 40),
                    textSizeSp = o.optDouble("textSizeSp", 18.0).toFloat(),
                    commentTextSizeSp = o.optDouble("commentTextSizeSp", 10.0).toFloat(),
                    verticalPaddingDp = o.optInt("verticalPaddingDp", 2),
                    horizontalPaddingDp = o.optInt("horizontalPaddingDp", 10),
                    chipGapDp = o.optInt("chipGapDp", 3),
                    cornerRadiusDp = o.optInt("cornerRadiusDp", 12),
                    expandedLoadAheadDp = o.optInt("expandedLoadAheadDp", 240),
                    expandedBatchSize = o.optInt("expandedBatchSize", 60),
                )
            } ?: base.candidateStyle
            return base.copy(
                keyboardColor = c("keyboardColor") ?: base.keyboardColor,
                keyTypes = types,
                candidateBarColor = c("candidateBarColor"),
                keyTextColor = c("keyTextColor"),
                keyHintTextColor = c("keyHintTextColor"),
                keyBackgroundColor = c("keyBackgroundColor"),
                keyPressedColor = c("keyPressedColor"),
                keyBorderColor = c("keyBorderColor"),
                keyShadowColor = c("keyShadowColor"),
                candidateTextColor = c("candidateTextColor"),
                candidateCommentColor = c("candidateCommentColor"),
                candidateBackgroundColor = c("candidateBackgroundColor"),
                candidatePressedColor = c("candidatePressedColor"),
                candidateHighlightColor = c("candidateHighlightColor"),
                candidateHighlightTextColor = c("candidateHighlightTextColor"),
                candidateHighlightCommentColor = c("candidateHighlightCommentColor"),
                candidateLabelColor = c("candidateLabelColor"),
                candidateHighlightLabelColor = c("candidateHighlightLabelColor"),
                toolTextColor = c("toolTextColor"),
                preeditTextColor = c("preeditTextColor"),
                preeditBackgroundColor = c("preeditBackgroundColor"),
                preeditHighlightColor = c("preeditHighlightColor"),
                popupTextColor = c("popupTextColor"),
                popupBackgroundColor = c("popupBackgroundColor"),
                accentColor = c("accentColor"),
                keyBorderEnabled = if (side.has("keyBorderEnabled"))
                    side.optBoolean("keyBorderEnabled") else null,
                keyStrokeEnabled = if (side.has("keyStrokeEnabled"))
                    side.optBoolean("keyStrokeEnabled") else null,
                candidateStyle = cs,
            )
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

    fun schemaNames(): List<String> = schemas.keys.toList()
    fun keysFor(schema: String? = null): List<String> =
        (schemas[schema] ?: schemas["default"])?.keys?.toList() ?: emptyList()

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

/** 工具栏按钮定义（dex ToolbarButtonDefinition + 解析字段）。 */
data class ToolbarButton(
    val id: String,
    val label: String = "",
    val text: String = "",
    val icon: String = "",
    val activeIcon: String = "",
    val click: JSONObject? = null,
    val longPress: JSONObject? = null,
    val processingIcon: String = "",
    val resultIcon: String = "",
)

/** 工具栏容器定义（dex ToolbarContainerDefinition + 解析字段）。 */
data class ToolbarContainer(
    val id: String,
    val title: String = "",
    val trigger: String = "",
    val contents: List<String> = emptyList(),
    val popup: Boolean = false,
)

/**
 * 工具栏配置（dex ToolbarConfig：main/expanded/buttons/
 * containers/builtinContainerPopups/pins）。默认 main/expanded
 * 为 dex 默认构造坐实值；包内无 toolbar 资产文件。
 */
data class ToolbarConfig(
    val main: List<String>,
    val expanded: List<String>,
    val buttons: Map<String, ToolbarButton> = emptyMap(),
    val containers: Map<String, ToolbarContainer> = emptyMap(),
    val builtinContainerPopups: List<String> = emptyList(),
    val pins: List<String> = emptyList(),
) {
    companion object {
        val DEFAULT = ToolbarConfig(
            main = listOf(
                "schema", "deploy", "settings", "clipboard", "text_services",
                "keyboard_tools", "rime_switches", "hide_keyboard",
            ),
            expanded = listOf("theme", "size", "one_hand", "split_keyboard"),
        )

        fun parse(text: String): ToolbarConfig? = runCatching {
            val root = JSONObject(text)
            if (!root.optString("type").endsWith(".toolbar")) return null
            fun strList(a: JSONArray?): List<String> = buildList {
                if (a != null) for (i in 0 until a.length()) {
                    val v = a.opt(i)
                    when (v) {
                        is String -> add(v)
                        is JSONObject -> v.optString("id").takeIf { it.isNotEmpty() }?.let { add(it) }
                    }
                }
            }
            val buttons = LinkedHashMap<String, ToolbarButton>()
            // toolbars.buttons 数组或 buttons 对象两种写法都收。
            val btnArr = root.optJSONObject("toolbars")?.optJSONArray("buttons")
                ?: root.optJSONArray("buttons")
            if (btnArr != null) {
                for (i in 0 until btnArr.length()) {
                    val b = btnArr.optJSONObject(i) ?: continue
                    val id = b.optString("id"); if (id.isEmpty()) continue
                    buttons[id] = parseButton(id, b)
                }
            }
            root.optJSONObject("buttons")?.let { o ->
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next(); val b = o.optJSONObject(k) ?: continue
                    buttons[k] = parseButton(k, b)
                }
            }
            val containers = LinkedHashMap<String, ToolbarContainer>()
            root.optJSONObject("containers")?.let { o ->
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next(); val v = o.optJSONObject(k) ?: continue
                    containers[k] = ToolbarContainer(
                        id = v.optString("id", k),
                        title = v.optString("title"),
                        trigger = v.optString("trigger"),
                        contents = strList(v.optJSONArray("contents")),
                        popup = v.optBoolean("popup"),
                    )
                }
            }
            ToolbarConfig(
                main = strList(root.optJSONArray("main")).ifEmpty { DEFAULT.main },
                expanded = strList(root.optJSONArray("expanded")).ifEmpty { DEFAULT.expanded },
                buttons = buttons,
                containers = containers,
                builtinContainerPopups = strList(root.optJSONArray("builtinContainerPopups")),
                pins = strList(root.optJSONArray("pins")),
            )
        }.getOrNull()

        private fun parseButton(id: String, b: JSONObject) = ToolbarButton(
            id = id,
            label = b.optString("label"),
            text = b.optString("text"),
            icon = b.optString("icon"),
            activeIcon = b.optString("activeIcon"),
            click = b.optJSONObject("click"),
            longPress = b.optJSONObject("longPress"),
            processingIcon = b.optString("processingIcon"),
            resultIcon = b.optString("resultIcon"),
        )
    }
}

/**
 * app 命令注册表（dex 命令表坐实：规范名/别名/说明/参数）。
 * 插件命令（js.*）不在此表，运行时注册后才可执行。
 */
object AppCommands {
    data class Spec(
        val name: String,
        val aliases: List<String> = emptyList(),
        val description: String = "",
        val argumentDescription: String? = null,
        val argumentValues: List<String> = emptyList(),
    )

    val ALL: List<Spec> = listOf(
        Spec("symbols", listOf("switch_symbols"), "Open the symbols panel"),
        Spec("numpad", listOf("switch_numpad"), "Switch to the numeric keyboard"),
        Spec("emoji", description = "Open the emoji panel"),
        Spec("kaomoji", description = "Open the kaomoji panel"),
        Spec("settings", description = "Open settings",
            argumentDescription = "Settings destination; defaults to ROOT"),
        Spec("deploy", listOf("deploy_rime"), "Deploy Rime"),
        Spec("sync", listOf("sync_rime"), "Sync Rime user data"),
        Spec("clipboard", description = "Open clipboard history"),
        Spec("clipboard_category", description = "Open a clipboard category",
            argumentDescription = "Category; defaults to ALL"),
        Spec("tokenize_clipboard",
            description = "Tokenize the current non-sensitive text clipboard entry"),
        Spec("toggle_key_sound", description = "Toggle keyboard sound"),
        Spec("toggle_key_vibration", description = "Toggle keyboard vibration"),
        Spec("keyboard_layout", listOf("layout_profile", "layout_picker", "show_keyboard_layout_picker"),
            "Open the layout profile picker"),
        Spec("schema_list", description = "Open the Rime schema picker"),
        Spec("data_directory_list", listOf("data_dir_list", "rime_data_directory", "show_data_directory_list"),
            "Open the Rime data directory picker"),
        Spec("theme", listOf("theme_list", "show_theme_picker"), "Open the theme picker"),
        Spec("voice", listOf("voice_toggle"), "Toggle voice input"),
        Spec("voice_engine", listOf("voice_engine_list", "select_voice_engine"), "Choose a voice engine"),
        Spec("ime_picker", description = "Open the Android input method picker"),
        Spec("floating_keyboard", listOf("floating"), "Toggle floating keyboard"),
        Spec("one_handed", listOf("one_handed_keyboard"), "Toggle one-handed keyboard"),
        Spec("split_keyboard", listOf("split"), "Toggle split keyboard"),
        Spec("split_adjust_start", listOf("enter_split_adjust"), "Start adjusting the split keyboard"),
        Spec("keyboard_adjust_start", listOf("enter_keyboard_adjust"), "Start adjusting keyboard size"),
        Spec("keyboard_adjust_end", listOf("exit_keyboard_adjust"), "Finish adjusting keyboard size"),
        Spec("candidate_previous", description = "Show the previous candidate page"),
        Spec("candidate_next", description = "Show the next candidate page"),
        Spec("select_schema", description = "Select a Rime schema",
            argumentDescription = "Schema ID"),
        Spec("select_switch_option", description = "Select a schema switch option",
            argumentDescription = "option=value"),
        Spec("undo", description = "Invoke the host editor's undo action"),
        Spec("redo", description = "Invoke the host editor's redo action"),
        Spec("copy", description = "Copy the editor selection"),
        Spec("cut", description = "Cut the editor selection"),
        Spec("paste", description = "Paste into the editor"),
        Spec("select_all", description = "Select all editor text"),
        Spec("hide_keyboard", description = "Hide the keyboard"),
        Spec("text_editor", description = "Open the editor cursor and selection touchpad"),
        Spec("delete_selection", description = "Delete the editor selection"),
        Spec("editor_select_step", description = "Extend the editor selection by one step",
            argumentDescription = "Direction",
            argumentValues = listOf("left", "right", "up", "down")),
        Spec("collapse_toolbar", description = "Collapse the toolbar"),
        Spec("expand_toolbar", description = "Expand the toolbar",
            argumentDescription = "Optional existing toolbar container name"),
        Spec("toggle_toolbar_container", description = "Toggle a toolbar container",
            argumentDescription = "Existing container name"),
        Spec("toggle_switch", description = "Cycle a schema switch",
            argumentDescription = "Existing switch name"),
        Spec("expand_switches", description = "Expand or collapse schema switches",
            argumentDescription = "Expanded state; defaults to true",
            argumentValues = listOf("true", "false")),
        Spec("voice_start", description = "Start voice input"),
        Spec("voice_stop", description = "Stop voice input"),
        Spec("commit_text", description = "Commit literal text, bypassing Rime",
            argumentDescription = "Text; defaults to empty"),
    )

    private val byName: Map<String, Spec> = buildMap {
        ALL.forEach { s -> put(s.name, s); s.aliases.forEach { put(it, s) } }
    }

    fun resolve(name: String): Spec? = byName[name]
    fun isPluginCommand(name: String): Boolean = name.startsWith("js.")
}

/** 符号/表情/颜文字目录（包内 symbols 资产口径）。 */
class SymbolsCatalog(val multiLine: Boolean, val groups: List<Group>) {
    class Group(val names: Map<String, String>, val symbols: List<String>) {
        fun name(locale: String): String =
            names[locale] ?: names["zh"] ?: names["en"] ?: names.values.firstOrNull() ?: ""
    }

    companion object {
        fun parse(text: String): SymbolsCatalog? = runCatching {
            val root = JSONObject(text)
            val type = root.optString("type")
            if (!type.endsWith(".symbols") && !type.endsWith(".emoji") &&
                !type.endsWith(".kaomoji")
            ) return null
            val groups = mutableListOf<Group>()
            val arr = root.optJSONArray("groups") ?: return null
            for (i in 0 until arr.length()) {
                val g = arr.optJSONObject(i) ?: continue
                val names = LinkedHashMap<String, String>()
                g.optJSONObject("names")?.let { o ->
                    val it = o.keys()
                    while (it.hasNext()) { val k = it.next(); names[k] = o.optString(k) }
                }
                val syms = mutableListOf<String>()
                g.optJSONArray("symbols")?.let { a ->
                    for (j in 0 until a.length()) syms += a.optString(j)
                }
                groups += Group(names, syms)
            }
            SymbolsCatalog(root.optBoolean("multiLine"), groups)
        }.getOrNull()
    }
}

/**
 * AI 布局编辑 operations 执行器（包内 editing.md 口径）：
 * 1–40 条顺序执行，非法/超限整批拒绝（返回 null），不写文件。
 */
object LayoutEditing {
    fun applyOperations(documentText: String, operations: JSONArray): String? {
        if (operations.length() !in 1..40) return null
        val root = runCatching { JSONObject(documentText) }.getOrNull() ?: return null
        if (!root.optString("type").endsWith(".keyboard-layout")) return null
        for (i in 0 until operations.length()) {
            val op = operations.optJSONObject(i) ?: return null
            if (!applyOne(root, op)) return null
        }
        return root.toString()
    }

    private fun layouts(root: JSONObject) = root.optJSONObject("layouts")
    private fun layout(root: JSONObject, id: String) = layouts(root)?.optJSONObject(id)
    private fun sections(root: JSONObject, id: String) =
        layout(root, id)?.optJSONArray("sections")

    private fun rowsOf(section: JSONObject): JSONArray? = section.optJSONArray("rows")

    /** 行的键数组（行可为数组或 {keys:[...]} 对象）。 */
    private fun rowKeys(row: Any?): JSONArray? = when (row) {
        is JSONArray -> row
        is JSONObject -> row.optJSONArray("keys")
        else -> null
    }

    private fun applyOne(root: JSONObject, op: JSONObject): Boolean {
        return when (op.optString("op")) {
            "update_key" -> {
                val path = op.optJSONObject("path") ?: return false
                val key = keyAt(root, path) ?: return false
                val fields = op.optJSONObject("fields") ?: return false
                val it = fields.keys()
                while (it.hasNext()) {
                    val k = it.next(); val v = fields.opt(k)
                    if (v == JSONObject.NULL) {
                        when (k) {
                            "label" -> key.put(k, "")
                            "weight", "height" -> key.put(k, 1)
                            "tap" -> Unit // tap:null 保留继承点击
                            else -> key.remove(k)
                        }
                    } else key.put(k, v)
                }
                true
            }
            "insert_key" -> {
                val path = op.optJSONObject("path") ?: return false
                val newKey = op.optJSONObject("key") ?: return false
                val keys = rowKeysAt(root, path) ?: return false
                val idx = path.optInt("key", -1)
                if (idx !in 0 until keys.length()) return false
                val at = if (op.optBoolean("before", true)) idx else idx + 1
                insertInto(keys, at, newKey)
                true
            }
            "delete_key" -> {
                val path = op.optJSONObject("path") ?: return false
                val keys = rowKeysAt(root, path) ?: return false
                if (keys.length() <= 1) return false
                val idx = path.optInt("key", -1)
                if (idx !in 0 until keys.length()) return false
                keys.remove(idx); true
            }
            "move_key" -> {
                val path = op.optJSONObject("path") ?: return false
                val to = op.optJSONObject("to") ?: return false
                if (path.optString("layout") != to.optString("layout") ||
                    path.optInt("section") != to.optInt("section")
                ) return false
                val fromKeys = rowKeysAt(root, path) ?: return false
                val toKeys = rowKeysAt(root, to) ?: return false
                val fromIdx = path.optInt("key", -1); val toIdx = to.optInt("key", -1)
                if (fromIdx !in 0 until fromKeys.length()) return false
                if (toIdx !in 0 until toKeys.length()) return false
                val moved = fromKeys.opt(fromIdx)
                fromKeys.remove(fromIdx)
                insertInto(toKeys, toIdx.coerceAtMost(toKeys.length()), moved)
                true
            }
            "replace_row" -> {
                val sec = sectionAt(root, op.optString("layout"), op.optInt("section", -1))
                    ?: return false
                val rows = rowsOf(sec) ?: return false
                val ri = op.optInt("row", -1)
                if (ri !in 0 until rows.length()) return false
                val newKeys = op.optJSONArray("keys") ?: return false
                if (newKeys.length() == 0) return false
                val old = rows.opt(ri)
                if (old is JSONObject) old.put("keys", newKeys) else rows.put(ri, newKeys)
                true
            }
            "insert_row" -> {
                val sec = sectionAt(root, op.optString("layout"), op.optInt("section", -1))
                    ?: return false
                val rows = rowsOf(sec) ?: return false
                val row = op.optJSONArray("row") ?: return false
                val at = op.optInt("at", rows.length()).coerceIn(0, rows.length())
                insertInto(rows, at, row); true
            }
            "delete_row" -> {
                val sec = sectionAt(root, op.optString("layout"), op.optInt("section", -1))
                    ?: return false
                val rows = rowsOf(sec) ?: return false
                if (rows.length() <= 1) return false
                val ri = op.optInt("row", -1)
                if (ri !in 0 until rows.length()) return false
                rows.remove(ri); true
            }
            "insert_section" -> {
                val secs = sections(root, op.optString("layout")) ?: return false
                val sec = op.optJSONObject("section") ?: return false
                val at = op.optInt("at", secs.length()).coerceIn(0, secs.length())
                insertInto(secs, at, sec); true
            }
            "delete_section" -> {
                val secs = sections(root, op.optString("layout")) ?: return false
                if (secs.length() <= 1) return false
                val si = op.optInt("section", -1)
                if (si !in 0 until secs.length()) return false
                secs.remove(si); true
            }
            "set_definition" -> {
                val category = op.optString("category")
                if (category !in setOf("keys", "actions", "macros", "icons")) return false
                val name = op.optString("name"); if (name.isEmpty()) return false
                if (!op.has("value")) return false
                if (category == "macros" && op.opt("value") !is JSONArray) return false
                val defs = root.optJSONObject("definitions")
                    ?: JSONObject().also { root.put("definitions", it) }
                val cat = defs.optJSONObject(category)
                    ?: JSONObject().also { defs.put(category, it) }
                cat.put(name, op.opt("value")); true
            }
            "delete_definition" -> {
                val category = op.optString("category")
                if (category !in setOf("keys", "actions", "macros", "icons")) return false
                val cat = root.optJSONObject("definitions")?.optJSONObject(category)
                    ?: return true
                cat.remove(op.optString("name")); true
            }
            "update_layout_settings" -> {
                val lay = layout(root, op.optString("layout")) ?: return false
                val fields = op.optJSONObject("fields") ?: return false
                val it = fields.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = fields.optDouble(k, Double.NaN)
                    val ok = when (k) {
                        "keyboardHeightPercent", "keyboardHeightPercentLandscape" ->
                            v in 0.1..0.9
                        "sidePaddingDp", "bottomPaddingDp",
                        "sidePaddingDpLandscape", "bottomPaddingDpLandscape" ->
                            v in 0.0..150.0
                        else -> false
                    }
                    if (!ok) return false
                    lay.put(k, v)
                }
                true
            }
            else -> false
        }
    }

    private fun sectionAt(root: JSONObject, layoutId: String, index: Int): JSONObject? {
        val secs = sections(root, layoutId) ?: return null
        if (index !in 0 until secs.length()) return null
        return secs.optJSONObject(index)
    }

    private fun rowKeysAt(root: JSONObject, path: JSONObject): JSONArray? {
        val sec = sectionAt(root, path.optString("layout"), path.optInt("section", -1))
            ?: return null
        if (sec.optString("type") == "grid") return sec.optJSONArray("keys")
        val rows = rowsOf(sec) ?: return null
        val ri = path.optInt("row", -1)
        if (ri !in 0 until rows.length()) return null
        return rowKeys(rows.opt(ri))
    }

    private fun keyAt(root: JSONObject, path: JSONObject): JSONObject? {
        val keys = rowKeysAt(root, path) ?: return null
        val idx = path.optInt("key", -1)
        if (idx !in 0 until keys.length()) return null
        return keys.optJSONObject(idx)
    }

    private fun insertInto(arr: JSONArray, at: Int, value: Any?) {
        val items = (0 until arr.length()).map { arr.opt(it) }.toMutableList()
        items.add(at.coerceIn(0, items.size), value)
        while (arr.length() > 0) arr.remove(arr.length() - 1)
        items.forEach { arr.put(it) }
    }
}

/** 布局导入与激活存储：校验 type 后原子落盘，失败不破坏现行布局。 */
object FrontendLayoutStore {
    private const val MAX_BYTES = 4 * 1024 * 1024

    private fun dir(context: Context) = File(context.filesDir, "frontend").apply { mkdirs() }
    private fun activeFile(context: Context) = File(dir(context), "active-layout.json")
    private fun popupFile(context: Context) = File(dir(context), "active-popup.json")
    private fun toolbarFile(context: Context) = File(dir(context), "active-toolbar.json")
    private fun definitionsFile(context: Context) = File(dir(context), "active-definitions.json")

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

    fun importToolbar(context: Context, bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return false
        val text = bytes.toString(Charsets.UTF_8)
        ToolbarConfig.parse(text) ?: return false
        return writeAtomic(toolbarFile(context), text)
    }

    fun importDefinitions(context: Context, bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return false
        val text = bytes.toString(Charsets.UTF_8)
        Definitions.parseDocument(text) ?: return false
        return writeAtomic(definitionsFile(context), text)
    }

    fun isLayoutBytes(bytes: ByteArray): Boolean =
        bytes.size in 1..MAX_BYTES &&
            LayoutDocument.parse(bytes.toString(Charsets.UTF_8)) != null

    fun isPopupBytes(bytes: ByteArray): Boolean =
        bytes.size in 1..MAX_BYTES &&
            PopupProfile.parse(bytes.toString(Charsets.UTF_8)) != null

    fun isToolbarBytes(bytes: ByteArray): Boolean =
        bytes.size in 1..MAX_BYTES &&
            ToolbarConfig.parse(bytes.toString(Charsets.UTF_8)) != null

    fun isDefinitionsBytes(bytes: ByteArray): Boolean =
        bytes.size in 1..MAX_BYTES &&
            Definitions.parseDocument(bytes.toString(Charsets.UTF_8)) != null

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

    /** 当前工具栏配置：用户导入优先，否则内置默认（dex 默认值）。 */
    fun activeToolbar(context: Context): ToolbarConfig {
        val f = toolbarFile(context)
        if (f.isFile) ToolbarConfig.parse(f.readText())?.let { return it }
        return runCatching {
            context.assets.open("frontend/toolbar.json")
                .bufferedReader().use { ToolbarConfig.parse(it.readText()) }
        }.getOrNull() ?: ToolbarConfig.DEFAULT
    }

    fun activeDefinitions(context: Context): Definitions {
        val f = definitionsFile(context)
        if (f.isFile) Definitions.parseDocument(f.readText())?.let { return it }
        return runCatching {
            context.assets.open("frontend/definitions.json")
                .bufferedReader().use { Definitions.parseDocument(it.readText()) }
        }.getOrNull() ?: Definitions.EMPTY
    }

    /** 符号目录：symbols/emoji/kaomoji 内置资产。 */
    fun symbolsCatalog(context: Context, kind: String): SymbolsCatalog? = runCatching {
        val name = when (kind) {
            "emoji" -> "symbols/emoji.json"
            "kaomoji" -> "symbols/kaomoji.json"
            else -> "symbols/symbols.json"
        }
        context.assets.open(name).bufferedReader().use { SymbolsCatalog.parse(it.readText()) }
    }.getOrNull()
}
