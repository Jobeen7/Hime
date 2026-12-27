// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Color compositing and WCAG contrast utilities for Cskin rendering.
 *
 * Unlike the legacy `padColor` workaround, ultra-low-alpha colors are never
 * replaced with opaque gray pads; compositing is used strictly to measure
 * effective contrast ratios.
 */
object CskinContrastGuard {

    private const val MIN_TEXT_CONTRAST = 3.0

    fun isLowAlpha(argb: Int?, threshold: Int = 0x0F): Boolean {
        if (argb == null) return false
        return ((argb ushr 24) and 0xFF) <= threshold
    }

    /** Composites [foreground] over [backdrop] using standard source-over alpha blending. */
    fun compositeOver(foreground: Int, backdrop: Int): Int {
        val fa = ((foreground ushr 24) and 0xFF) / 255f
        val fr = ((foreground ushr 16) and 0xFF)
        val fg = ((foreground ushr 8) and 0xFF)
        val fb = (foreground and 0xFF)

        val ba = ((backdrop ushr 24) and 0xFF) / 255f
        val br = ((backdrop ushr 16) and 0xFF)
        val bg = ((backdrop ushr 8) and 0xFF)
        val bb = (backdrop and 0xFF)

        val outA = fa + ba * (1f - fa)
        if (outA <= 0.0001f) return 0x00000000
        val outR = ((fr * fa + br * ba * (1f - fa)) / outA).toInt().coerceIn(0, 255)
        val outG = ((fg * fa + bg * ba * (1f - fa)) / outA).toInt().coerceIn(0, 255)
        val outB = ((fb * fa + bb * ba * (1f - fa)) / outA).toInt().coerceIn(0, 255)
        val alphaByte = (outA * 255f).toInt().coerceIn(0, 255)
        return (alphaByte shl 24) or (outR shl 16) or (outG shl 8) or outB
    }

    fun relativeLuminance(argb: Int): Double {
        fun channel(c: Int): Double {
            val s = (c and 0xFF) / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = channel(argb ushr 16)
        val g = channel(argb ushr 8)
        val b = channel(argb)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun contrastRatio(c1: Int, c2: Int): Double {
        val l1 = relativeLuminance(c1)
        val l2 = relativeLuminance(c2)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    /**
     * Ensures [foreground] remains legible over [background] (compositing over
     * a neutral dark/light reference surface only for the math check).
     */
    fun ensureContrast(
        foreground: Int,
        background: Int,
        dark: Boolean = false,
        minRatio: Double = MIN_TEXT_CONTRAST,
    ): Int {
        val referenceSurface = if (dark) 0xFF1C1C1E.toInt() else 0xFFE5E7EB.toInt()
        val effectiveBg = compositeOver(background, referenceSurface)
        val effectiveFg = compositeOver(foreground, effectiveBg)
        if (contrastRatio(effectiveFg, effectiveBg) >= minRatio) return foreground
        val whiteContrast = contrastRatio(0xFFFFFFFF.toInt(), effectiveBg)
        val blackContrast = contrastRatio(0xFF000000.toInt(), effectiveBg)
        return if (whiteContrast >= blackContrast) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
    }

    /** Darkens an ARGB color subtly for default lower-edge / shadow fallback. */
    fun shade(argb: Int, factor: Float = 0.78f): Int {
        val a = (argb ushr 24) and 0xFF
        val r = (((argb ushr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val g = (((argb ushr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val b = ((argb and 0xFF) * factor).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
