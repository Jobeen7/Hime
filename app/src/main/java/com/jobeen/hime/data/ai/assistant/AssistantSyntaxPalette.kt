/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant

import kotlin.math.pow

/**
 * 代码高亮调色板（来源：配置助手移植 S1，取自 AssistantMarkdownView.SyntaxPalette）。
 *
 * 纯 Kotlin 颜色算术，不碰 android.graphics／ColorUtils——JVM
 * 单测可直接断言每种 token 在深浅两面都 ≥ 4.5:1 对照度。
 * 渲染层把这里的 ARGB Int 转 Compose Color 用。
 */
class AssistantSyntaxPalette(surface: Int, private val text: Int) {
    private val opaqueSurface = setAlpha(surface, 255)
    private val dark = luminance(opaqueSurface) < 0.5
    private val backgrounds = intArrayOf(
        opaqueSurface,
        blend(opaqueSurface, 0xff15803d.toInt(), if (dark) 0.18f else 0.08f),
        blend(opaqueSurface, 0xffb4232b.toInt(), if (dark) 0.18f else 0.08f),
    )
    private val colors = Array(AssistantSyntaxHighlighter.Tone.entries.size) { tone ->
        IntArray(AssistantSyntaxHighlighter.Kind.entries.size) { kind ->
            readable(candidate(AssistantSyntaxHighlighter.Kind.entries[kind]), backgrounds[tone])
        }
    }

    internal fun background(tone: AssistantSyntaxHighlighter.Tone): Int = backgrounds[tone.ordinal]
    internal fun foreground(
        kind: AssistantSyntaxHighlighter.Kind,
        tone: AssistantSyntaxHighlighter.Tone,
    ): Int = colors[tone.ordinal][kind.ordinal]

    private fun candidate(kind: AssistantSyntaxHighlighter.Kind): Int = when (kind) {
        AssistantSyntaxHighlighter.Kind.KEY, AssistantSyntaxHighlighter.Kind.HUNK_HEADER ->
            if (dark) 0xff91caff.toInt() else 0xff0059a7.toInt()
        AssistantSyntaxHighlighter.Kind.STRING ->
            if (dark) 0xffe4c28b.toInt() else 0xff70501f.toInt()
        AssistantSyntaxHighlighter.Kind.NUMBER ->
            if (dark) 0xffffb68f.toInt() else 0xff8d3a00.toInt()
        AssistantSyntaxHighlighter.Kind.LITERAL ->
            if (dark) 0xffd5b0ff.toInt() else 0xff7b32a4.toInt()
        AssistantSyntaxHighlighter.Kind.COMMENT ->
            if (dark) 0xff9faf9e.toInt() else 0xff526b57.toInt()
        AssistantSyntaxHighlighter.Kind.PUNCTUATION ->
            if (dark) 0xffb8bec8.toInt() else 0xff5b5e66.toInt()
        AssistantSyntaxHighlighter.Kind.META, AssistantSyntaxHighlighter.Kind.FILE_HEADER ->
            if (dark) 0xffd8c178.toInt() else 0xff855800.toInt()
        AssistantSyntaxHighlighter.Kind.ADDED_MARKER ->
            if (dark) 0xff86d995.toInt() else 0xff166534.toInt()
        AssistantSyntaxHighlighter.Kind.REMOVED_MARKER ->
            if (dark) 0xffffa8ad.toInt() else 0xffa52228.toInt()
        AssistantSyntaxHighlighter.Kind.ADDED_LINE, AssistantSyntaxHighlighter.Kind.REMOVED_LINE -> text
    }

    private fun readable(candidate: Int, background: Int): Int {
        val opaque = setAlpha(candidate, 255)
        if (contrast(opaque, background) >= MIN_CONTRAST) return opaque
        val target = if (contrast(0xff000000.toInt(), background) >=
            contrast(0xffffffff.toInt(), background)
        ) 0xff000000.toInt() else 0xffffffff.toInt()
        var low = 0f
        var high = 1f
        repeat(12) {
            val middle = (low + high) / 2
            if (contrast(blend(opaque, target, middle), background) >= MIN_CONTRAST) high = middle else low = middle
        }
        return blend(opaque, target, high)
    }

    companion object {
        const val MIN_CONTRAST = 4.5

        fun setAlpha(color: Int, alpha: Int): Int =
            (color and 0x00ffffff) or ((alpha and 0xff) shl 24)

        fun blend(from: Int, to: Int, ratio: Float): Int {
            val r = ratio.coerceIn(0f, 1f)
            fun channel(shift: Int): Int {
                val a = (from shr shift) and 0xff
                val b = (to shr shift) and 0xff
                return (a + (b - a) * r).toInt().coerceIn(0, 255)
            }
            return (0xff shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }

        /** WCAG 相对亮度（sRGB）。 */
        fun luminance(color: Int): Double {
            fun linear(channel: Int): Double {
                val c = channel / 255.0
                return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
            }
            val r = linear((color shr 16) and 0xff)
            val g = linear((color shr 8) and 0xff)
            val b = linear(color and 0xff)
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }

        fun contrast(a: Int, b: Int): Double {
            val la = luminance(setAlpha(a, 255))
            val lb = luminance(setAlpha(b, 255))
            val (high, low) = if (la >= lb) la to lb else lb to la
            return (high + 0.05) / (low + 0.05)
        }
    }
}
