// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.SkinFontFace
import com.jobeen.hime.skin.model.SkinFontRanges
import com.jobeen.hime.skin.model.parseSpriteMaps
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject

/** A complete keyboard skin: named pages, appearance variants and explicit page routes. */
@Serializable
data class KeyboardSkinDocument(
    val defaultPage: String,
    val pages: Map<String, KeyboardSkinPage>,
    val routes: Map<String, String> = emptyMap(),
    /** Skin-local font faces; font files are installed beside keyboard image assets. */
    val fontFaces: List<SkinFontFace> = emptyList(),
) {
    @Transient
    private val layouts = mutableMapOf<String, LayoutModel>()

    /** Parsed once per document/page; keyboard drawing never parses JSON or reads files. */
    @Synchronized
    fun layoutModel(pageId: String): LayoutModel? {
        layouts[pageId]?.let { return it }
        val page = pages[pageId] ?: return null
        if (page.layout.toString().toByteArray(Charsets.UTF_8).size > LayoutModelJson.MAX_FILE_BYTES) {
            return null
        }
        val model = LayoutModelJson.decodeTree(page.layout, pageId)?.model ?: return null
        // Imported keyboards can contain NONE placeholders and combined long-press actions;
        // editor-only restrictions must not silently remove valid source behavior.
        if (model.rows.isEmpty() || model.keyCount == 0 || model.keyCount > LayoutModelJson.MAX_KEYS_TOTAL) return null
        layouts[pageId] = model
        return model
    }

    /** Exact route, phone variant, portrait variant, named page, then the declared default. */
    fun resolvePage(
        type: String, landscape: Boolean = false, device: String = "phone",
        floating: Boolean = false,
    ): String {
        val orientation = if (landscape) "landscape" else "portrait"
        val candidates = (if (floating) listOf("$device:floating:$type", "phone:floating:$type") else emptyList()) + listOf(
            "$device:$orientation:$type", "phone:$orientation:$type",
            "$device:portrait:$type", "phone:portrait:$type",
        )
        for (route in candidates) routes[route]?.takeIf { it in pages }?.let { return it }
        return type.takeIf { it in pages } ?: defaultPage
    }

    fun encode(): ByteArray = JsonUtil.lenient.encodeToString(this).toByteArray(Charsets.UTF_8)

    /** All referenced images, including inactive dark variants, must travel with the document. */
    fun assetReferences(): Set<String> = buildSet {
        addAll(fontFaces.map { it.assetId })
        fun addStyle(style: SkinStyle) {
            addAll(listOfNotNull(
                style.backgroundImage, style.darkBackgroundImage,
                style.candidateSurfaceImage, style.floatingSurfaceImage,
            ))
            for (layer in style.decorations) {
                addAll(listOfNotNull(layer.normalImage, layer.highlightImage).map { it.file })
            }
            for (face in style.keyStyles.values) {
                for (key in listOf("cartoonImages", "physicsImages")) {
                    face.values[key]?.split(',')?.filter { it.isNotBlank() }?.let { addAll(it) }
                }
                addAll(listOfNotNull(
                    face.normalImage, face.pressedImage,
                    face.leftConnectedImage, face.rightConnectedImage,
                ).map { it.file })
                for (layer in face.layers) {
                    addAll(listOfNotNull(layer.normalImage, layer.highlightImage).map { it.file })
                }
                for (variant in face.conditionalVariants) {
                    addAll(listOfNotNull(variant.normalImage, variant.pressedImage).map { it.file })
                    for (layer in variant.layers) {
                        addAll(listOfNotNull(layer.normalImage, layer.highlightImage).map { it.file })
                    }
                }
            }
        }
        for (page in pages.values) {
            addStyle(page.lightStyle)
            page.darkStyle?.let { addStyle(it) }
            addAll(page.sprites.keys)
        }
    }

    fun validate(): List<String> = buildList {
        if (pages.isEmpty() || pages.size > MAX_PAGES) add("pages: invalid count")
        if (defaultPage !in pages) add("defaultPage: missing page")
        for ((id, page) in pages) {
            if (!PAGE_ID.matches(id)) add("pages: invalid id $id")
            if (layoutModel(id) == null) add("pages.$id.layout: invalid layout")
            val spriteMaps = parseSpriteMaps(page.sprites)
            for ((file, frames) in page.sprites) {
                val declared = frames as? JsonObject
                if (declared == null || declared.size != spriteMaps[file]?.size) {
                    add("pages.$id.sprites.$file: invalid frames")
                }
            }
            addAll(page.lightStyle.validate().map { "pages.$id.lightStyle.$it" })
            page.darkStyle?.let { style ->
                addAll(style.validate().map { "pages.$id.darkStyle.$it" })
            }
        }
        if (routes.size > MAX_ROUTES) add("routes: too many routes")
        for ((route, page) in routes) {
            if (!ROUTE.matches(route)) add("routes: invalid route $route")
            if (page !in pages) add("routes.$route: missing page")
        }
        val refs = assetReferences()
        if (fontFaces.size > MAX_FONT_FACES) add("fontFaces: too many faces")
        val fontNames = fontFaces.map { it.name.trim().lowercase() to it.weight }
        if (fontNames.any { it.first.isBlank() || it.first.length > 128 } || fontNames.toSet().size != fontNames.size) {
            add("fontFaces: invalid or duplicate family name")
        }
        for (face in fontFaces) {
            if (!isSafeFontAssetPath(face.assetId)) add("fontFaces: invalid asset path ${face.assetId}")
            if (face.weight != null && face.weight !in 100..900) add("fontFaces: invalid weight")
            if (!SkinFontRanges.valid(face.ranges)) add("fontFaces: invalid Unicode ranges")
        }
        if (refs.size > MAX_ASSETS) add("assets: too many assets")
        if (refs.map { it.lowercase() }.toSet().size != refs.size) add("assets: colliding paths")
        for (ref in refs) if (!isSafeAssetPath(ref) && !isSafeFontAssetPath(ref)) add("assets: invalid path $ref")
    }

    /** Exact ownership rejects both absent resources and unreferenced files. */
    fun validateAssets(assets: Map<String, ByteArray>): Boolean {
        if (validate().isNotEmpty() || assets.keys != assetReferences()) return false
        if (assets.values.sumOf { it.size.toLong() } > MAX_TOTAL_ASSET_BYTES) return false
        val fontRefs = fontFaces.map { it.assetId }.toSet()
        return assets.all { (path, bytes) ->
            if (path in fontRefs) isValidFont(path, bytes) else isValidImage(path, bytes)
        }
    }

    companion object {
        const val MAX_DOCUMENT_BYTES = 8 * 1024 * 1024
        const val MAX_ASSET_BYTES = 16 * 1024 * 1024
        const val MAX_TOTAL_ASSET_BYTES = 64L * 1024 * 1024
        const val MAX_ASSETS = 512
        const val MAX_FONT_FACES = 16
        const val MAX_FONT_ASSET_BYTES = 16 * 1024 * 1024
        const val MAX_PAGES = 64
        const val MAX_ROUTES = 512
        private val PAGE_ID = Regex("[A-Za-z0-9_:-][A-Za-z0-9_.:-]{0,127}")
        private val ROUTE = Regex("[A-Za-z0-9_-]{1,32}:(portrait|landscape|floating):[A-Za-z0-9_-]{1,64}")
        private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)

        fun decode(bytes: ByteArray): KeyboardSkinDocument? {
            if (bytes.isEmpty() || bytes.size > MAX_DOCUMENT_BYTES) return null
            return runCatching {
                JsonUtil.lenient.decodeFromString<KeyboardSkinDocument>(bytes.toString(Charsets.UTF_8))
                    .takeIf { it.validate().isEmpty() }
            }.getOrNull()
        }

        /** Keep the resources/ namespace in the archive, on disk and in SkinImageRef.file. */
        fun isSafeAssetPath(path: String): Boolean {
            if (!path.startsWith("resources/") || path.length > 512 ||
                path.any { it in "\\:*?\"<>|" || it.isWhitespace() || it.code < 32 || it.code == 127 }
            ) return false
            val parts = path.split('/')
            if (parts.any { it.isEmpty() || it == "." || it == ".." || it.endsWith('.') || it.endsWith(' ') }) {
                return false
            }
            return path.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg", "webp")
        }

        /** Safe skin-local font file path (fonts are never passed to image decoders). */
        fun isSafeFontAssetPath(path: String): Boolean {
            if (!path.startsWith("fonts/") || path.length > 512 ||
                path.any { it in "\\:*?\"<>|" || it.isWhitespace() || it.code < 32 || it.code == 127 }
            ) return false
            val parts = path.split('/')
            if (parts.size != 2 || parts.any { it.isEmpty() || it == "." || it == ".." || it.endsWith('.') || it.endsWith(' ') }) return false
            val ext = path.substringAfterLast('.').lowercase()
            return ext in setOf("ttf", "otf", "ttc")
        }

        /** Minimal SFNT signature check before Android Typeface.createFromFile. */
        fun isValidFont(path: String, bytes: ByteArray): Boolean {
            if (!isSafeFontAssetPath(path) || bytes.isEmpty() || bytes.size > MAX_FONT_ASSET_BYTES || bytes.size < 12) return false
            fun uint(at: Int): Long = (0..3).fold(0L) { value, index ->
                (value shl 8) or (bytes[at + index].toLong() and 0xff)
            }
            fun sfnt(at: Int): Boolean {
                if (at < 0 || at.toLong() + 12L > bytes.size) return false
                val signature = uint(at)
                if (signature != 0x00010000L && signature != 0x4f54544fL) return false
                val tableCount = ((bytes[at + 4].toInt() and 0xff) shl 8) or (bytes[at + 5].toInt() and 0xff)
                if (tableCount !in 1..256 || at.toLong() + 12L + tableCount * 16L > bytes.size) return false
                return (0 until tableCount).all { index ->
                    val record = at + 12 + index * 16
                    val offset = uint(record + 8)
                    val length = uint(record + 12)
                    offset + length <= bytes.size.toLong()
                }
            }
            if (uint(0) != 0x74746366L) return sfnt(0)
            val count = uint(8)
            if (count !in 1L..16L || 12L + count * 4L > bytes.size) return false
            return (0 until count.toInt()).all { index ->
                val offset = uint(12 + index * 4)
                offset <= Int.MAX_VALUE && sfnt(offset.toInt())
            }
        }

        /** File signature checks run before Android image decoding; images are not icon SVGs. */
        fun isValidImage(path: String, bytes: ByteArray): Boolean {
            if (!isSafeAssetPath(path) || bytes.isEmpty() || bytes.size > MAX_ASSET_BYTES) return false
            fun ascii(at: Int, text: String): Boolean = at + text.length <= bytes.size &&
                text.indices.all { (bytes[at + it].toInt() and 0xff) == text[it].code }
            return when (path.substringAfterLast('.').lowercase()) {
                "png" -> bytes.size >= 33 && PNG.indices.all { bytes[it] == PNG[it] } &&
                    bytes.sliceArray(8..11).contentEquals(byteArrayOf(0, 0, 0, 13)) && ascii(12, "IHDR") &&
                    positivePngDimension(bytes, 16) && positivePngDimension(bytes, 20)
                "jpg", "jpeg" -> bytes.size >= 4 && bytes[0] == 0xff.toByte() &&
                    bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte() &&
                    bytes[3] != 0.toByte() && bytes[3] != 0xff.toByte()
                "webp" -> bytes.size >= 20 && ascii(0, "RIFF") && ascii(8, "WEBP") &&
                    (ascii(12, "VP8 ") || ascii(12, "VP8L") || ascii(12, "VP8X")) &&
                    littleEndianUInt(bytes, 4) + 8L == bytes.size.toLong()
                else -> false
            }
        }

        private fun positivePngDimension(bytes: ByteArray, at: Int): Boolean {
            val value = (0..3).fold(0L) { total, offset ->
                (total shl 8) or (bytes[at + offset].toLong() and 0xff)
            }
            return value in 1L..8192L
        }

        private fun littleEndianUInt(bytes: ByteArray, at: Int): Long = (0..3).fold(0L) { value, i ->
            value or ((bytes[at + i].toLong() and 0xff) shl (8 * i))
        }
    }
}

@Serializable
data class KeyboardSkinPage(
    val layout: JsonObject,
    val lightStyle: SkinStyle = SkinStyle(),
    val darkStyle: SkinStyle? = null,
    val sprites: JsonObject = JsonObject(emptyMap()),
)
