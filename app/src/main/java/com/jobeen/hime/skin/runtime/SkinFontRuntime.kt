// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

import android.content.Context
import android.graphics.Typeface
import android.graphics.Paint
import android.os.Build
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.keyboard.theme.SkinFonts
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinFontRanges
import java.io.File
import java.util.LinkedHashMap

/** Resolves skin-private font files without registering them in global user preferences. */
object SkinFontRuntime {
    private data class FontKey(val path: String, val modified: Long, val length: Long)
    private data class CacheKey(val files: List<FontKey>, val style: Int, val weight: Int?)
    private data class ResolvedKey(
        val root: String, val sourceHash: String, val generation: Int, val family: String,
        val style: Int, val weight: Int?, val text: String?,
    )

    private val cache = object : LinkedHashMap<CacheKey, Typeface>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, Typeface>?): Boolean =
            size > 32
    }
    private val resolved = object : LinkedHashMap<ResolvedKey, Typeface>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ResolvedKey, Typeface>?): Boolean =
            size > 128
    }

    /** Returns a matching embedded/system face, then [fallbackTypeface] on any invalid asset. */
    @Synchronized
    fun typefaceFor(
        context: Context,
        snapshot: SkinSnapshot?,
        family: String?,
        style: Int,
        fallbackTypeface: Typeface,
        text: String? = null,
        weight: Int? = null,
    ): Typeface {
        val requestedWeight = weight?.takeIf { it in 100..900 }
        fun weighted(face: Typeface): Typeface = when {
            requestedWeight == null -> face
            Build.VERSION.SDK_INT >= 28 -> Typeface.create(face, requestedWeight, style and Typeface.ITALIC != 0)
            else -> {
                val bold = requestedWeight >= 600
                val italic = style and Typeface.ITALIC != 0
                val legacyStyle = when {
                    bold && italic -> Typeface.BOLD_ITALIC
                    bold -> Typeface.BOLD
                    italic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
                Typeface.create(face, legacyStyle)
            }
        }
        if (family.isNullOrBlank()) return weighted(fallbackTypeface)
        val faceName = SkinFonts.findFaceName(family, snapshot?.skinFontFaces.orEmpty().map { it.name })
        if (faceName == null) {
            return weighted(GlobalFonts.typefaceForFamily(context, family, style) ?: fallbackTypeface)
        }
        // Imported assets are immutable and content-addressed. A new snapshot/hash
        // invalidates this key, so dynamic labels do not stat font files on each keypress.
        val resolvedKey = snapshot?.let {
            ResolvedKey(it.assetDir.absolutePath, it.sourceHash, it.generation, faceName.lowercase(),
                style, requestedWeight, text)
        }
        resolvedKey?.let { resolved[it] }?.let { return it }
        val targetWeight = requestedWeight ?: if (style and Typeface.BOLD != 0) 700 else 400
        // Filter before constructing either fallback path. Android's family builder
        // cannot enforce an arbitrary Unicode range inside a single font file.
        // Whole-label coverage prevents restricted PUA/general faces leaking into
        // each other's text and keeps multi-codepoint emoji in one shaping run.
        val faces = SkinFontRanges.orderedFaces(
            snapshot?.skinFontFaces.orEmpty(), faceName, targetWeight, text,
        )
        val root = runCatching { snapshot?.assetDir?.canonicalFile }.getOrNull() ?: return fallbackTypeface
        val files = faces.mapNotNull { face ->
            if (!com.jobeen.hime.skin.pack.KeyboardSkinDocument.isSafeFontAssetPath(face.assetId)) return@mapNotNull null
            val file = runCatching { File(root, face.assetId).canonicalFile }.getOrNull() ?: return@mapNotNull null
            val rootPath = root.path.trimEnd(File.separatorChar) + File.separator
            if (!file.path.startsWith(rootPath) || !file.isFile ||
                file.length() !in 12L..com.jobeen.hime.skin.pack.KeyboardSkinDocument.MAX_FONT_ASSET_BYTES.toLong()
            ) return@mapNotNull null
            face to file
        }
        if (files.isEmpty()) return fallbackTypeface
        val key = CacheKey(files.map { FontKey(it.second.path, it.second.lastModified(), it.second.length()) }, style, requestedWeight)
        val built = cache[key] ?: runCatching {
            val primary = Typeface.createFromFile(files.first().second)
            val styled = weighted(Typeface.create(primary, style))
            if (Build.VERSION.SDK_INT >= 29 && files.size > 1) {
                val families = files.map { file ->
                    val fontBuilder = android.graphics.fonts.Font.Builder(file.second)
                    file.first.weight?.let(fontBuilder::setWeight)
                    android.graphics.fonts.FontFamily.Builder(fontBuilder.build()).build()
                }
                val fallback = Typeface.CustomFallbackBuilder(families.first())
                families.drop(1).forEach { family -> fallback.addCustomFallback(family) }
                fallback.setStyle(android.graphics.fonts.FontStyle(
                    targetWeight,
                    if (style and Typeface.ITALIC != 0) android.graphics.fonts.FontStyle.FONT_SLANT_ITALIC
                    else android.graphics.fonts.FontStyle.FONT_SLANT_UPRIGHT,
                )).build()
            } else styled
        }.getOrNull()?.also { cache[key] = it } ?: return fallbackTypeface
        // Android 7–9 cannot construct a custom multi-font fallback family. Choose a
        // declared face covering this complete label (notably PUA icon characters).
        if (Build.VERSION.SDK_INT < 29 && !text.isNullOrEmpty() &&
            !Paint().apply { typeface = built }.hasGlyph(text)) {
            for ((_, file) in files.drop(1)) {
                val singleKey = CacheKey(listOf(FontKey(file.path, file.lastModified(), file.length())), style, requestedWeight)
                val candidate = cache[singleKey] ?: runCatching {
                    weighted(Typeface.create(Typeface.createFromFile(file), style))
                }.getOrNull()?.also { cache[singleKey] = it } ?: continue
                if (Paint().apply { typeface = candidate }.hasGlyph(text)) {
                    resolvedKey?.let { resolved[it] = candidate }
                    return candidate
                }
            }
            return fallbackTypeface
        }
        resolvedKey?.let { resolved[it] = built }
        return built
    }
}
