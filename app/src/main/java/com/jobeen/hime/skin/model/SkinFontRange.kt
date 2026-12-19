// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.model

import kotlinx.serialization.Serializable

/** Hime wire contract: inclusive Unicode scalar values, never UTF-16 code units. */
@Serializable
data class SkinFontRange(val first: Int, val last: Int = first)

/** Bounded font coverage rules shared by document validation and both Android font paths. */
object SkinFontRanges {
    const val MAX_RANGES = 64

    fun valid(ranges: List<SkinFontRange>): Boolean {
        if (ranges.size > MAX_RANGES) return false
        var previousLast = -1
        for (range in ranges.sortedBy { it.first }) {
            if (range.first !in 0..0x10FFFF || range.last !in range.first..0x10FFFF ||
                range.first <= 0xDFFF && range.last >= 0xD800 || range.first <= previousLast
            ) return false
            previousLast = range.last
        }
        return true
    }

    /** A restricted font must cover the entire label; do not split emoji/ZWJ sequences. */
    fun coversText(ranges: List<SkinFontRange>, text: String?): Boolean {
        if (ranges.isEmpty()) return true
        if (!valid(ranges) || text.isNullOrEmpty()) return false
        var offset = 0
        while (offset < text.length) {
            val codepoint = Character.codePointAt(text, offset)
            if (codepoint in 0xD800..0xDFFF || ranges.none { codepoint in it.first..it.last }) return false
            offset += Character.charCount(codepoint)
        }
        return true
    }

    /** Pure selection used before API 29 custom fallback and the old full-label hasGlyph path. */
    fun orderedFaces(
        faces: List<SkinFontFace>, family: String, targetWeight: Int, text: String?,
    ): List<SkinFontFace> {
        val eligible = faces.filter { coversText(it.ranges, text) }
        val requested = eligible.filter { it.name.equals(family, ignoreCase = true) }
            .sortedBy { kotlin.math.abs((it.weight ?: 400) - targetWeight) }
        return (requested + eligible.filterNot { it.name.equals(family, ignoreCase = true) })
            .distinctBy { it.assetId }
    }
}
