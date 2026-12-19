// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.skin.image.UserBackgroundStoreLogic
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.ThemePackResult
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Static portable `外部皮肤.keyboard-theme` adapter. Schema/color roles are verified against
 * 外部皮肤仓 a1801d21891a4b79046e7e2154cb368599daefe2/TypedThemeImport.kt.
 * This does not execute or claim to recover a desktop application's implementation.
 */
object TypedThemeArchiveConverter {
    enum class IssueCode { INVALID_COLOR, IMAGE_MISSING, IMAGE_INVALID, UNSUPPORTED_SURFACE, UNKNOWN_FIELDS, UNUSED_FILES, PALETTE_NOT_RETAINED }
    data class Issue(val code: IssueCode, val detail: String)
    data class Conversion(val components: SkinBundleArchive.Components, val issues: List<Issue>)

    private data class Input(val root: JsonObject, val jsonPath: String, val files: Map<String, ByteArray>)
    private const val MAX_INPUT = 64 * 1024 * 1024
    private const val MAX_JSON = 16 * 1024 * 1024
    private const val MAX_IMAGE = 2 * 1024 * 1024
    private const val MAX_ENTRIES = 128
    private const val MAX_ISSUES = 128

    fun isCandidate(bytes: ByteArray): Boolean = read(bytes)?.root?.let { it.string("type") == "fo" + "xy.keyboard-theme" } == true

    fun convert(bytes: ByteArray): Conversion? = runCatching {
        val input = read(bytes) ?: return null
        if (input.root.string("type") != "fo" + "xy.keyboard-theme") return null
        val name = input.root.string("name")?.trim()?.takeIf { it.isNotEmpty() && it.length <= 128 } ?: return null
        val issues = ArrayList<Issue>()
        fun issue(code: IssueCode, detail: String) {
            if (issues.size < MAX_ISSUES) issues += Issue(code, detail.take(1024))
        }
        val unknownRoot = input.root.keys - setOf("type", "name", "light", "dark")
        if (unknownRoot.isNotEmpty()) issue(IssueCode.UNKNOWN_FIELDS, unknownRoot.sorted().joinToString(", "))
        val claimed = HashSet<String>()
        val surfaceAssets = LinkedHashMap<String, ByteArray>()
        val keySurfaceAssets = LinkedHashMap<String, ByteArray>()
        fun theme(field: String, dark: Boolean): ByteArray? {
            val raw = input.root[field] ?: return null
            if (raw is JsonNull) return null
            val palette = raw as? JsonObject ?: error("$field is not a palette")
            val types = palette["keyTypes"]?.let { if (it is JsonNull) null else it as? JsonObject ?: error("invalid keyTypes") }
            val function = types?.get("FUNCTION") as? JsonObject
            val action = types?.get("ACTION") as? JsonObject
            var mappedContent = false
            val keySurfaces = LinkedHashMap<String, MutableMap<String, String>>()
            fun color(key: String, fallback: Int, obj: JsonObject? = palette, prefix: String = field): Int {
                val value = obj?.get(key) ?: return fallback
                if (value is JsonNull) return fallback
                val parsed = (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(::parseColor)
                if (parsed == null) issue(IssueCode.INVALID_COLOR, "$prefix.$key")
                else mappedContent = true
                return parsed ?: fallback
            }
            val defaults = defaults(dark)
            val colors = defaults.toMutableMap()
            fun map(source: String, target: String) { colors[target] = color(source, defaults.getValue(target)) }
            map("keyboardColor", "backgroundColor"); colors["keyboardColor"] = colors.getValue("backgroundColor")
            map("candidateBarColor", "barColor")
            map("keyBackgroundColor", "keyBackgroundColor"); map("keyTextColor", "keyTextColor")
            colors["altKeyBackgroundColor"] = color("background", defaults.getValue("altKeyBackgroundColor"), function, "$field.keyTypes.FUNCTION")
            colors["altKeyTextColor"] = color("text", color("toolTextColor", defaults.getValue("altKeyTextColor")), function, "$field.keyTypes.FUNCTION")
            colors["accentKeyBackgroundColor"] = color("background", defaults.getValue("accentKeyBackgroundColor"), action, "$field.keyTypes.ACTION")
            colors["accentKeyTextColor"] = color("text", defaults.getValue("accentKeyTextColor"), action, "$field.keyTypes.ACTION")
            for (role in listOf("candidateTextColor", "candidateLabelColor", "candidateCommentColor", "keyShadowColor", "popupBackgroundColor", "popupTextColor")) map(role, role)
            map("keyPressedColor", "keyPressHighlightColor")
            colors["waterRippleColor"] = color("waterRippleColor", defaults.getValue("keyPressHighlightColor"))
            map("candidateHighlightColor", "genericActiveBackgroundColor")
            map("candidateHighlightTextColor", "genericActiveForegroundColor")
            // Toolbar text is a source role in its own right, not just FUNCTION's fallback.
            colors["toolbarTextColor"] = color("toolTextColor", colors.getValue("altKeyTextColor"))
            colors["toolbarIconColor"] = colors.getValue("toolbarTextColor")

            val imageFields = linkedMapOf(
                "keyBackgroundImage" to "key", "keyPressedImage" to "keyPressed",
                "candidateBackgroundImage" to "candidate", "candidatePressedImage" to "candidatePressed",
                "candidateHighlightImage" to "candidateHighlight", "preeditBackgroundImage" to "preedit",
                "toolBackgroundImage" to "tool", "toolPressedImage" to "toolPressed",
                "symbolTabBackgroundImage" to "symbol", "symbolTabHighlightImage" to "symbolHighlight",
            )
            var candidate: String? = null
            fun image(obj: JsonObject, source: String, role: String, path: String) {
                val rawImage = obj[source] ?: return
                if (rawImage is JsonNull) return
                val ref = (rawImage as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (ref.isNullOrBlank()) {
                    if (ref == null) issue(IssueCode.IMAGE_INVALID, path)
                    return
                }
                val data = if (ref.startsWith("data:")) {
                    decodeDataUrl(ref).also { if (it == null) issue(IssueCode.IMAGE_INVALID, path) }
                } else {
                    val resolved = resolveImage(ref, input)
                    if (resolved == null) { issue(IssueCode.IMAGE_MISSING, "$path: ${ref.take(160)}"); null }
                    else {
                        claimed += resolved.first
                        resolved.second.takeIf { it.size <= MAX_IMAGE && UserBackgroundStoreLogic.isValidImage(it) }
                            .also { if (it == null) issue(IssueCode.IMAGE_INVALID, path) }
                    }
                }
                if (data != null && role == "candidate") {
                    val id = UserBackgroundStoreLogic.assetIdFor(data) ?: return
                    if (!SkinBundleArchive.validSurfaceAssets(setOf(id), mapOf(id to data))) {
                        issue(IssueCode.IMAGE_INVALID, path)
                        return
                    }
                    surfaceAssets[id] = data
                    candidate = id
                    mappedContent = true
                } else if (data != null) {
                    val target = keySurfaceTarget(role) ?: run {
                        issue(IssueCode.UNSUPPORTED_SURFACE, path)
                        return
                    }
                    val id = UserBackgroundStoreLogic.assetIdFor(data) ?: return
                    if (!SkinBundleArchive.validSurfaceAssets(setOf(id), mapOf(id to data))) {
                        issue(IssueCode.IMAGE_INVALID, path)
                        return
                    }
                    keySurfaceAssets[id] = data
                    keySurfaces.getOrPut(target.first) { LinkedHashMap() }[target.second] = id
                    mappedContent = true
                }
            }
            imageFields.forEach { (source, role) -> image(palette, source, role, "$field.$source") }
            types?.forEach { (type, rawType) ->
                val obj = rawType as? JsonObject ?: run { issue(IssueCode.UNKNOWN_FIELDS, "$field.keyTypes.$type"); return@forEach }
                if (type !in setOf("LETTER", "FUNCTION", "ACTION", "SPACE", "BACKSPACE", "ENTER")) {
                    issue(IssueCode.UNKNOWN_FIELDS, "$field.keyTypes.$type")
                } else {
                    image(obj, "backgroundImage", type.lowercase(Locale.ROOT), "$field.keyTypes.$type.backgroundImage")
                    image(obj, "pressedImage", type.lowercase(Locale.ROOT) + "Pressed", "$field.keyTypes.$type.pressedImage")
                    val supported = setOf("backgroundImage", "pressedImage") + if (type == "LETTER") emptySet() else setOf("background", "text")
                    (obj.keys - supported).sorted().forEach { issue(IssueCode.UNKNOWN_FIELDS, "$field.keyTypes.$type.$it") }
                }
            }
            val knownColors = setOf("keyboardColor", "candidateBarColor", "keyBackgroundColor", "keyTextColor", "toolTextColor",
                "candidateTextColor", "candidateLabelColor", "candidateCommentColor", "keyPressedColor", "keyShadowColor",
                "waterRippleColor", "popupBackgroundColor", "popupTextColor", "candidateHighlightColor", "candidateHighlightTextColor")
            (palette.keys - knownColors - imageFields.keys - "keyTypes").sorted().forEach { issue(IssueCode.UNKNOWN_FIELDS, "$field.$it") }
            // A theme containing only unsupported artwork must not import as a
            // successful, unrelated Hime default palette.
            if (!mappedContent) { issue(IssueCode.PALETTE_NOT_RETAINED, field); return null }
            val out = buildJsonObject {
                put("name", name); put("isDark", dark); put("version", "2.1"); put("backgroundImage", JsonNull)
                colors.forEach { (role, value) -> put(role, value) }
                candidate?.let { ref -> put("surfaceImages", buildJsonObject { put("candidate", ref) }) }
                if (keySurfaces.isNotEmpty()) put("keySurfaceImages", buildJsonObject {
                    keySurfaces.forEach { (selector, faces) -> put(selector, buildJsonObject {
                        faces["normal"]?.let { put("normal", it) }
                        faces["pressed"]?.let { put("pressed", it) }
                    }) }
                })
            }.toString().toByteArray(Charsets.UTF_8)
            if (ThemePackParser.parse(out, "typed:$field", "theme-$field.json") !is ThemePackResult.Ok) error("invalid projected theme")
            return out
        }
        val light = theme("light", false)
        val dark = theme("dark", true)
        if (light == null && dark == null) return null
        (input.files.keys - claimed).sorted().takeIf { it.isNotEmpty() }?.let {
            issue(IssueCode.UNUSED_FILES, it.take(32).joinToString(", "))
        }
        val conversion = Conversion(SkinBundleArchive.Components(name, light, dark,
            surfaceAssets = surfaceAssets + keySurfaceAssets), issues)
        conversion.takeIf { SkinBundleArchive.export(it.components) != null }
    }.getOrNull()

    private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun keySurfaceTarget(raw: String): Pair<String, String>? {
        val state = if (raw.endsWith("Pressed", ignoreCase = true)) "pressed" else "normal"
        val name = raw.removeSuffix("Pressed").lowercase(Locale.ROOT)
        val selector = when (name) {
            "key", "keys" -> "key"
            "letter", "letters" -> "letter"
            "function" -> "function"
            "action" -> "action"
            "space" -> "space"
            "backspace", "delete" -> "backspace"
            "enter", "return" -> "enter"
            else -> return null
        }
        return selector to state
    }

    /** Android Color.parseColor's portable string subset, without Android runtime calls. */
    private fun parseColor(raw: String): Int? {
        val value = raw.trim()
        if (value.startsWith('#')) {
            val hex = value.drop(1)
            if ((hex.length != 6 && hex.length != 8) || !hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
            val long = hex.toLongOrNull(16) ?: return null
            return (if (hex.length == 6) long or 0xff000000L else long).toInt()
        }
        return namedColors[value.lowercase(Locale.ROOT)]
    }

    private val namedColors = mapOf("black" to 0xff000000.toInt(), "darkgray" to 0xff444444.toInt(),
        "gray" to 0xff888888.toInt(), "lightgray" to 0xffcccccc.toInt(), "white" to -1,
        "red" to 0xffff0000.toInt(), "green" to 0xff00ff00.toInt(), "blue" to 0xff0000ff.toInt(),
        "yellow" to 0xffffff00.toInt(), "cyan" to 0xff00ffff.toInt(), "magenta" to 0xffff00ff.toInt(),
        "aqua" to 0xff00ffff.toInt(), "fuchsia" to 0xffff00ff.toInt(), "darkgrey" to 0xff444444.toInt(),
        "grey" to 0xff888888.toInt(), "lightgrey" to 0xffcccccc.toInt(), "lime" to 0xff00ff00.toInt(),
        "maroon" to 0xff800000.toInt(), "navy" to 0xff000080.toInt(), "olive" to 0xff808000.toInt(),
        "purple" to 0xff800080.toInt(), "silver" to 0xffc0c0c0.toInt(), "teal" to 0xff008080.toInt(), "transparent" to 0)

    private fun defaults(dark: Boolean): Map<String, Int> {
        val bg = if (dark) 0xff1b1b1f.toInt() else 0xfff2f2f7.toInt()
        val key = if (dark) 0xff343438.toInt() else -1
        val text = if (dark) 0xffeeeeef.toInt() else 0xff202124.toInt()
        val alt = if (dark) 0xff48484a.toInt() else 0xffd8d9df.toInt()
        val accent = if (dark) 0xffaac7ff.toInt() else 0xff0061a4.toInt()
        return linkedMapOf("backgroundColor" to bg, "barColor" to bg, "keyboardColor" to bg,
            "keyBackgroundColor" to key, "keyTextColor" to text, "candidateTextColor" to text,
            "candidateLabelColor" to text, "candidateCommentColor" to text, "altKeyBackgroundColor" to alt,
            "altKeyTextColor" to text, "accentKeyBackgroundColor" to accent, "accentKeyTextColor" to if (dark) 0xff003258.toInt() else -1,
            "keyPressHighlightColor" to alt, "keyShadowColor" to 0x33000000, "popupBackgroundColor" to key,
            "popupTextColor" to text, "spaceBarColor" to key, "dividerColor" to 0x33808080,
            "clipboardEntryColor" to key, "genericActiveBackgroundColor" to accent, "genericActiveForegroundColor" to text)
    }

    private fun read(bytes: ByteArray): Input? = runCatching {
        if (bytes.isEmpty() || bytes.size > MAX_INPUT) return null
        if (bytes.size < 4 || bytes[0] != 0x50.toByte() || bytes[1] != 0x4b.toByte()) {
            return Input(parse(bytes) ?: return null, "", emptyMap())
        }
        val entries = LinkedHashMap<String, ByteArray>()
        val names = HashSet<String>()
        var total = 0L
        var count = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (++count > MAX_ENTRIES) return null
                val path = entry.name.removeSuffix("/")
                if (!safePath(path) || !names.add(path.lowercase(Locale.ROOT))) return null
                val cap = if (path.endsWith(".json", true)) MAX_JSON else MAX_IMAGE
                val data = zip.readCapped(cap) ?: return null
                total += data.size
                if (total > MAX_INPUT) return null
                if (!entry.isDirectory && !path.startsWith("__MACOSX/") && path.substringAfterLast('/') != ".DS_Store") entries[path] = data
                entry = zip.nextEntry
            }
        }
        val jsons = entries.keys.filter { it.endsWith(".json", true) }
        if (jsons.size != 1) return null
        val path = jsons.single()
        Input(parse(entries.getValue(path)) ?: return null, path, entries - path)
    }.getOrNull()

    private fun parse(bytes: ByteArray): JsonObject? {
        if (bytes.isEmpty() || bytes.size > MAX_JSON) return null
        return runCatching {
            val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
            JsonUtil.lenient.parseToJsonElement(text) as? JsonObject
        }.getOrNull()
    }

    private fun safePath(path: String): Boolean = path.isNotEmpty() && path.length <= 512 &&
        !path.contains('\\') && !path.contains(':') && !path.startsWith('/') &&
        path.none { it.code < 32 } && path.split('/').none { it.isBlank() || it == "." || it == ".." }

    private fun resolveImage(ref: String, input: Input): Pair<String, ByteArray>? {
        if (!safePath(ref)) return null
        val parent = input.jsonPath.substringBeforeLast('/', "")
        val relative = if (parent.isEmpty()) ref else "$parent/$ref"
        // Source references are archive paths. Never resolve host files, network URLs or basename guesses.
        val path = if (input.files.containsKey(relative)) relative else ref
        return input.files[path]?.let { path to it }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun decodeDataUrl(ref: String): ByteArray? = runCatching {
        if (ref.length > ((MAX_IMAGE + 2L) / 3L * 4L + 64L)) return null
        val match = Regex("^data:image/(png|jpeg|webp|gif);base64,([A-Za-z0-9+/]+={0,2})$").matchEntire(ref) ?: return null
        val encoded = match.groupValues[2]
        val bytes = Base64.Default.decode(encoded)
        if (bytes.size > MAX_IMAGE || Base64.Default.encode(bytes) != encoded || !UserBackgroundStoreLogic.isValidImage(bytes)) return null
        val ext = UserBackgroundStoreLogic.assetIdFor(bytes)?.substringAfterLast('.') ?: return null
        val expected = when (match.groupValues[1]) { "jpeg" -> "jpg"; else -> match.groupValues[1] }
        bytes.takeIf { ext == expected }
    }.getOrNull()

    private fun ZipInputStream.readCapped(limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            total += count
            if (total > limit) return null
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }
}
