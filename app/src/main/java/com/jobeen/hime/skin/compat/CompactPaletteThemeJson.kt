// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.theme.CompactTheme
import com.jobeen.hime.data.theme.ReadableTheme
import com.jobeen.hime.skin.pack.ThemeBindingParser
import com.jobeen.hime.skin.pack.ThemeBindingResult
import com.jobeen.hime.skin.pack.ThemeKeySoundsParser
import com.jobeen.hime.skin.pack.ThemeKeySoundsResult
import com.jobeen.hime.skin.pack.ThemePack
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.ThemePackResult
import com.jobeen.hime.skin.pack.UserThemePack
import com.jobeen.hime.skin.pack.familyIdFor
import com.jobeen.hime.skin.store.SkinCatalog
import java.io.File
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put

/** Jime's standalone compact/readable palette files, using the existing theme-pack funnel. */
object CompactPaletteThemeJson {
    data class Imported(
        val pack: ThemePack,
        /** A standalone JSON carries references, but no audio/image payloads. */
        val missingAudioRefs: Set<String>,
        val missingBackground: Boolean,
    )

    private enum class Shape { Compact, Readable }

    private fun root(bytes: ByteArray): JsonObject? {
        if (bytes.isEmpty() || bytes.size > ThemePackParser.MAX_THEME_BYTES) return null
        return runCatching {
            JsonUtil.lenient.parseToJsonElement(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
                as? JsonObject
        }.getOrNull()
    }

    private fun shape(root: JsonObject): Shape? {
        // Do not capture appearance/layout documents, or an ambiguous mix of the two encodings.
        if (root.keys.any { it in setOf("skin", "variants", "rows", "input") }) return null
        val compact = root.keys.containsAll(setOf("i", "n", "c"))
        val readable = root.keys.containsAll(setOf("id", "name", "colors"))
        return when {
            compact && !readable -> Shape.Compact
            readable && !compact -> Shape.Readable
            else -> null
        }
    }

    fun isThemeJson(bytes: ByteArray): Boolean {
        val root = root(bytes) ?: return false
        if (root.keys.any { it in setOf("skin", "variants", "rows", "input") }) return false
        val compactMarkers = root.keys.count { it in setOf("i", "n", "c") }
        return compactMarkers >= 2 || ("id" in root && "name" in root)
    }

    /** Pure conversion. Sound/binding values use the strict existing pack validators. */
    fun parse(bytes: ByteArray): ThemePack? {
        return runCatching {
            val root = root(bytes) ?: return null
            val shape = shape(root) ?: return null
            val compact = if (shape == Shape.Compact) {
                JsonUtil.lenient.decodeFromJsonElement<CompactTheme>(root)
            } else null
            val theme = compact?.toKeyboardTheme()
                ?: JsonUtil.lenient.decodeFromJsonElement<ReadableTheme>(root).toKeyboardTheme()
            val scheme = theme.colors
            val name = theme.name.trim().take(64).ifBlank { "导入主题" }
            val skinId = "${UserThemePack.ID_PREFIX}palette-${DigestUtil.sha256Hex(bytes).take(16)}"
            val seed = UserThemePack.blankPackFromScheme(scheme, name, skinId, isDark(scheme.background))
                .copy(
                    // These are concrete Jime geometry values, not Hime override fields.
                    cornerRadiusDp = scheme.cornerRadius,
                    keyHMarginDp = scheme.keyHMargin,
                    keyVMarginDp = scheme.keyVMargin,
                    candidateBarUsesNinePatch = scheme.panel.candidateBarUsesNinePatch,
                    floatingCandidatesUseNinePatch = scheme.panel.floatingCandidatesUseNinePatch,
                )
            val sounds = if (compact == null) null else when (val raw = root["ks"]) {
                null, is JsonNull -> null
                is JsonObject -> JsonObject(raw.mapKeys { (key, _) ->
                    when (key) {
                        "c" -> "click"
                        "d" -> "delete"
                        "m" -> "modifier"
                        "a" -> "actions"
                        else -> key
                    }
                })
                else -> return null
            }
            val keySounds = when (val parsed = ThemeKeySoundsParser.parse(sounds)) {
                is ThemeKeySoundsResult.Ok -> parsed.sounds
                is ThemeKeySoundsResult.Failed -> return null
            }
            val bindingRoot = when (val raw = if (compact != null) root["bd"] else null) {
                null, is JsonNull -> JsonObject(emptyMap())
                is JsonObject -> buildJsonObject {
                    for ((key, field) in mapOf(
                        "f" to "bindFont", "fs" to "bindFontSet", "i" to "bindIconTheme",
                        "l" to "bindLayout", "ss" to "boundSoundSet",
                    )) raw[key]?.let { put(field, it) }
                    if (listOf("se", "sv", "sp").any { it in raw }) {
                        put("bindSound", buildJsonObject {
                            raw["se"]?.let { put("enabled", it) }
                            raw["sv"]?.let { put("volume", it) }
                            raw["sp"]?.let { put("customSoundPath", it) }
                        })
                    }
                }
                else -> return null
            }
            val binding = when (val parsed = ThemeBindingParser.parse(bindingRoot)) {
                is ThemeBindingResult.Ok -> parsed.binding
                is ThemeBindingResult.Failed -> return null
            }
            val pack = seed.copy(keySounds = keySounds, binding = binding)
            when (val validated = ThemePackParser.parse(UserThemePack.encode(pack), skinId, pack.assetPath)) {
                is ThemePackResult.Ok -> validated.pack
                is ThemePackResult.Failed -> null
            }
        }.getOrNull()
    }

    /** Save a new user pack without replacing an existing id or hiding it in an existing family. */
    fun importInto(root: File, bytes: ByteArray, existingPacks: Collection<ThemePack> = emptyList()): Imported? {
        val parsed = parse(bytes) ?: return null
        val entries = SkinCatalog.load(root).entries
        val previous = entries.firstOrNull { it.id == parsed.skinId }
        val canReplace = previous?.source == UserThemePack.SOURCE
        val id = if (canReplace) {
            parsed.skinId
        } else {
            val ids = entries.map { it.id }.toSet()
            (1..(SkinCatalog.MAX_ENTRIES + 1)).asSequence().map {
                if (it == 1) parsed.skinId else "${parsed.skinId}-$it"
            }.firstOrNull { it !in ids && !SkinCatalog.skinDir(root, it).exists() } ?: return null
        }
        val families = (
            entries.filter { it.id != id }.map { it.name } +
                existingPacks.filter { it.skinId != id }.map { it.name }
            ).map(::familyIdFor).toSet()
        val name = (1..(SkinCatalog.MAX_ENTRIES + 1)).asSequence().map {
            if (it == 1) parsed.name else "${parsed.name.take(58)} $it"
        }.firstOrNull { familyIdFor(it).isNotBlank() && familyIdFor(it) !in families } ?: return null
        val pack = parsed.copy(skinId = id, name = name, assetPath = "skins/$id/${UserThemePack.PACK_FILE_NAME}")
        if (!UserThemePack.savePack(root, pack)) return null
        val packDir = UserThemePack.packFile(root, id).parentFile ?: return null
        fun hasPackAsset(ref: String): Boolean = runCatching {
            val base = packDir.canonicalFile
            val asset = File(packDir, ref).canonicalFile
            asset.path.startsWith(base.path + File.separator) && asset.isFile
        }.getOrDefault(false)
        val audioRefs = pack.keySounds.referencedFiles() +
            listOfNotNull(pack.binding.sound?.customSoundPath)
        val missingAudio = audioRefs.filterNot(::hasPackAsset).toSet()
        return Imported(
            pack = pack,
            missingAudioRefs = missingAudio,
            missingBackground = pack.backgroundImage?.let { !hasPackAsset(it) } ?: false,
        )
    }

    // Jime's file shape has no isDark field; infer the single variant from background brightness.
    private fun isDark(argb: Int): Boolean =
        (299 * (argb ushr 16 and 255) + 587 * (argb ushr 8 and 255) + 114 * (argb and 255)) < 128_000
}
