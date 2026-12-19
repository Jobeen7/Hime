// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.keyboard.theme.ThemeArchive
import com.jobeen.hime.skin.image.UserBackgroundStoreLogic
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.ThemePackResult
import com.jobeen.hime.skin.pack.UserThemePack
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/** Converts 外部输入法 `Theme.Custom` v2.1 JSON/ZIP to Hime's validated ThemePack bundle components. */
object CustomThemeArchiveConverter {
    enum class IssueCode {
        BACKGROUND_FILES_MISSING,
        SOURCE_IMAGE_NOT_RETAINED,
        CROP_METADATA_NOT_RETAINED,
        UNKNOWN_THEME_FIELDS,
        UNKNOWN_BACKGROUND_FIELDS,
        BACKGROUND_SETTING_CLAMPED,
        UNUSED_ARCHIVE_FILES,
        BINDING_NOT_RETAINED,
    }

    data class Issue(val code: IssueCode, val detail: String)
    data class Conversion(
        val components: SkinBundleArchive.Components,
        val issues: List<Issue>,
    )

    private data class Input(
        val json: JsonObject,
        val files: Map<String, ByteArray>,
        val isArchive: Boolean,
        val jsonPath: String = "",
    )

    private data class Background(
        val asset: ThemeArchive.BackgroundAsset?,
        val brightness: Double,
        val blurRadius: Double,
        val issues: List<Issue>,
    )

    const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024
    private const val MAX_ENTRIES = 128
    private const val MAX_TOTAL_UNCOMPRESSED = 64L * 1024 * 1024

    private val json = JsonUtil.lenient

    /** Sniff only 外部输入法-shaped JSON/archives, leaving Hime, 外观 and Jime routes alone. */
    fun isCandidate(bytes: ByteArray): Boolean = readInput(bytes)?.let { isCustomThemeShape(it.json) } == true

    fun convert(bytes: ByteArray): Conversion? = runCatching {
        val input = readInput(bytes) ?: return null
        if (!isCustomThemeShape(input.json)) return null
        // This adapter targets the verified v2.1 wire schema. Older formats
        // require upstream migrations; future formats must not silently pass.
        if ((input.json["version"] as? JsonPrimitive)?.content != "2.1") return null
        val issues = ArrayList<Issue>()
        val bindingKeys = setOf("bindFont", "bindFontSet", "bindIconTheme", "bindLayout", "bindSound",
            "boundFont", "boundFontSet", "boundIconTheme", "boundKeyboardLayout", "boundSoundSet")
        input.json.filterKeys { it in bindingKeys }.filterValues { it !is JsonNull }.keys.sorted().forEach {
            issues += Issue(IssueCode.BINDING_NOT_RETAINED, it)
        }
        val name = (input.json["name"] as? JsonPrimitive)?.takeIf { it.isString }
            ?.content?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val rawBackground = input.json["backgroundImage"]
        val resolution = readBackground(rawBackground, input.files, input.isArchive, input.jsonPath)
        val background = resolution.background
        issues += background.issues

        val known = ThemePackParser.KNOWN_KEYS + setOf("type")
        val unknown = (input.json.keys - known).sorted()
        if (unknown.isNotEmpty()) {
            issues += Issue(IssueCode.UNKNOWN_THEME_FIELDS, unknown.joinToString(", "))
        }
        if (input.files.keys.any { it !in resolution.claimedFiles }) {
            val unused = input.files.keys.filter { it !in resolution.claimedFiles }.sorted()
            if (unused.isNotEmpty()) {
                issues += Issue(IssueCode.UNUSED_ARCHIVE_FILES, unused.joinToString(", "))
            }
        }

        val convertedRoot = JsonObject((input.json - "type" - bindingKeys) + mapOf(
            "backgroundImage" to (background.asset?.let { JsonPrimitive(it.assetId) } ?: JsonNull),
            "backgroundBrightness" to JsonPrimitive(background.brightness),
            "backgroundBlurRadius" to JsonPrimitive(background.blurRadius),
        ))
        val rawPack = when (val parsed = ThemePackParser.parse(
            convertedRoot.toString().toByteArray(Charsets.UTF_8),
            "custom:import",
            "custom-theme.json",
        )) {
            is ThemePackResult.Ok -> parsed.pack
            is ThemePackResult.Failed -> return null
        }
        val packBytes = UserThemePack.encode(rawPack)
        val components = SkinBundleArchive.Components(
            name = name,
            lightThemeJson = if (rawPack.isDark) null else packBytes,
            darkThemeJson = if (rawPack.isDark) packBytes else null,
            background = background.asset,
        )
        Conversion(components, issues)
    }.getOrNull()

    private data class BackgroundResolution(
        val background: Background,
        val claimedFiles: Set<String>,
    )

    private fun readBackground(
        raw: JsonElement?,
        files: Map<String, ByteArray>,
        isArchive: Boolean,
        jsonPath: String,
    ): BackgroundResolution {
        if (raw == null || raw == JsonNull) {
            return BackgroundResolution(
                Background(null, 1.0, 0.0, emptyList()), emptySet(),
            )
        }
        val obj = raw as? JsonObject ?: error("backgroundImage must be an object or null")
        val issues = ArrayList<Issue>()
        fun setting(key: String, default: Double, min: Double, max: Double): Double {
            val field = obj[key] ?: return default
            val value = (field as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
                ?.takeIf { it.isFinite() } ?: error("Invalid background setting: $key")
            val clamped = value.coerceIn(min, max)
            if (clamped != value) issues += Issue(IssueCode.BACKGROUND_SETTING_CLAMPED, "$key=$value -> $clamped")
            return clamped
        }
        val brightness = setting("brightness", 70.0, 0.0, 100.0) / 100.0
        val blur = setting("blurRadius", 0.0, 0.0, 25.0)
        val croppedPath = stringField(obj, "croppedFilePath")
        val sourcePath = stringField(obj, "srcFilePath")
        val unknown = obj.keys - setOf("croppedFilePath", "srcFilePath", "brightness", "cropRect", "cropRotation", "blurRadius")
        if (unknown.isNotEmpty()) issues += Issue(IssueCode.UNKNOWN_BACKGROUND_FIELDS, unknown.sorted().joinToString(", "))
        if ((obj["cropRect"] != null && obj["cropRect"] != JsonNull) ||
            (obj["cropRotation"] as? JsonPrimitive)?.intOrNull?.let { it != 0 } == true) {
            issues += Issue(IssueCode.CROP_METADATA_NOT_RETAINED, "保留选定背景图；不保留原应用的裁剪编辑信息")
        }
        if (!isArchive) {
            val refs = listOfNotNull(croppedPath, sourcePath).joinToString(", ").ifBlank { "background image" }
            return BackgroundResolution(
                Background(
                    null, brightness, blur,
                    issues + Issue(IssueCode.BACKGROUND_FILES_MISSING, refs),
                ),
                emptySet(),
            )
        }

        val cropped = croppedPath?.let { findFile(it, files, jsonPath) }
        val source = sourcePath?.let { findFile(it, files, jsonPath) }
        val chosen = cropped?.takeIf { UserBackgroundStoreLogic.isValidImage(it.second) }
            ?: source?.takeIf { UserBackgroundStoreLogic.isValidImage(it.second) }
        if (chosen == null) {
            val missing = listOfNotNull(
                croppedPath?.takeIf { cropped == null || !UserBackgroundStoreLogic.isValidImage(cropped.second) },
                sourcePath?.takeIf { source == null || !UserBackgroundStoreLogic.isValidImage(source.second) },
            ).joinToString(", ").ifBlank { "croppedFilePath/srcFilePath" }
            return BackgroundResolution(
                Background(
                    null, brightness, blur,
                    issues + Issue(IssueCode.BACKGROUND_FILES_MISSING, missing),
                ),
                emptySet(),
            )
        }
        val chosenIsCrop = cropped?.first == chosen.first
        val assetId = UserBackgroundStoreLogic.assetIdFor(chosen.second) ?: return BackgroundResolution(
            Background(
                null, brightness, blur,
                issues + Issue(IssueCode.BACKGROUND_FILES_MISSING, chosen.first),
            ),
            emptySet(),
        )
        if (cropped == null || !UserBackgroundStoreLogic.isValidImage(cropped.second)) {
            issues += Issue(IssueCode.BACKGROUND_FILES_MISSING, croppedPath ?: "croppedFilePath")
        }
        if (source == null || !UserBackgroundStoreLogic.isValidImage(source.second)) {
            issues += Issue(IssueCode.BACKGROUND_FILES_MISSING, sourcePath ?: "srcFilePath")
        } else if (chosenIsCrop && source.first != chosen.first) {
            issues += Issue(IssueCode.SOURCE_IMAGE_NOT_RETAINED, source.first)
        }
        if (!chosenIsCrop && ((obj["cropRect"] != null && obj["cropRect"] != JsonNull) || (obj["cropRotation"] as? JsonPrimitive)?.intOrNull?.let { it != 0 } == true)) {
            issues += Issue(IssueCode.CROP_METADATA_NOT_RETAINED, "使用原图，裁剪/旋转信息未应用")
        }
        val claimed = setOfNotNull(cropped?.first, source?.first)
        return BackgroundResolution(
            Background(ThemeArchive.BackgroundAsset(assetId, chosen.second), brightness, blur, issues),
            claimed,
        )
    }

    private fun stringField(obj: JsonObject, key: String): String? =
        (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?.takeIf { it.isNotBlank() && it.length <= 1024 }

    private fun findFile(path: String, files: Map<String, ByteArray>, jsonPath: String): Pair<String, ByteArray>? {
        val normalized = path.replace('\\', '/')
        if (normalized.split('/').any { it == ".." } || normalized.any { it.code < 32 }) return null
        val parent = jsonPath.substringBeforeLast('/', "")
        val relative = listOf(parent, normalized).filter { it.isNotEmpty() }.joinToString("/")
        for (candidate in listOf(relative, normalized)) {
            files[candidate]?.let { return candidate to it }
        }
        val name = normalized.substringAfterLast('/')
        val matches = files.filterKeys { it.substringAfterLast('/') == name }
        return matches.entries.singleOrNull()?.let { it.key to it.value }
    }

    private fun readInput(bytes: ByteArray): Input? {
        if (bytes.isEmpty() || bytes.size > MAX_ARCHIVE_BYTES) return null
        if (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            return readArchive(bytes)
        }
        if (bytes.size > ThemePackParser.MAX_THEME_BYTES) return null
        val root = runCatching { json.parseToJsonElement(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")).jsonObject }
            .getOrNull() ?: return null
        return Input(root, emptyMap(), false)
    }

    private fun readArchive(bytes: ByteArray): Input? = runCatching {
        val files = LinkedHashMap<String, ByteArray>()
        val seenPaths = hashSetOf<String>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var count = 0
            var entry = zip.nextEntry
            while (entry != null) {
                if (++count > MAX_ENTRIES) return null
                val rawName = entry.name.replace('\\', '/')
                val segments = rawName.split('/')
                if (rawName.length > 512 || rawName.startsWith('/') || rawName.startsWith("~") ||
                    Regex("^[A-Za-z]:").containsMatchIn(rawName) ||
                    rawName.any { it.code < 32 || it.code == 127 || it in ":*?\"<>|" } ||
                    segments.dropLast(if (entry.isDirectory) 1 else 0).any {
                        it == "." || it == ".." || it.isEmpty() || it.endsWith('.') || it.endsWith(' ')
                    } || !seenPaths.add(rawName.lowercase())
                ) return null
                if (!entry.isDirectory) {
                    val cap = if (rawName.endsWith(".json", ignoreCase = true)) {
                        ThemePackParser.MAX_THEME_BYTES
                    } else {
                        2 * 1024 * 1024
                    }
                    val data = zip.readCapped(cap) ?: return null
                    total += data.size
                    if (total > MAX_TOTAL_UNCOMPRESSED) return null
                    if (!rawName.startsWith("__MACOSX/") && !rawName.substringAfterLast('/').startsWith("._")) {
                        files[rawName] = data
                    }
                } else {
                    // Directory records can carry data too; draining via nextEntry without
                    // a cap would otherwise bypass the decompression budget.
                    val data = zip.readCapped(2 * 1024 * 1024) ?: return null
                    total += data.size
                    if (total > MAX_TOTAL_UNCOMPRESSED) return null
                }
                entry = zip.nextEntry
            }
        }
        val jsonEntries = files.filterKeys { it.endsWith(".json", ignoreCase = true) }
        val selected = jsonEntries.entries.singleOrNull() ?: return null
        val theme = runCatching { json.parseToJsonElement(selected.value.toString(Charsets.UTF_8).removePrefix("\uFEFF")).jsonObject }
            .getOrNull() ?: return null
        Input(theme, files - selected.key, true, selected.key)
    }.getOrNull()

    private fun isCustomThemeShape(root: JsonObject): Boolean {
        if (root.keys.any { it in setOf("skin", "variants", "rows", "input", "i", "c") }) return false
        return "name" in root && "isDark" in root && "version" in root &&
            ThemePackParser.REQUIRED_COLOR_ROLES.count { it in root } >= 18
    }

    private fun ZipInputStream.readCapped(cap: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            if (total > cap) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
