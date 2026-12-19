// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.random

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 随机生成主题（皮肤第二三批 E 组）。
 *
 * 机制对照来源仓 D 最新版的随机主题（HSL 配色方案五种：
 * 类似／互补／三色／分裂互补／单色；深浅两套明度带；候选按
 * 对比度／色相和谐／饱和／明度分布四项加权打分，最多生成
 * [MAX_ATTEMPTS] 个候选取最高分，达到 [EARLY_STOP_SCORE] 提前停），
 * 落点适配 Hime：直接产出 [KeyboardColors.ColorScheme]，由调用方
 * 经既有用户主题包链落盘激活（与「新增主题」同一漏斗），不新建
 * 随机槽存储、不占自定义主题槽位。
 *
 * 与来源仓的一处口径差：来源仓随机决定深浅并关掉跟随系统；
 * Hime 颜色模式是用户已定三段式，生成时按当前生效深浅
 * （[preferDark]）生成，点生成即在当前模式可见，不翻用户模式。
 * [preferDark] 为 null 时按来源仓口径 38% 概率深色。
 */
object RandomThemeGenerator {

    const val MAX_ATTEMPTS = 100
    const val EARLY_STOP_SCORE = 88

    val SCHEMES = listOf("analogous", "complementary", "triadic", "split-comp", "mono")

    data class Result(
        val scheme: KeyboardColors.ColorScheme,
        val isDark: Boolean,
        val scoreTotal: Int,
        val attempts: Int,
        val schemeName: String,
    )

    /** 候选色表：角色名 → 不透明 ARGB。角色集与打分对同表。 */
    private data class Candidate(
        val colors: Map<String, Int>,
        val schemeName: String,
        val isDark: Boolean,
        val surfaceStyle: KeyboardColors.SurfaceStyle,
    )

    fun generateBest(
        random: Random = Random.Default,
        preferDark: Boolean? = null,
    ): Result {
        var best: Candidate? = null
        var bestScore = Int.MIN_VALUE
        var attempts = 0
        while (attempts < MAX_ATTEMPTS) {
            val candidate = generateCandidate(random, preferDark)
            val score = score(candidate)
            attempts++
            if (score > bestScore) {
                bestScore = score
                best = candidate
            }
            if (bestScore >= EARLY_STOP_SCORE) break
        }
        val winner = checkNotNull(best) { "no random theme candidate generated" }
        return Result(
            scheme = toColorScheme(winner),
            isDark = winner.isDark,
            scoreTotal = bestScore,
            attempts = attempts,
            schemeName = winner.schemeName,
        )
    }

    /**
     * 随机选一套已装主题（来源仓 D「随机选主题」同语义）：
     * 从库中排除当前生效项后等概率挑一个；库中不足两套返回 null，
     * 调用方不切换、不提示假成功。
     */
    fun pickFromLibrary(
        ids: List<String>,
        activeId: String?,
        random: Random = Random.Default,
    ): String? {
        val candidates = ids.filter { it != activeId }
        if (candidates.isEmpty()) return null
        return candidates[random.nextInt(candidates.size)]
    }

    private fun generateCandidate(random: Random, preferDark: Boolean?): Candidate {
        val isDark = preferDark ?: (random.nextDouble() < 0.38)
        val schemeName = SCHEMES[(random.nextDouble() * SCHEMES.size).toInt()]
        val baseHue = random.nextDouble() * 360.0
        var accentHue = when (schemeName) {
            "analogous" -> baseHue + (20.0 + random.nextDouble() * 30.0)
            "complementary" -> baseHue + 180.0
            "triadic" -> baseHue + 120.0
            "split-comp" -> baseHue + 150.0
            else -> baseHue
        }
        accentHue = ((accentHue % 360.0) + 360.0) % 360.0
        val baseSat = 22.0 + random.nextDouble() * 45.0

        // 明度带（深／浅两套）：底板、键面、键字、描边、强调、面板、气泡。
        val bgL: Double; val bgS: Double
        val keyBgL: Double; val keyBgS: Double
        val keyTextL: Double; val keyTextS: Double
        val borderL: Double; val borderS: Double
        val accentL: Double; val accentS: Double
        val panelBgL: Double; val panelBgS: Double
        val pinnerBgL: Double; val pinnerBgS: Double
        if (isDark) {
            bgL = 9.0 + random.nextDouble() * 8.0; bgS = baseSat * 0.25
            keyBgL = 22.0 + random.nextDouble() * 8.0; keyBgS = baseSat * 0.42
            keyTextL = 88.0 + random.nextDouble() * 8.0; keyTextS = baseSat * 0.15
            borderL = 34.0 + random.nextDouble() * 12.0; borderS = baseSat * 0.42
            accentL = 52.0 + random.nextDouble() * 14.0; accentS = baseSat * 0.72
            panelBgL = 15.0 + random.nextDouble() * 8.0; panelBgS = baseSat * 0.28
            pinnerBgL = 26.0 + random.nextDouble() * 10.0; pinnerBgS = baseSat * 0.38
        } else {
            bgL = 96.0 + random.nextDouble() * 3.0; bgS = baseSat * 0.12
            keyBgL = 89.0 + random.nextDouble() * 7.0; keyBgS = baseSat * 0.32
            keyTextL = 16.0 + random.nextDouble() * 14.0; keyTextS = baseSat * 0.42
            borderL = 74.0 + random.nextDouble() * 14.0; borderS = baseSat * 0.32
            accentL = 42.0 + random.nextDouble() * 14.0; accentS = baseSat * 0.68
            panelBgL = 93.0 + random.nextDouble() * 4.0; panelBgS = baseSat * 0.18
            pinnerBgL = 85.0 + random.nextDouble() * 8.0; pinnerBgS = baseSat * 0.28
        }
        val accentTextL = if (accentL < 55.0) 96.0 else 12.0
        val accentTextS = if (accentL < 55.0) 8.0 else 15.0

        fun c(hue: Double, sat: Double, light: Double): Int = hslToArgb(hue, sat, light)
        val colors = linkedMapOf(
            "keyBackground" to c(baseHue, keyBgS, keyBgL),
            "keyPressed" to c(baseHue, keyBgS + 8.0, if (isDark) keyBgL + 6.0 else keyBgL - 8.0),
            "keyBorder" to c(baseHue, borderS, borderL),
            "keyText" to c(baseHue, keyTextS, keyTextL),
            "specialBackground" to c(baseHue, keyBgS * 0.85, if (isDark) keyBgL + 4.0 else keyBgL - 4.0),
            "specialPressed" to c(baseHue, keyBgS + 6.0, if (isDark) keyBgL + 8.0 else keyBgL - 10.0),
            "specialText" to c(baseHue, keyTextS, keyTextL),
            "accentBackground" to c(accentHue, accentS, accentL),
            "accentPressed" to c(accentHue, accentS, accentL - 10.0),
            "accentText" to c(accentHue, accentTextS, accentTextL),
            "altText" to c(baseHue, keyTextS * 0.5, if (isDark) keyTextL - 22.0 else keyTextL + 26.0),
            "background" to c(baseHue, bgS, bgL),
            "panelBackground" to c(baseHue, panelBgS, panelBgL),
            "toolbarText" to c(baseHue, keyTextS * 0.7, keyTextL - 4.0),
            "toolbarActived" to c(accentHue, accentS * 0.92, accentL),
            "candidateText" to c(baseHue, keyTextS, keyTextL),
            "candidateIndex" to c(accentHue, accentS * 0.88, accentL),
            "candidateDivider" to c(baseHue, borderS * 0.85, borderL),
            "toolbarPressed" to c(accentHue, accentS * 0.5, if (isDark) panelBgL + 10.0 else panelBgL - 5.0),
            "pinnerBackground" to c(baseHue, pinnerBgS, pinnerBgL),
            "pinnerText" to c(baseHue, keyTextS, keyTextL),
            "pinnerSecondary" to c(baseHue, keyTextS * 0.5, if (isDark) keyTextL - 22.0 else keyTextL + 22.0),
            "toastBackground" to c(baseHue, keyBgS * 0.6, if (isDark) 32.0 else 28.0),
            "toastText" to c(baseHue, 8.0, 96.0),
        )
        return Candidate(
            colors = colors,
            schemeName = schemeName,
            isDark = isDark,
            surfaceStyle = if (random.nextDouble() * 2.0 < 1.0) {
                KeyboardColors.SurfaceStyle.Raised
            } else {
                KeyboardColors.SurfaceStyle.Flat
            },
        )
    }

    private fun toColorScheme(candidate: Candidate): KeyboardColors.ColorScheme {
        val m = candidate.colors
        fun v(key: String): Int = m.getValue(key)
        return KeyboardColors.ColorScheme(
            keyBackground = v("keyBackground"),
            keyPressed = v("keyPressed"),
            // 描边恒透明：与内置主题 2026-11-05 口径一致，生成色只进打分。
            keyBorderStroke = 0,
            specialKeyBackground = v("specialBackground"),
            specialKeyPressed = v("specialPressed"),
            specialKeyBorderStroke = 0,
            accentKeyBackground = v("accentBackground"),
            accentKeyPressed = v("accentPressed"),
            accentKeyBorderStroke = 0,
            keyText = v("keyText"),
            specialKeyText = v("specialText"),
            accentKeyText = v("accentText"),
            altText = v("altText"),
            background = v("background"),
            surfaceStyle = candidate.surfaceStyle,
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = v("panelBackground"),
                toolbarText = v("toolbarText"),
                toolbarActived = v("toolbarActived"),
                toolbarIcon = v("toolbarText"),
                candidateBackground = v("panelBackground"),
                candidateText = v("candidateText"),
                candidateIndex = v("candidateIndex"),
                candidateDivider = v("candidateDivider"),
                selectedCandidateText = v("toolbarActived"),
                candidateComment = v("pinnerSecondary"),
                candidatePressed = v("toolbarPressed"),
                toolbarPressed = v("toolbarPressed"),
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = v("pinnerBackground"),
                textColor = v("pinnerText"),
                secondaryTextColor = v("pinnerSecondary"),
            ),
            toastBackground = v("toastBackground"),
            toastText = v("toastText"),
        )
    }

    /**
     * 审美打分（0–100）：对比度 40 + 色相和谐 25 + 饱和 20 + 明度分布 15，
     * 权重与惩罚档位与来源仓 D 的打分口径一致。
     */
    private fun score(candidate: Candidate): Int {
        val m = candidate.colors
        val pairs = listOf(
            Triple("keyText", "keyBackground", 6),
            Triple("specialText", "specialBackground", 5),
            Triple("accentText", "accentBackground", 6),
            Triple("candidateText", "panelBackground", 4),
            Triple("toolbarText", "panelBackground", 4),
            Triple("candidateIndex", "panelBackground", 3),
            Triple("pinnerText", "pinnerBackground", 4),
            Triple("pinnerSecondary", "pinnerBackground", 2),
            Triple("altText", "background", 3),
        )
        var weighted = 0.0
        var totalWeight = 0
        var minRatio = 21.0
        for ((fg, bg, weight) in pairs) {
            val ratio = contrastRatio(m.getValue(fg), m.getValue(bg))
            minRatio = min(minRatio, ratio)
            val ratioScore = when {
                ratio >= 7.0 -> 1.0
                ratio >= 4.5 -> 0.85
                ratio >= 3.0 -> 0.6
                ratio >= 2.0 -> 0.3
                ratio >= 1.5 -> 0.1
                else -> 0.0
            }
            weighted += ratioScore * weight
            totalWeight += weight
        }
        var contrastScore = (weighted / totalWeight) * 40.0
        if (minRatio < 2.0) contrastScore *= 0.25
        else if (minRatio < 3.0) contrastScore *= 0.55

        val baseHue = hueOf(m.getValue("keyBackground"))
        val d1 = hueDistance(baseHue, hueOf(m.getValue("accentBackground")))
        val d2 = hueDistance(baseHue, hueOf(m.getValue("panelBackground")))
        val d3 = hueDistance(baseHue, hueOf(m.getValue("pinnerBackground")))
        fun evalHue(distance: Double): Double = when {
            distance <= 15.0 -> 1.0
            distance in 20.0..50.0 -> 1.0
            distance in 100.0..140.0 -> 0.92
            distance in 155.0..205.0 -> 0.95
            distance in 50.0..100.0 -> 0.35
            distance in 140.0..155.0 -> 0.7
            distance in 205.0..300.0 -> 0.25
            else -> 0.15
        }
        var hueScore = 25.0 * evalHue(d1)
        if (d2 > 60.0) hueScore -= 5.0
        if (d3 > 60.0) hueScore -= 3.0
        if (candidate.schemeName == "mono" && d1 > 30.0) hueScore -= 6.0
        hueScore = max(0.0, hueScore)

        val hsl = m.values.map { hslOf(it) }
        val saturations = hsl.map { it.second }
        val avgSat = saturations.average()
        val maxSat = saturations.maxOrNull() ?: 0.0
        var satScore = 20.0
        if (maxSat > 92.0) satScore -= 15.0
        else if (maxSat > 82.0) satScore -= 8.0
        else if (maxSat > 72.0) satScore -= 3.0
        if (avgSat < 22.0 || avgSat > 48.0) {
            satScore -= if (avgSat < 12.0 || avgSat > 60.0) 9.0 else 3.0
        }
        satScore = max(0.0, satScore)

        val lightnesses = hsl.map { it.third }
        val avgLight = lightnesses.average()
        val variance = lightnesses.sumOf { (it - avgLight).pow(2) } / lightnesses.size
        val sd = sqrt(variance)
        var lightScore = 15.0
        if (sd < 8.0) lightScore -= 10.0
        else if (sd < 12.0) lightScore -= 5.0
        else if (sd > 42.0) lightScore -= 8.0
        else if (sd > 32.0) lightScore -= 3.0
        lightScore = max(0.0, lightScore)

        return floor(contrastScore + hueScore + satScore + lightScore + 0.5).toInt()
    }

    internal fun hslToArgb(hue: Double, saturation: Double, lightness: Double): Int {
        val h = ((hue % 360.0) + 360.0) % 360.0
        val s = saturation.coerceIn(0.0, 100.0) / 100.0
        val l = lightness.coerceIn(0.0, 100.0) / 100.0
        val chroma = (1.0 - abs(2.0 * l - 1.0)) * s
        val x = chroma * (1.0 - abs((h / 60.0 % 2.0) - 1.0))
        val m = l - chroma / 2.0
        val (r, g, b) = when {
            h < 60.0 -> Triple(chroma, x, 0.0)
            h < 120.0 -> Triple(x, chroma, 0.0)
            h < 180.0 -> Triple(0.0, chroma, x)
            h < 240.0 -> Triple(0.0, x, chroma)
            h < 300.0 -> Triple(x, 0.0, chroma)
            else -> Triple(chroma, 0.0, x)
        }
        fun channel(v: Double): Int = floor((v + m) * 255.0 + 0.5).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }

    /** ARGB → (色相°, 饱和%, 明度%)。 */
    internal fun hslOf(argb: Int): Triple<Double, Double, Double> {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val l = (maxC + minC) / 2.0
        if (maxC == minC) return Triple(0.0, 0.0, l * 100.0)
        val d = maxC - minC
        val s = if (l > 0.5) d / (2.0 - maxC - minC) else d / (maxC + minC)
        val h = when (maxC) {
            r -> ((g - b) / d + if (g < b) 6.0 else 0.0) * 60.0
            g -> ((b - r) / d + 2.0) * 60.0
            else -> ((r - g) / d + 4.0) * 60.0
        }
        return Triple(h, s * 100.0, l * 100.0)
    }

    private fun hueOf(argb: Int): Double = hslOf(argb).first

    private fun hueDistance(first: Double, second: Double): Double {
        val distance = abs(first - second) % 360.0
        return if (distance > 180.0) 360.0 - distance else distance
    }

    /** WCAG 相对亮度（0.03928 拐点，与来源仓打分口径一致）。 */
    fun relativeLuminance(argb: Int): Double {
        fun linear(channel: Int): Double {
            val c = channel / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear((argb shr 16) and 0xFF) +
            0.7152 * linear((argb shr 8) and 0xFF) +
            0.0722 * linear(argb and 0xFF)
    }

    private fun contrastRatio(first: Int, second: Int): Double {
        val l1 = relativeLuminance(first)
        val l2 = relativeLuminance(second)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }
}
