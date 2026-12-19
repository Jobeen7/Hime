// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.keyboard.theme.ThemeArchive
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.icon.MaterialSymbols
import com.jobeen.hime.skin.image.UserBackgroundStoreLogic
import com.jobeen.hime.skin.pack.IconThemeParser
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.ThemePackResult
import com.jobeen.hime.ui.theme.LauncherIcon
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

/** Verified v1 portable container; only static components with exact Hime counterparts are installed. */
object ThemeBundleArchiveConverter {
    enum class IssueCode {
        THEME_WARNING, MISSING_RESOURCE, INVALID_RESOURCE, UNSUPPORTED_COMPONENT,
        UNSUPPORTED_SURFACE, OMITTED_BINDING, OMITTED_FIELD, ICON_OMITTED, FAMILY_SPLIT, UNUSED_FILES,
    }
    data class Issue(val code: IssueCode, val detail: String)
    data class Conversion(val components: List<SkinBundleArchive.Components>, val issues: List<Issue>)
    private data class Ref(val name: String, val entry: String, val filesDir: String?)
    private data class Variant(val dark: Boolean, val bytes: ByteArray, val background: ThemeArchive.BackgroundAsset?, val surfaces: Map<String, ByteArray>)
    private const val TYPE = "tig" + "citr_theme_bundle"
    private const val MAX_INPUT = 64 * 1024 * 1024
    private const val MAX_ENTRIES = 512
    private const val MAX_JSON = 4 * 1024 * 1024
    private const val MAX_ENTRY = 32 * 1024 * 1024
    private const val MAX_ISSUES = 128

    fun isCandidate(bytes: ByteArray): Boolean = readArchive(bytes)?.get("manifest.json")
        ?.let(::parse)?.string("type") == TYPE

    fun convert(bytes: ByteArray): Conversion? = runCatching {
        val entries = readArchive(bytes) ?: return null
        val manifest = entries["manifest.json"]?.let(::parse) ?: return null
        if (manifest.string("type") != TYPE || (manifest["version"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull != 1) return null
        val name = manifest.string("name")?.trim()?.takeIf { it.isNotEmpty() && it.length <= 120 } ?: return null
        val issues = ArrayList<Issue>()
        fun issue(code: IssueCode, detail: String) { if (issues.size < MAX_ISSUES) issues += Issue(code, detail.take(2048)) }
        val claimed = hashSetOf("manifest.json")
        val knownManifest = setOf("type", "version", "name", "themeEntry", "darkThemeEntry", "layout", "iconTheme", "fontSet", "soundSet")
        (manifest.keys - knownManifest).sorted().forEach { issue(IssueCode.OMITTED_FIELD, "manifest.$it") }
        fun component(field: String): Ref? {
            val value = manifest[field] ?: return null
            if (value is JsonNull) return null
            val ref = value as? JsonObject ?: error("invalid component reference")
            val refName = ref.string("name")?.trim()?.takeIf { it.isNotEmpty() && it.length <= 128 } ?: error("invalid component name")
            val path = ref.string("entry")?.takeIf(::safePath) ?: error("invalid component path")
            val directory = ref["filesDir"]?.let { if (it is JsonNull) null else (it as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(::safePath) ?: error("invalid component directory") }
            (ref.keys - setOf("name", "entry", "filesDir")).forEach { issue(IssueCode.OMITTED_FIELD, "manifest.$field.$it") }
            return Ref(refName, path, directory)
        }
        val iconRef = component("iconTheme")
        for (field in listOf("layout", "fontSet", "soundSet")) {
            component(field)?.let { ref ->
                issue(IssueCode.UNSUPPORTED_COMPONENT, "$field: ${ref.name}")
                if (ref.entry !in entries) issue(IssueCode.MISSING_RESOURCE, ref.entry)
            }
        }

        val iconJson = iconRef?.let { ref ->
            val raw = entries[ref.entry]
            if (raw == null) { issue(IssueCode.MISSING_RESOURCE, ref.entry); null }
            else {
                claimed += ref.entry
                val root = parse(raw)
                val iconVersion = if (root?.containsKey("version") == true) (root["version"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull else 1
                if (root == null || raw.size > IconThemeParser.MAX_ICON_THEME_BYTES || iconVersion != 1) {
                    issue(IssueCode.INVALID_RESOURCE, ref.entry); null
                } else {
                    val original = root["icons"] as? JsonObject
                    val iconValues = LinkedHashMap<String, JsonElement>()
                    original?.forEach { (slot, value) ->
                        val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                        if (text == null) { issue(IssueCode.ICON_OMITTED, slot); return@forEach }
                        if (text.isBlank()) return@forEach
                        if (text.trimStart().startsWith("file:")) issue(IssueCode.ICON_OMITTED, slot)
                        else iconValues[slot] = value
                    }
                    val allowed = setOf("name", "author", "version", "icons", "toolbar_icon_scale", "key_icon_scale", "space_icon_scale", "disabled_categories")
                    if (ref.name.length > HimeIconTheme.MAX_NAME_CHARS) issue(IssueCode.OMITTED_FIELD, "iconTheme.name: truncated to ${HimeIconTheme.MAX_NAME_CHARS} characters")
                    (root.keys - allowed).forEach { issue(IssueCode.OMITTED_FIELD, "iconTheme.$it") }
                    val projected = JsonObject(root.filterKeys { it in allowed } + mapOf("name" to JsonPrimitive(ref.name.take(HimeIconTheme.MAX_NAME_CHARS)), "icons" to JsonObject(iconValues)))
                    val parsed = IconThemeParser.parseFullTheme(projected.toString().toByteArray())
                    if (parsed == null) { issue(IssueCode.INVALID_RESOURCE, ref.entry); null }
                    else {
                        val sanitized = parsed.sanitized(LauncherIcon.SLUGS.toSet(), MaterialSymbols.NAMES.keys).normalized()
                        (parsed.icons.keys - sanitized.icons.keys).forEach { issue(IssueCode.ICON_OMITTED, it) }
                        if (parsed.disabledCategories != sanitized.disabledCategories) issue(IssueCode.OMITTED_FIELD, "iconTheme.disabled_categories")
                        if (parsed != parsed.normalized()) issue(IssueCode.OMITTED_FIELD, "iconTheme scale/name normalization")
                        if (sanitized.icons.isEmpty() || sanitized.validate(LauncherIcon.SLUGS.toSet(), MaterialSymbols.NAMES.keys) != null) {
                            issue(IssueCode.INVALID_RESOURCE, ref.entry); null
                        } else JsonUtil.lenient.encodeToString(sanitized).toByteArray()
                    }
                }
            }
        }

        val firstPath = manifest["themeEntry"]?.let {
            (it as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(::safePath) ?: error("invalid theme path")
        } ?: "theme/theme.json"
        val darkPath = manifest["darkThemeEntry"]?.let {
            if (it is JsonNull) null else (it as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?.takeIf { path -> path.isBlank() || safePath(path) } ?: error("invalid dark theme path")
        }?.takeIf { it.isNotBlank() } ?: "theme_dark/theme.json".takeIf { it in entries }
        if (firstPath == darkPath) return null
        val variants = listOfNotNull(firstPath, darkPath).map { path ->
            val raw = entries[path] ?: return null
            claimed += path
            val root = parse(raw) ?: return null
            if (root.string("version") != "2.1" || root.string("name").isNullOrBlank()) return null
            if (root["surfaceImages"]?.let { it !is JsonNull && it !is JsonObject } == true) return null
            val colorKeys = ThemePackParser.REQUIRED_COLOR_ROLES.toSet() + setOf("waterRippleColor", "keyAltTextColor", "keyIconColor", "altKeyIconColor",
                "accentKeyIconColor", "spaceKeyTextColor", "spaceKeyIconColor", "backspaceKeyTextColor", "backspaceKeyIconColor")
            val known = colorKeys + setOf("name", "isDark", "version", "backgroundImage", "surfaceImages", "keySurfaceImages",
                "candidateBarUsesNinePatch", "floatingCandidatesUseNinePatch", "standaloneBarBackground", "barUsesSurfaceImage", "pairedFrom",
                "boundKeyboardLayout", "boundSoundSet", "boundIconTheme", "boundFontSet")
            (root.keys - known).forEach { issue(IssueCode.OMITTED_FIELD, "$path:$it") }
            for (field in listOf("boundKeyboardLayout", "boundSoundSet", "boundFontSet")) {
                root[field]?.takeUnless { it is JsonNull }?.let { issue(IssueCode.OMITTED_BINDING, "$path:$field") }
            }
            if (iconJson == null && root["boundIconTheme"]?.let { it !is JsonNull } == true) issue(IssueCode.OMITTED_BINDING, "$path:boundIconTheme")
            for (field in listOf("standaloneBarBackground", "barUsesSurfaceImage", "pairedFrom")) {
                root[field]?.takeUnless { it is JsonNull || it is JsonObject && it.isEmpty() }?.let { issue(IssueCode.OMITTED_FIELD, "$path:$field") }
            }
            val parent = path.substringBeforeLast('/', "")
            val prefix = if (parent.isEmpty()) "" else "$parent/"
            val local = entries.filterKeys { it.startsWith(prefix) && it != path }
            val surfaces = LinkedHashMap<String, ByteArray>()
            val keySurfaces = LinkedHashMap<String, MutableMap<String, String>>()
            fun addKeyImage(selectorRaw: String, stateRaw: String, ref: String?, imagePath: String) {
                if (ref.isNullOrBlank()) { issue(IssueCode.INVALID_RESOURCE, imagePath); return }
                val target = keySurfaceTarget(selectorRaw, stateRaw)
                if (target == null) { issue(IssueCode.UNSUPPORTED_SURFACE, imagePath); return }
                val image = resolveImage(ref, path, local)
                if (image == null) { issue(IssueCode.MISSING_RESOURCE, "$imagePath: ${ref.take(160)}"); return }
                claimed += image.first
                val id = UserBackgroundStoreLogic.assetIdFor(image.second)
                if (id == null || !SkinBundleArchive.validSurfaceAssets(setOf(id), mapOf(id to image.second))) {
                    issue(IssueCode.INVALID_RESOURCE, imagePath); return
                }
                surfaces[id] = image.second
                keySurfaces.getOrPut(target.first) { LinkedHashMap() }[target.second] = id
            }
            (root["keySurfaceImages"] as? JsonObject)?.forEach { (selector, rawSurface) ->
                when (rawSurface) {
                    is JsonPrimitive -> if (rawSurface.isString) addKeyImage(selector, "normal", rawSurface.content, "$path:keySurfaceImages.$selector")
                        else issue(IssueCode.INVALID_RESOURCE, "$path:keySurfaceImages.$selector")
                    is JsonObject -> {
                        for (state in listOf("normal", "pressed")) {
                            val raw = rawSurface[state]
                            if (raw == null || raw is JsonNull) continue
                            val ref = (raw as? JsonPrimitive)?.takeIf { it.isString }?.content
                            addKeyImage(selector, state, ref, "$path:keySurfaceImages.$selector.$state")
                        }
                        (rawSurface.keys - setOf("normal", "pressed", "preserveArt", "joinLeft", "joinRight"))
                            .forEach { issue(IssueCode.OMITTED_FIELD, "$path:keySurfaceImages.$selector.$it") }
                        if (rawSurface.keys.any { it in setOf("preserveArt", "joinLeft", "joinRight") &&
                                (rawSurface[it] as? JsonPrimitive)?.booleanOrNull == true }) {
                            issue(IssueCode.UNSUPPORTED_SURFACE, "$path:keySurfaceImages.$selector: preserveArt/join flags not projected")
                        }
                    }
                    is JsonNull -> Unit
                    else -> issue(IssueCode.INVALID_RESOURCE, "$path:keySurfaceImages.$selector")
                }
            }
            val bgFiles = LinkedHashMap<String, ByteArray>()
            (root["backgroundImage"] as? JsonObject)?.let { bg ->
                for (field in listOf("croppedFilePath", "srcFilePath")) {
                    bg.string(field)?.let { ref -> resolveImage(ref, path, local) }?.let { (entry, data) ->
                        claimed += entry
                        if (data.size <= ThemeArchive.MAX_ENTRY_BYTES && UserBackgroundStoreLogic.isValidImage(data)) bgFiles[entry.removePrefix(prefix)] = data
                        else issue(IssueCode.INVALID_RESOURCE, entry)
                    }
                }
            }
            val projected = JsonObject(root.filterKeys { it in colorKeys || it in setOf("name", "isDark", "version", "backgroundImage") } + mapOf("name" to JsonPrimitive(name)))
            val subset = ByteArrayOutputStream().use { out ->
                ZipOutputStream(out).use { zip ->
                    zip.putNextEntry(ZipEntry("theme.json")); zip.write(projected.toString().toByteArray()); zip.closeEntry()
                    bgFiles.forEach { (entry, data) -> zip.putNextEntry(ZipEntry(entry)); zip.write(data); zip.closeEntry() }
                }
                out.toByteArray()
            }
            val converted = CustomThemeArchiveConverter.convert(subset) ?: return null
            converted.issues.forEach { issue(IssueCode.THEME_WARNING, "$path:${it.code}: ${it.detail}") }
            val themeBytes = converted.components.lightThemeJson ?: converted.components.darkThemeJson ?: return null
            val theme = parse(themeBytes) ?: return null
            var candidate: String? = null
            (root["surfaceImages"] as? JsonObject)?.forEach { (slot, value) ->
                val ref = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (ref.isNullOrBlank()) { issue(IssueCode.INVALID_RESOURCE, "$path:surfaceImages.$slot"); return@forEach }
                if (slot != "CANDIDATE") {
                    addKeyImage(slot, "normal", ref, "$path:surfaceImages.$slot")
                    return@forEach
                }
                val image = resolveImage(ref, path, local)
                if (image == null) { issue(IssueCode.MISSING_RESOURCE, "$path:surfaceImages.$slot"); return@forEach }
                claimed += image.first
                val id = UserBackgroundStoreLogic.assetIdFor(image.second)
                if (id == null || !SkinBundleArchive.validSurfaceAssets(setOf(id), mapOf(id to image.second))) {
                    issue(IssueCode.INVALID_RESOURCE, image.first); return@forEach
                }
                if (slot == "CANDIDATE") { candidate = id; surfaces[id] = image.second }
            }
            val output = JsonObject(theme + buildMap<String, JsonElement> {
                candidate?.let { put("surfaceImages", buildJsonObject { put("candidate", it) }) }
                if (keySurfaces.isNotEmpty()) put("keySurfaceImages", buildJsonObject {
                    keySurfaces.forEach { (selector, faces) -> put(selector, buildJsonObject {
                        faces["normal"]?.let { put("normal", it) }
                        faces["pressed"]?.let { put("pressed", it) }
                    }) }
                })
                iconJson?.let { bytes -> IconThemeParser.parseFullTheme(bytes)?.name?.let { put("bindIconTheme", JsonPrimitive(it)) } }
                for (field in listOf("candidateBarUsesNinePatch", "floatingCandidatesUseNinePatch")) {
                    val rawFlag = root[field]
                    if (rawFlag != null && (rawFlag as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == null) error("invalid nine-patch flag")
                    put(field, rawFlag ?: JsonPrimitive(true))
                }
            }).toString().toByteArray()
            val pack = (ThemePackParser.parse(output, "bundle:import", "theme.json") as? ThemePackResult.Ok)?.pack ?: return null
            Variant(pack.isDark, output, converted.components.background, surfaces)
        }
        if (variants.size == 2 && variants[0].dark == variants[1].dark) return null
        val backgrounds = variants.mapNotNull { it.background?.assetId }.distinct()
        val components = if (backgrounds.size > 1) {
            issue(IssueCode.FAMILY_SPLIT, name)
            variants.map { variant ->
                val independentName = name + if (variant.dark) "（深色背景）" else "（浅色背景）"
                val parsedVariant = parse(variant.bytes) ?: return null
                val variantBytes = JsonObject(parsedVariant + ("name" to JsonPrimitive(independentName))).toString().toByteArray()
                SkinBundleArchive.Components(
                    name = independentName,
                    lightThemeJson = variantBytes.takeUnless { variant.dark }, darkThemeJson = variantBytes.takeIf { variant.dark },
                    iconThemeJson = iconJson, background = variant.background, surfaceAssets = variant.surfaces,
                )
            }
        } else listOf(SkinBundleArchive.Components(
            name = name, lightThemeJson = variants.firstOrNull { !it.dark }?.bytes, darkThemeJson = variants.firstOrNull { it.dark }?.bytes,
            iconThemeJson = iconJson, background = variants.firstNotNullOfOrNull { it.background },
            surfaceAssets = variants.flatMap { it.surfaces.entries }.associate { it.key to it.value },
        ))
        if (components.any { SkinBundleArchive.export(it) == null }) return null
        (entries.keys - claimed).sorted().takeIf { it.isNotEmpty() }?.let { issue(IssueCode.UNUSED_FILES, it.take(48).joinToString(", ")) }
        Conversion(components, issues)
    }.getOrNull()

    private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** Project the source surface enum/key identifiers into Hime's consumed selectors. */
    private fun keySurfaceTarget(selectorRaw: String, stateRaw: String): Pair<String, String>? {
        var selector = selectorRaw.trim().uppercase(Locale.ROOT)
        var state = stateRaw.trim().lowercase(Locale.ROOT)
        if (selector.endsWith("_PRESSED")) {
            selector = selector.removeSuffix("_PRESSED")
            state = "pressed"
        }
        if (selector.endsWith("_NORMAL")) selector = selector.removeSuffix("_NORMAL")
        val kind = when (selector) {
            "KEY", "KEYS", "KEYCAP", "KEY_CAP" -> "key"
            "LETTER", "LETTERS" -> "letter"
            "FUNCTION", "FUNCTION_KEY" -> "function"
            "ACTION", "ACTION_KEY" -> "action"
            "SPACE", "KEY_SPACE", "SPACE_DECORATION" -> "space"
            "ENTER", "RETURN", "KEY_ENTER", "KEY_RETURN" -> "enter"
            "BACKSPACE", "DELETE", "KEY_BACKSPACE", "KEY_DELETE" -> "backspace"
            else -> if (Regex("KEY_[A-Z0-9_]{1,80}").matches(selector)) "id:${selector.lowercase(Locale.ROOT)}" else return null
        }
        if (state !in setOf("normal", "pressed")) return null
        return kind to state
    }

    private fun parse(bytes: ByteArray): JsonObject? = runCatching {
        if (bytes.isEmpty() || bytes.size > MAX_JSON) return null
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        JsonUtil.lenient.parseToJsonElement(text) as? JsonObject
    }.getOrNull()

    private fun safePath(path: String): Boolean = path.isNotEmpty() && path.length <= 512 &&
        !path.startsWith('/') && !path.contains('\\') && !path.contains(':') && path.none { it.code < 32 } &&
        path.split('/').none { it.isBlank() || it == "." || it == ".." }

    private fun resolveImage(ref: String, jsonPath: String, files: Map<String, ByteArray>): Pair<String, ByteArray>? {
        if (ref.length > 2048) return null
        val normalized = ref.replace('\\', '/')
        if (normalized.split('/').any { it == ".." } || normalized.any { it.code < 32 }) return null
        val parent = jsonPath.substringBeforeLast('/', "")
        val relative = if (parent.isEmpty()) normalized else "$parent/$normalized"
        for (candidate in listOf(relative, normalized)) files[candidate]?.let { return candidate to it }
        // Old installed absolute paths are only repaired against a unique name within this variant's archive subtree.
        val matches = files.filterKeys { it.substringAfterLast('/') == normalized.substringAfterLast('/') }
        return matches.entries.singleOrNull()?.let { it.key to it.value }
    }

    private fun readArchive(bytes: ByteArray): Map<String, ByteArray>? = runCatching {
        if (bytes.size < 4 || bytes.size > MAX_INPUT || bytes[0] != 0x50.toByte() || bytes[1] != 0x4b.toByte()) return null
        val files = LinkedHashMap<String, ByteArray>()
        val names = HashSet<String>()
        var total = 0L
        var count = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (++count > MAX_ENTRIES) return null
                val name = entry.name.removeSuffix("/")
                if (!safePath(name) || !names.add(name.lowercase(Locale.ROOT))) return null
                val cap = when { name == "manifest.json" -> 64 * 1024; name.endsWith(".json", true) -> MAX_JSON; else -> MAX_ENTRY }
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var size = 0
                while (true) {
                    val read = zip.read(buffer)
                    if (read < 0) break
                    size += read; total += read
                    if (size > cap || total > MAX_INPUT) return null
                    out.write(buffer, 0, read)
                }
                if (!entry.isDirectory && !name.startsWith("__MACOSX/") && name.substringAfterLast('/') != ".DS_Store") files[name] = out.toByteArray()
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        files
    }.getOrNull()
}
