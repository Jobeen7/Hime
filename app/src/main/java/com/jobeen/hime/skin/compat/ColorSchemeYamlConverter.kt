// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.SkinBackgroundGradient
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.model.formatSkinHexColor
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.ThemePackResult
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Inert subset of 外部皮肤 外部.yaml at 6ed9d3bda951e6226933b1d933a03bc106e5c6d3.
 * This is a static projection, not the source Compose renderer or a Lua runtime.
 * A bare YAML cannot supply image/font bytes. Every visual approximation is reported.
 */
object ColorSchemeYamlConverter {
    data class Conversion(val components: SkinBundleArchive.Components, val issues: List<String>)

    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_SCHEMES = 64
    private const val MAX_ISSUES = 128

    fun isCandidate(bytes: ByteArray): Boolean = read(bytes)?.map("color_schemes") != null

    fun convert(bytes: ByteArray): List<Conversion> = runCatching {
        val root = read(bytes) ?: return emptyList()
        val schemes = root.map("color_schemes") ?: return emptyList()
        if (schemes.entries.isEmpty() || schemes.entries.size > MAX_SCHEMES) return emptyList()
        val common = Issues()
        if (root.node("patch") != null) common.add("patch: Rime patch expressions are not applied")
        val keyboard = root.map("keyboard")
        val layout = keyboard?.let { readLayout(it, common) }
        val globals = keyboard?.map("colors")
        globals?.entries?.filter { it.first !in setOf("key_bg_color", "key_bg_color_dark", "key_text_color",
            "key_text_color_dark", "candidate_text_color", "candidate_text_color_dark", "special_key_bg_color",
            "special_key_bg_color_dark") }?.forEach { common.add("keyboard.colors.${it.first}: field not mapped") }
        val geometry = readGeometry(keyboard, common)
        keyboard?.map("fonts")?.entries?.filter { it.second.text().isNotBlank() }?.forEach {
            common.add("keyboard.fonts.${it.first}: font bytes are absent from bare YAML; Hime font retained")
        }
        keyboard?.entries?.filter { it.first !in setOf("colors", "key", "qwerty", "fonts", "shadow") }
            ?.forEach { common.add("keyboard.${it.first}: source page/settings not mapped") }
        root.entries.filter { it.first !in setOf("color_schemes", "keyboard", "style", "patch") }.forEach {
            common.add("${it.first}: application settings are not imported as skin settings")
        }
        val result = ArrayList<Conversion>()
        for ((id, value) in schemes.entries) {
            val scheme = value as? LayoutImport.MapNode ?: return emptyList()
            val issues = Issues(common.values)
            val name = scheme.string("name").ifBlank { id }.take(64).trim()
            if (name.isEmpty()) return emptyList()
            if (scheme.string("dynamic_color").equals("true", true)) {
                issues.add("$id.dynamic_color: device-derived dynamic colors replaced by static fallback")
            }
            val known = setOf("name", "primary_color", "dynamic_color", "keyboard_background", "key_background",
                "candidate_bar_background", "keyboard_bg_color", "key_bg_color", "key_bg_color_dark",
                "special_key_bg_color", "special_key_bg_color_dark", "candidate_bar_bg_color",
                "candidate_bar_bg_color_dark", "key_text_color", "key_text_color_dark", "candidate_text_color",
                "candidate_text_color_dark", "candidate_selected_text_color", "candidate_selected_text_color_dark",
                "enter_key_bg_color", "enter_key_bg_color_dark", "special_key_text_color", "special_key_text_color_dark")
            scheme.entries.filter { it.first !in known }.forEach { issues.add("$id.${it.first}: field not mapped") }
            val light = theme(name, scheme, globals, false, geometry, keyboard, issues)
            val dark = theme(name, scheme, globals, true, geometry, keyboard, issues)
            if (ThemePackParser.parse(light, "scheme:light", "theme-light.json") !is ThemePackResult.Ok ||
                ThemePackParser.parse(dark, "scheme:dark", "theme-dark.json") !is ThemePackResult.Ok) return emptyList()
            result += Conversion(SkinBundleArchive.Components(name, light, dark,
                layoutJson = layout?.let { LayoutModelJson.encode(it).toByteArray(Charsets.UTF_8) }), issues.values)
        }
        result
    }.getOrDefault(emptyList())

    private fun read(bytes: ByteArray): LayoutImport.MapNode? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        return runCatching {
            val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            ExternalSkinYaml.parseTree(text) as? LayoutImport.MapNode
        }.getOrNull()
    }

    private fun theme(
        name: String, scheme: LayoutImport.MapNode, global: LayoutImport.MapNode?, dark: Boolean,
        geometry: Map<String, Double>, keyboard: LayoutImport.MapNode?, issues: Issues,
    ): ByteArray {
        val suffix = if (dark) "_dark" else ""
        fun color(key: String, fallback: Int): Int = readColor(scheme.node(key), key, issues) ?: fallback
        fun globalColor(key: String, fallback: Int) = readColor(global?.node(key), "keyboard.colors.$key", issues) ?: fallback
        val seed = color("primary_color", 0xff8f73e2.toInt())
        val accent = if (dark) mix(seed, 0.45) else seed
        val defaultBg = if (dark) 0xff1c1b1f.toInt() else -1
        val legacyBg = readColor(scheme.node("keyboard_bg_color"), "keyboard_bg_color", issues)
        val keyboardBackground = background(scheme.map("keyboard_background"), dark, "keyboard_background", issues)
        val keyBackground = background(scheme.map("key_background"), dark, "key_background", issues)
        val bg = keyboardBackground?.color
            ?: legacyBg?.let { if (dark) scale(it, 0.7) else it } ?: defaultBg
        val key = keyBackground?.color
            ?: color("key_bg_color$suffix", globalColor("key_bg_color$suffix", if (dark) 0x60ffffff else -1))
        val text = color("key_text_color$suffix", globalColor("key_text_color$suffix", if (dark) 0xffe8eaed.toInt() else 0xff202124.toInt()))
        val candidateText = color("candidate_text_color$suffix", globalColor("candidate_text_color$suffix", text))
        val candidateBackground = background(scheme.map("candidate_bar_background"), dark, "candidate_bar_background", issues)
        val bar = candidateBackground?.color ?: color("candidate_bar_bg_color$suffix", bg)
        if (candidateBackground?.gradient != null) {
            issues.add("candidate_bar_background: candidate surface uses the first color stop; candidate gradient renderer is not mapped")
        }
        val specialFallback = if (dark) mix(bg, 0.12) else mix(seed, 0.8)
        if (dark && scheme.node("special_key_bg_color_dark") == null) {
            issues.add("special_key_bg_color_dark: Hime static container fallback; source softDarkKeyContainer is not reproduced")
        }
        val special = color("special_key_bg_color$suffix", globalColor("special_key_bg_color$suffix", specialFallback))
        val specialText = color("special_key_text_color$suffix", text)
        val enter = color("enter_key_bg_color$suffix", accent)
        val selected = color("candidate_selected_text_color$suffix", accent)
        val shadow = if (keyboard?.map("shadow")?.string("enabled").equals("false", true)) 0 else 0x33000000
        if (keyboard?.map("shadow") != null) issues.add("keyboard.shadow: enabled is mapped; source elevation/shape rendering is not reproduced")
        val colors = linkedMapOf(
            "backgroundColor" to bg, "barColor" to bar, "keyboardColor" to bg,
            "keyBackgroundColor" to key, "keyTextColor" to text, "candidateTextColor" to candidateText,
            "candidateLabelColor" to candidateText, "candidateCommentColor" to candidateText,
            "altKeyBackgroundColor" to special, "altKeyTextColor" to specialText,
            "accentKeyBackgroundColor" to enter, "accentKeyTextColor" to specialText,
            "keyPressHighlightColor" to mix(key, if (dark) 0.2 else 0.08), "keyShadowColor" to shadow,
            "popupBackgroundColor" to key, "popupTextColor" to text, "spaceBarColor" to special,
            "dividerColor" to 0x33808080, "clipboardEntryColor" to key,
            "genericActiveBackgroundColor" to accent, "genericActiveForegroundColor" to specialText,
            "preferredCandidateTextColor" to selected, "toolbarIconColor" to candidateText,
            "toolbarTextColor" to candidateText, "enterKeyNeutralBackgroundColor" to special,
            "enterKeyAccentBackgroundColor" to enter, "enterKeyNeutralTextColor" to specialText,
            "enterKeyAccentTextColor" to specialText,
        )
        issues.add("Hime-only color roles use static fallbacks; source renderer, glass and dynamic effects are not imported")
        return buildJsonObject {
            put("name", name); put("isDark", dark); put("version", "2.1"); put("backgroundImage", JsonNull)
            colors.forEach { (role, value) -> put(role, value) }
            for ((field, gradient) in listOf(
                "backgroundGradient" to keyboardBackground?.gradient,
                "keyBackgroundGradient" to keyBackground?.gradient,
            )) {
                gradient?.let {
                    put(field, buildJsonObject {
                        put("colors", JsonArray(it.colors.map(::JsonPrimitive)))
                        put("direction", it.direction)
                    })
                }
            }
            put("geometry", buildJsonObject { geometry.forEach { (key, value) -> put(key, value) } })
        }.toString().toByteArray(Charsets.UTF_8)
    }

    /** 0xRRGGBB is opaque; 0xAARRGGBB preserves alpha, matching upstream longToColor. */
    private fun readColor(node: LayoutImport.YamlNode?, path: String, issues: Issues): Int? {
        if (node == null) return null
        val raw = node.text().trim().replace("_", "")
        val number = if (raw.startsWith("0x", true)) raw.drop(2).toLongOrNull(16) else raw.toLongOrNull()
        if (number == null || number !in 0..0xffffffffL) {
            issues.add("$path: invalid unsigned 32-bit ARGB color; fallback used")
            return null
        }
        return (if (number <= 0xffffff) number or 0xff000000L else number).toInt()
    }

    private data class Background(val color: Int, val gradient: SkinBackgroundGradient? = null)

    private fun background(node: LayoutImport.MapNode?, dark: Boolean, path: String, issues: Issues): Background? {
        node ?: return null
        val suffix = if (dark) "_dark" else ""
        return when (node.string("type")) {
            "solid" -> readColor(node.node("color$suffix") ?: node.node("color"), "$path.color$suffix", issues)?.let(::Background)
            "gradient" -> {
                val stops = (node.node("colors$suffix") ?: node.node("colors")) as? LayoutImport.ListNode
                if (stops == null || stops.items.size !in 2..64) {
                    issues.add("$path: gradient requires 2..64 color stops; solid fallback used")
                    return null
                }
                val colors = stops.items.mapIndexed { index, item ->
                    readColor(item, "$path.colors$suffix[$index]", issues) ?: return null
                }
                val angleNode = node.node("angle")
                val rawAngle = if (angleNode == null) 90.0 else angleNode.text().toDoubleOrNull()
                if (rawAngle == null || !rawAngle.isFinite()) {
                    issues.add("$path.angle: invalid/non-finite angle; solid fallback used")
                    return Background(colors.first())
                }
                val angle = ((rawAngle % 360.0) + 360.0) % 360.0
                val supported = listOf(0.0, 45.0, 90.0, 180.0, 225.0, 270.0)
                val projected = supported.minBy { candidate ->
                    val delta = kotlin.math.abs(candidate - angle)
                    minOf(delta, 360.0 - delta)
                }
                if (kotlin.math.abs(projected - angle) > 0.0001) {
                    issues.add("$path.angle: $rawAngle degrees projected to $projected degrees; Hime supports horizontal/vertical/diagonal ramps")
                }
                var retained = colors
                if (colors.size > 4) {
                    retained = (0..3).map { colors[(it * (colors.size - 1) / 3.0).toInt()] }
                    issues.add("$path: ${colors.size} stops sampled to 4 across the complete ramp; intermediate stops are approximated")
                }
                if (projected >= 180.0) retained = retained.reversed()
                val direction = when (projected % 180.0) {
                    0.0 -> "horizontal"
                    45.0 -> "diagonal"
                    else -> "vertical"
                }
                issues.add("$path: linear ramp uses Hime normalized directions (0=right, 90=down); source brush interpolation is not reproduced")
                Background(colors.first(), SkinBackgroundGradient(retained.map(::formatSkinHexColor), direction))
            }
            "image" -> {
                issues.add("$path: image bytes absent from bare YAML; src/fit/animation not imported")
                null
            }
            else -> { issues.add("$path: unsupported background type; solid fallback used"); null }
        }
    }

    private fun readGeometry(keyboard: LayoutImport.MapNode?, issues: Issues): Map<String, Double> {
        val key = keyboard?.map("key")
        val qwerty = key?.map("qwerty")
        val result = linkedMapOf<String, Double>()
        fun number(node: LayoutImport.YamlNode?, path: String, max: Double, fallback: Double): Double {
            if (node == null) return fallback
            val value = node.text().toDoubleOrNull()
            if (value == null || !value.isFinite() || value !in 0.0..max) {
                issues.add("$path: invalid/out-of-range geometry; safe fallback used"); return fallback
            }
            return value
        }
        result["cornerRadius"] = number(key?.node("corner_radius"), "keyboard.key.corner_radius", 40.0, 8.0)
        for ((source, target, defaultGap) in listOf(Triple("spacing_x", "keyHMargin", 4.5), Triple("spacing_y", "keyVMargin", 5.5))) {
            val gap = number(qwerty?.node(source) ?: key?.node(source), "keyboard.key.$source", 40.0, 2.0)
            result[target] = (if (gap == 2.0) defaultGap else gap) / 2.0
        }
        issues.add("keyboard.key: total gaps become two half-margins; source responsive gap scaling is replaced by phone qwerty defaults")
        key?.entries?.filter { it.first !in setOf("corner_radius", "spacing_x", "spacing_y", "qwerty") }?.forEach {
            issues.add("keyboard.key.${it.first}: per-page geometry not mapped")
        }
        return result
    }

    private fun readLayout(keyboard: LayoutImport.MapNode, issues: Issues): LayoutModel? {
        val qwerty = keyboard.map("qwerty") ?: return null
        val rawRows = qwerty.map("layout")?.node("rows") as? LayoutImport.ListNode ?: run {
            issues.add("keyboard.qwerty: no complete static rows; existing Hime layout retained"); return null
        }
        if (rawRows.items.size != 3) {
            issues.add("keyboard.qwerty.layout.rows: only three plain letter rows are supported; Hime layout retained"); return null
        }
        val rowIds = rawRows.items.map { row ->
            val entries = (row as? LayoutImport.ListNode)?.items ?: emptyList()
            if (entries.isEmpty() || entries.size > 32 || entries.any { it !is LayoutImport.Scalar || it.text().length != 1 }) {
                issues.add("keyboard.qwerty.layout.rows: merged/nested or non-character keys are not mapped; Hime layout retained")
                return null
            }
            entries.map { it.text() }
        }
        val keys = qwerty.map("keys")
        val rows = rowIds.mapIndexed { row, ids ->
            ids.mapIndexed { col, id -> key("r${row}k$col", id, keys?.map(id), 1.0 / (ids.size + if (row == 2) 2 else 0), issues) }.toMutableList()
        }.toMutableList()
        val thirdWidth = 1.0 / (rowIds[2].size + 2)
        rows[2].add(0, control("shift", "⇧", thirdWidth, WhitelistAction.CAPS))
        rows[2].add(control("delete", "⌫", thirdWidth, WhitelistAction.DELETE))
        rows += mutableListOf(
            control("symbols", "123", 0.15, WhitelistAction.SWITCH_LAYOUT, "Number"),
            key("comma", ",", keys?.map("'"), 0.15, issues),
            control("space", "空格", 0.4, WhitelistAction.SPACE),
            key("language", "中/英", keys?.map("earth"), 0.15, issues,
                SkinAction.Command(WhitelistAction.TOGGLE_ASCII_MODE)),
            control("enter", "↵", 0.15, WhitelistAction.ENTER),
        )
        if (qwerty.string("button_layout").let { it.isNotBlank() && it != "standard" }) issues.add("keyboard.qwerty.button_layout: compact rendering not mapped")
        qwerty.entries.filter { it.first !in setOf("layout", "keys", "button_layout") }.forEach { issues.add("keyboard.qwerty.${it.first}: field not mapped") }
        val usedIds = rowIds.flatten().toSet() + setOf("'", "earth")
        keys?.entries?.filter { it.first !in usedIds }?.forEach { issues.add("keyboard.qwerty.keys.${it.first}: key outside imported rows not mapped") }
        issues.add("keyboard.qwerty: letter rows/gestures retained with Hime shift/delete/number/space/enter controls; source placement, bubbles and schema routing are not reproduced")
        return LayoutModel("scheme-qwerty", "静态 QWERTY", rows)
    }

    private fun key(id: String, fallbackLabel: String, node: LayoutImport.MapNode?, width: Double, issues: Issues,
        defaultTap: SkinAction = SkinAction.Text(fallbackLabel)): LayoutKeyModel {
        val tapNode = node?.node("tap")
        val tap = if (tapNode == null) defaultTap else action(tapNode, "key.$id.tap", issues)
        val label = (tapNode as? LayoutImport.MapNode)?.string("label")?.takeIf { it.isNotBlank() && !it.startsWith("@") }
            ?: (tapNode as? LayoutImport.Scalar)?.text?.takeIf { it.isNotBlank() } ?: fallbackLabel
        val longNode = node?.node("long_press")
        val longValues = (longNode as? LayoutImport.MapNode)?.node("values") ?: longNode
        val longPress = when (longValues) {
            null -> null
            is LayoutImport.ListNode -> if (longValues.items.size <= 16) longValues.items.map { action(it, "key.$id.long_press", issues) }
                else { issues.add("key.$id.long_press: more than 16 options; popup not imported"); null }
            else -> { issues.add("key.$id.long_press: unsupported popup shape; popup not imported"); null }
        }
        node?.entries?.filter { it.first !in setOf("tap", "swipe_up", "swipe_down", "swipe_left", "swipe_right", "long_press") }
            ?.forEach { issues.add("key.$id.${it.first}: field not mapped") }
        return LayoutKeyModel(id, label.take(64), width, 1, false, tap = tap,
            swipeUp = node?.node("swipe_up")?.let { action(it, "key.$id.swipe_up", issues) },
            swipeDown = node?.node("swipe_down")?.let { action(it, "key.$id.swipe_down", issues) },
            swipeLeft = node?.node("swipe_left")?.let { action(it, "key.$id.swipe_left", issues) },
            swipeRight = node?.node("swipe_right")?.let { action(it, "key.$id.swipe_right", issues) },
            longPress = longPress,
            secondaryLabel = node?.node("swipe_up")?.let { ((it as? LayoutImport.MapNode)?.string("label")?.takeIf(String::isNotBlank) ?: it.text()).take(64) }?.takeIf(String::isNotBlank))
    }

    private fun action(node: LayoutImport.YamlNode, path: String, issues: Issues): SkinAction {
        fun none() = SkinAction.Command(WhitelistAction.NONE)
        if (node is LayoutImport.Scalar) return if (node.text.length <= 256) SkinAction.Text(node.text) else {
            issues.add("$path: text exceeds 256 characters; action disabled"); none()
        }
        val map = node as? LayoutImport.MapNode ?: return none().also { issues.add("$path: invalid action shape; action disabled") }
        val value = if (map.node("value") != null) map.string("value") else map.string("label")
        val type = map.string("action")
        map.entries.filter { it.first !in setOf("label", "action", "value", "display") }.forEach { issues.add("$path.${it.first}: action field not mapped") }
        if (map.string("display").isNotBlank() || map.string("label").isNotBlank()) issues.add("key gesture labels/bubble display use Hime's popup/secondary-label presentation")
        if (value.length > 256) return none().also { issues.add("$path: value exceeds 256 characters; action disabled") }
        return when (type) {
            "none" -> none()
            "" -> if (map.node("value") != null || map.node("label") != null) SkinAction.Text(value) else none().also { issues.add("$path: missing value; action disabled") }
            "commit" -> if (value.isNotEmpty()) SkinAction.Command(WhitelistAction.COMMIT_DIRECT, value) else none()
            "toggle_ascii" -> SkinAction.Command(WhitelistAction.TOGGLE_ASCII_MODE)
            "select_all" -> SkinAction.Command(WhitelistAction.HASH_SELECT_TEXT)
            "copy" -> SkinAction.Command(WhitelistAction.HASH_COPY)
            "cut" -> SkinAction.Command(WhitelistAction.HASH_CUT)
            "paste" -> SkinAction.Command(WhitelistAction.HASH_PASTE)
            "line_start" -> SkinAction.Command(WhitelistAction.HASH_LINE_START)
            "line_end" -> SkinAction.Command(WhitelistAction.HASH_LINE_END)
            "undo" -> SkinAction.Command(WhitelistAction.UNDO)
            "command" -> when (value) {
                "show_ime_picker" -> SkinAction.Command(WhitelistAction.OPEN_SYSTEM_IME_PICKER)
                "clear_composition" -> SkinAction.Command(WhitelistAction.CLEAR)
                "select_all" -> SkinAction.Command(WhitelistAction.HASH_SELECT_TEXT)
                "copy" -> SkinAction.Command(WhitelistAction.HASH_COPY)
                "cut" -> SkinAction.Command(WhitelistAction.HASH_CUT)
                "paste" -> SkinAction.Command(WhitelistAction.HASH_PASTE)
                "undo" -> SkinAction.Command(WhitelistAction.UNDO)
                else -> none().also { issues.add("$path: source command not mapped; action disabled") }
            }
            else -> none().also { issues.add("$path: source action '$type' not mapped; action disabled") }
        }
    }

    private fun control(id: String, label: String, width: Double, command: WhitelistAction, value: String? = null) =
        LayoutKeyModel(id, label, width, 1, false, tap = SkinAction.Command(command, value), swipeUp = null,
            swipeDown = null, longPress = null)

    private fun mix(color: Int, amount: Double): Int = transform(color or -0x1000000) { (it + (255 - it) * amount).toInt() }
    private fun scale(color: Int, amount: Double): Int = transform(color or -0x1000000) { (it * amount).toInt() }
    private fun transform(color: Int, f: (Int) -> Int): Int = (color and -0x1000000) or
        (f((color ushr 16) and 255).coerceIn(0, 255) shl 16) or
        (f((color ushr 8) and 255).coerceIn(0, 255) shl 8) or f(color and 255).coerceIn(0, 255)

    private fun LayoutImport.MapNode.node(key: String) = entries.firstOrNull { it.first == key }?.second
    private fun LayoutImport.MapNode.map(key: String) = node(key) as? LayoutImport.MapNode
    private fun LayoutImport.MapNode.string(key: String) = node(key).text()
    private fun LayoutImport.YamlNode?.text() = (this as? LayoutImport.Scalar)?.text.orEmpty()
    private class Issues(initial: List<String> = emptyList()) {
        private val items = LinkedHashSet<String>().apply { addAll(initial) }
        val values: List<String> get() = items.toList()
        fun add(message: String) {
            if (items.size < MAX_ISSUES - 1) items.add(message.take(256))
            else if (message !in items) items.add("Further unsupported fields omitted from report (limit $MAX_ISSUES)")
        }
    }
}
