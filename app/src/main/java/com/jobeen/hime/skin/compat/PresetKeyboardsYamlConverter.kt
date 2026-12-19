// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.skin.model.formatSkinHexColor
import com.jobeen.hime.skin.model.parseSkinHexColor
import com.jobeen.hime.skin.pack.KeyboardSkinDocument
import com.jobeen.hime.skin.pack.KeyboardSkinPage
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.ThemePackResult
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Static preset_keyboards plus Eisu_toggle/select, verified against 外部输入法 29721ce. */
object PresetKeyboardsYamlConverter {
    data class Conversion(val components: SkinBundleArchive.Components, val issues: List<String>)

    fun isCandidate(bytes: ByteArray): Boolean = read(bytes)?.entries?.any { it.first == "preset_keyboards" } == true

    /** Source names never become runtime layout names or paths. Only generated owned routes are used. */
    internal fun pageId(name: String): String =
        "preset_" + DigestUtil.sha256Hex(name.toByteArray(Charsets.UTF_8)).take(20)

    fun convert(bytes: ByteArray): Conversion? = runCatching {
        val root = read(bytes) ?: return null
        val parsed = ThemeModelBuilder.parseStaticTheme(root, "导入主题") ?: return null
        if (parsed.keyboards.isEmpty()) return null
        val warnings = linkedSetOf<String>()
        for (issue in parsed.issues) warnings += buildString {
            append(issue.code)
            if (issue.args.isNotEmpty()) append(": ").append(issue.args.joinToString(", "))
            else if (issue.detail.isNotBlank()) append(": ").append(issue.detail)
        }
        val fields = root.entries.toMap()
        val knownKeyboardFields = setOf("name", "author", "keys", "width")
        val keyboards = fields["preset_keyboards"] as? LayoutImport.MapNode ?: return null
        for ((name, node) in keyboards.entries) {
            val unhandled = (node as? LayoutImport.MapNode)?.entries.orEmpty().map { it.first }
                .filter { it !in knownKeyboardFields }
            if (unhandled.isNotEmpty()) warnings += "preset_keyboards.$name: settings not mapped: ${unhandled.joinToString(", ")}"
        }
        val allColors = projectedColors(parsed.colors)
        val pageRoles = mapOf(
            "panel" to "keyboardColor", "key" to "keyBackgroundColor", "control" to "altKeyBackgroundColor",
            "accent" to "accentKeyBackgroundColor", "text" to "keyTextColor", "secondaryText" to "keyAltTextColor",
            "accentText" to "accentKeyTextColor", "pressed" to "keyPressHighlightColor",
            "selected" to "genericActiveBackgroundColor", "border" to "dividerColor",
            "specialKeyText" to "altKeyTextColor", "candidateText" to "candidateTextColor",
        ).mapValues { (_, source) -> formatSkinHexColor(allColors.getValue(source)) }
        val pageStyle = parsed.style.copy(colors = pageRoles)
        val pages = linkedMapOf<String, KeyboardSkinPage>()
        val routes = linkedMapOf<String, String>()
        for ((name, layout) in parsed.keyboards) {
            val id = pageId(name)
            val model = CompatLayoutMapper.toLayoutModel(layout)
            pages[id] = KeyboardSkinPage(
                layout = Json.parseToJsonElement(LayoutModelJson.encode(model)).jsonObject,
                lightStyle = pageStyle,
            )
            // Custom types already route through the current active document. There
            // is no executable content and no installation-specific ID in the file.
            for (device in listOf("phone", "tablet")) for (orientation in listOf("portrait", "landscape")) {
                routes["$device:$orientation:$id"] = id
            }
        }
        val defaultId = pageId(parsed.defaultKeyboard)
        for (device in listOf("phone", "tablet")) for (orientation in listOf("portrait", "landscape")) {
            routes["$device:$orientation:pinyin"] = defaultId
        }
        val document = KeyboardSkinDocument(defaultId, pages, routes)
        if (!document.validateAssets(emptyMap())) return null
        warnings += "Static pages retained: ${pages.size}; no source Lua, FUNCTION commands, __include or Rime patch expressions are executed"
        warnings += "The selected source color scheme is used in both Hime modes; missing color roles use Hime fallbacks"
        warnings += "Source fonts, image paths, per-key states, liquid keyboard, tool bar/window/preedit and source height are not reproduced"
        val themeName = (fields["name"] as? LayoutImport.Scalar)?.text?.trim()?.takeIf { it.isNotEmpty() }
            ?: (fields["config_version"] as? LayoutImport.Scalar)?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { "导入主题 $it" }
            ?: "导入主题"
        val name = themeName.take(128)
        fun theme(dark: Boolean): ByteArray = buildJsonObject {
            put("name", name); put("isDark", dark); put("version", "2.1"); put("backgroundImage", JsonNull)
            allColors.forEach { (role, color) -> put(role, color) }
            parsed.style.keycap.cornerRadius?.let { radius -> put("geometry", buildJsonObject { put("cornerRadius", radius) }) }
        }.toString().toByteArray(Charsets.UTF_8)
        val light = theme(false); val dark = theme(true)
        if (ThemePackParser.parse(light, "preset:light", "theme-light.json") !is ThemePackResult.Ok ||
            ThemePackParser.parse(dark, "preset:dark", "theme-dark.json") !is ThemePackResult.Ok) return null
        val primary = CompatLayoutMapper.toLayoutModel(parsed.layout)
        Conversion(SkinBundleArchive.Components(
            name, light, dark, layoutJson = LayoutModelJson.encode(primary).toByteArray(Charsets.UTF_8),
            keyboardSkinJson = document.encode(),
        ), warnings.take(128))
    }.getOrNull()

    private fun read(bytes: ByteArray): LayoutImport.MapNode? {
        if (bytes.isEmpty() || bytes.size > LayoutImport.MAX_YAML_BYTES) return null
        return runCatching {
            val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            ExternalSkinYaml.parseTree(text) as? LayoutImport.MapNode
        }.getOrNull()
    }

    /** Existing static source scheme fields; unsupported resources never become file reads. */
    private fun projectedColors(source: Map<String, String>): Map<String, Int> {
        fun color(vararg names: String, fallback: Int): Int =
            names.firstNotNullOfOrNull { source[it]?.let(::parseSkinHexColor) } ?: fallback
        val background = color("keyboard_back_color", "back_color", fallback = -1)
        val bar = color("back_color", fallback = background)
        val key = color("key_back_color", fallback = 0xFFECEFF1.toInt())
        val text = color("key_text_color", fallback = 0xFF37474F.toInt())
        val alt = color("off_key_back_color", fallback = 0xFFD3D7DA.toInt())
        val altText = color("off_key_text_color", fallback = text)
        val accent = color("on_key_back_color", "hilited_candidate_back_color", fallback = 0xFF23948E.toInt())
        val accentText = color("on_key_text_color", "hilited_candidate_text_color", fallback = text)
        val candidate = color("candidate_text_color", "text_color", fallback = text)
        return linkedMapOf(
            "backgroundColor" to background, "barColor" to bar, "keyboardColor" to background,
            "keyBackgroundColor" to key, "keyTextColor" to text,
            "candidateTextColor" to candidate,
            "candidateLabelColor" to color("label_color", fallback = candidate),
            "candidateCommentColor" to color("comment_text_color", fallback = candidate),
            "altKeyBackgroundColor" to alt, "altKeyTextColor" to altText,
            "accentKeyBackgroundColor" to accent, "accentKeyTextColor" to accentText,
            "keyPressHighlightColor" to color("hilited_key_back_color", fallback = alt),
            "keyShadowColor" to color("shadow_color", fallback = 0),
            "popupBackgroundColor" to color("preview_back_color", fallback = key),
            "popupTextColor" to color("preview_text_color", fallback = text),
            "spaceBarColor" to key,
            "dividerColor" to color("candidate_separator_color", "border_color", fallback = 0xFFC1C7CA.toInt()),
            "clipboardEntryColor" to key, "genericActiveBackgroundColor" to accent,
            "genericActiveForegroundColor" to accentText,
            "preferredCandidateTextColor" to color("hilited_candidate_text_color", fallback = candidate),
            "keyAltTextColor" to color("key_symbol_color", fallback = text),
        )
    }
}
