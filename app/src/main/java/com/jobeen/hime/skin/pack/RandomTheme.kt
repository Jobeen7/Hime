// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.skin.appearance.WallpaperPalette
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 随机主题（C4）：随机配色 → [ThemePack]，及对比度/色相/饱和度/明度四项评分。
 *
 * 纯函数，不读 assets、不碰磁盘、不建新存储：
 * - 生成：给定 [Random]（默认系统随机；单测传固定种子可复现）+ 深浅，
 *   按主色相派生一整套 21 必填角色；文字一律在黑/白二选一取对比度
 *   高者——对任意底色亮度，二者必有一方对比度 ≥ 4.58（WCAG 数学，
 *   黑白比在亮度 0.179 处交于 4.58），故主文字恒过 4.5 门槛；
 *   生成色全不透明（[WallpaperPalette.luminance] 不处理 alpha，
 *   半透明会让对比度算值失真）。
 * - 评分：复用 [WallpaperPalette.contrastRatio] / [luminance]（不另造
 *   颜色工具）；HSV 换算自写纯函数——树内无可 JVM 单测的 HSV 工具
 *   （编辑器页用的是 android.graphics.Color，主机单测调不了）。
 *   离线派生运算器不在运行期，不可用、不引用。
 * - 应用：生成包经 [toKeyboardTheme] 转 [KeyboardTheme]，走既有
 *   ThemeImport/ThemeStore 自定义主题槽（固定 id 原位替换，不占新槽，
 *   落盘复用既有 themes.json），再按风景激活口径设主题 id；
 *   应用函数在主题页，不在本文件。
 */
object RandomTheme {

    /**
     * 随机主题 id 前缀（M-A7）：`pack:` 是内置清单保留前缀，不复用；
     * 随机包走用户包追加路径，每次生成内容不同即 id 不同
     * （内容 hash 后 8 位），不再是固定 id 原位替换。
     */
    const val RANDOM_THEME_ID_PREFIX = "user:random-"

    /** 随机主题显示名（KeyboardTheme.displayName 对未知 id 原样取 name）。 */
    const val RANDOM_THEME_NAME = "随机主题"

    /** 四项评分（0..100）+ 加权总分。 */
    data class ThemeScore(
        val contrast: Int,
        val hue: Int,
        val saturation: Int,
        val lightness: Int,
        val overall: Int,
    )

    /** 主文字对比度下限（WCAG AA 正常字）；次文字下限与壁纸取色同口径 3.0。 */
    const val MIN_MAIN_CONTRAST = 4.5
    const val MIN_SECONDARY_CONTRAST = 3.0
}

/**
 * 随机生成一整套主题包。深浅未指定时随机取。
 * 色相：主色相随机；强调色 60% 取类比（±40°）、40% 取互补（150°~210°），
 * 保证色相和谐分高；明度按深浅分带，键面与底板拉开层次。
 */
fun generateRandomThemePack(random: Random = Random.Default, isDark: Boolean? = null): ThemePack {
    val dark = isDark ?: random.nextBoolean()
    val baseHue = random.nextFloat() * 360f
    val accentHue = run {
        val offset = if (random.nextFloat() < 0.6f) {
            random.nextFloat() * 80f - 40f
        } else {
            150f + random.nextFloat() * 60f
        }
        ((baseHue + offset) % 360f + 360f) % 360f
    }
    fun range(min: Float, max: Float): Float = min + random.nextFloat() * (max - min)
    // 明度带（深 / 浅各一套）：底 < 键 < 弹出层，层层拉开。
    val (bgV, boardV, keyV, popupV) = if (dark) {
        Quad(range(0.05f, 0.12f), range(0.09f, 0.16f), range(0.15f, 0.25f), range(0.20f, 0.30f))
    } else {
        Quad(range(0.95f, 1.0f), range(0.92f, 0.97f), range(0.97f, 1.0f), range(0.96f, 1.0f))
    }
    val bgS = if (dark) range(0.15f, 0.45f) else range(0.04f, 0.14f)
    val keyS = if (dark) range(0.08f, 0.30f) else range(0.02f, 0.10f)
    val accentS = range(0.55f, 0.85f)
    val accentV = if (dark) range(0.45f, 0.65f) else range(0.50f, 0.70f)

    val backgroundColor = hsvToArgb(baseHue, bgS, bgV)
    val keyboardColor = hsvToArgb(baseHue, bgS * 0.8f, boardV)
    val keyBackgroundColor = hsvToArgb(baseHue, keyS, keyV)
    val popupBackgroundColor = hsvToArgb(baseHue, keyS, popupV)
    val barColor = hsvToArgb(baseHue, bgS, bgV)
    val keyPressedColor = hsvToArgb(baseHue, keyS, (keyV + if (dark) 0.08f else -0.08f).coerceIn(0.05f, 1f))
    val specialKeyBackgroundColor = hsvToArgb(baseHue, keyS, (keyV + if (dark) -0.03f else -0.05f).coerceIn(0.05f, 1f))
    val accentKeyBackgroundColor = hsvToArgb(accentHue, accentS, accentV)
    val dividerColor = hsvToArgb(baseHue, keyS * 0.5f, if (dark) 0.35f else 0.75f)

    // 文字：每面黑/白二选一取对比度高者（恒 ≥ 4.58，见文件头注释）。
    fun textOn(bg: Int): Int {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        return if (WallpaperPalette.contrastRatio(black, bg) >= WallpaperPalette.contrastRatio(white, bg)) black else white
    }
    val keyTextColor = textOn(keyBackgroundColor)
    val altKeyTextColor = textOn(specialKeyBackgroundColor)
    val accentKeyTextColor = textOn(accentKeyBackgroundColor)
    val candidateTextColor = textOn(popupBackgroundColor)

    val colors = linkedMapOf(
        "backgroundColor" to backgroundColor,
        "barColor" to barColor,
        "keyboardColor" to keyboardColor,
        "keyBackgroundColor" to keyBackgroundColor,
        "keyTextColor" to keyTextColor,
        "candidateTextColor" to candidateTextColor,
        // 次文字与主文字同面同选（同过 4.5，严于 3.0 下限）。
        "candidateLabelColor" to candidateTextColor,
        "candidateCommentColor" to candidateTextColor,
        "altKeyBackgroundColor" to specialKeyBackgroundColor,
        "altKeyTextColor" to altKeyTextColor,
        "accentKeyBackgroundColor" to accentKeyBackgroundColor,
        "accentKeyTextColor" to accentKeyTextColor,
        "keyPressHighlightColor" to keyPressedColor,
        "keyShadowColor" to if (dark) 0xFF000000.toInt() else 0xFF888888.toInt(),
        "popupBackgroundColor" to popupBackgroundColor,
        "popupTextColor" to candidateTextColor,
        "spaceBarColor" to keyBackgroundColor,
        "dividerColor" to dividerColor,
        "clipboardEntryColor" to keyBackgroundColor,
        "genericActiveBackgroundColor" to accentKeyBackgroundColor,
        "genericActiveForegroundColor" to accentKeyTextColor,
        "waterRippleColor" to accentKeyBackgroundColor,
        // §3.2-7 独立配色 8 项：与对应主文字同值，图标/副字不另起色。
        "keyAltTextColor" to keyTextColor,
        "keyIconColor" to keyTextColor,
        "altKeyIconColor" to altKeyTextColor,
        "accentKeyIconColor" to accentKeyTextColor,
        "spaceKeyTextColor" to keyTextColor,
        "spaceKeyIconColor" to keyTextColor,
        "backspaceKeyTextColor" to altKeyTextColor,
        "backspaceKeyIconColor" to altKeyTextColor,
    )
    // 21 必填角色必须齐全（缺失即本函数 bug，测试会抓）。
    check(ThemePackParser.REQUIRED_COLOR_ROLES.all { it in colors }) {
        "generated pack missing required roles"
    }
    // M-A7：id 由包内容派生（同内容同 id，可复现；不同内容不同 id，
    // 每次生成追加一新包，不再固定 id 原位替换）。
    val skinId = RandomTheme.RANDOM_THEME_ID_PREFIX +
        DigestUtil.sha256Hex(
            colors.entries.sortedBy { it.key }
                .joinToString(",") { "${it.key}=${it.value}" }
                .toByteArray(Charsets.UTF_8),
        ).take(8)
    return ThemePack(
        skinId = skinId,
        assetPath = "",
        name = RandomTheme.RANDOM_THEME_NAME,
        isDark = dark,
        version = "",
        colors = colors,
        backgroundImage = null,
    )
}

/** 四项评分（0..100；缺失角色按最差计，不补默认值冒充）。 */
fun scoreThemePack(pack: ThemePack): RandomTheme.ThemeScore {
    val contrast = contrastScore(pack)
    val hue = hueScore(pack)
    val saturation = saturationScore(pack)
    val lightness = lightnessScore(pack)
    val overall = (contrast * 4 + hue * 2 + saturation * 2 + lightness * 2) / 10.0
    return RandomTheme.ThemeScore(contrast, hue, saturation, lightness, overall.roundToInt().coerceIn(0, 100))
}

// ---- 对比度：六对文字/底面取最低比；3.0→0 分、7.0→100 分 ----
private fun contrastScore(pack: ThemePack): Int {
    val pairs = listOf(
        "keyTextColor" to "keyBackgroundColor",
        "altKeyTextColor" to "altKeyBackgroundColor",
        "accentKeyTextColor" to "accentKeyBackgroundColor",
        "candidateTextColor" to "popupBackgroundColor",
        "candidateLabelColor" to "popupBackgroundColor",
        "candidateCommentColor" to "popupBackgroundColor",
    )
    var minRatio = Double.MAX_VALUE
    for ((fgRole, bgRole) in pairs) {
        val fg = pack.color(fgRole)
        val bg = pack.color(bgRole)
        val ratio = if (fg == null || bg == null) 1.0
        else WallpaperPalette.contrastRatio(fg, bg)
        minRatio = minOf(minRatio, ratio)
    }
    return ((minRatio - 3.0) / (7.0 - 3.0) * 100.0).roundToInt().coerceIn(0, 100)
}

// ---- 色相：强调色与主色类比（≤45°）或互补（≥135°）满分，90° 最低 30；
// 底板与键面色相一致（≤30°）满分；两项 2:1 加权 ----
private fun hueScore(pack: ThemePack): Int {
    fun hueOf(role: String): Float? = pack.color(role)?.let { rgbToHsv(it)[0] }
    val baseHue = hueOf("keyBackgroundColor") ?: return 0
    val accentHue = hueOf("accentKeyBackgroundColor") ?: return 0
    val bgHue = hueOf("backgroundColor") ?: return 0
    val d = hueDistance(baseHue, accentHue)
    val harmony = when {
        d <= 45f || d >= 135f -> 100
        else -> 30 + (70 * (1f - minOf(d - 45f, 135f - d) / 45f)).roundToInt()
    }
    val coherenceDistance = hueDistance(bgHue, baseHue)
    val coherence = when {
        coherenceDistance <= 30f -> 100
        coherenceDistance >= 90f -> 40
        else -> (100 - (coherenceDistance - 30f) * 60f / 60f).roundToInt()
    }
    return ((harmony * 2 + coherence) / 3.0).roundToInt().coerceIn(0, 100)
}

// ---- 饱和度：键面宜素（≤0.35 满分）、强调色宜鲜（0.4~0.85 满分）、
// 工具栏宜素（≤0.4 满分）；三项均分 ----
private fun saturationScore(pack: ThemePack): Int {
    fun satOf(role: String): Float? = pack.color(role)?.let { rgbToHsv(it)[1] }
    val keySat = satOf("keyBackgroundColor") ?: return 0
    val accentSat = satOf("accentKeyBackgroundColor") ?: return 0
    val barSat = satOf("barColor") ?: return 0
    val keyScore = when {
        keySat <= 0.35f -> 100
        keySat >= 0.8f -> 50
        else -> (100 - (keySat - 0.35f) * 50f / 0.45f).roundToInt()
    }
    val accentScore = when {
        accentSat in 0.4f..0.85f -> 100
        accentSat < 0.4f -> (accentSat / 0.4f * 100f).roundToInt()
        else -> (100 - (accentSat - 0.85f) * 20f / 0.15f).roundToInt()
    }
    val barScore = when {
        barSat <= 0.4f -> 100
        else -> (100 - (barSat - 0.4f) * 40f / 0.6f).roundToInt()
    }
    return ((keyScore + accentScore + barScore) / 3.0).roundToInt().coerceIn(0, 100)
}

// ---- 明度：底板亮度合乎深浅（深 ≤0.10 / 浅 ≥0.85 满分）+ 键面与底板
// 亮度差 ≥0.03 满分；两项均分 ----
private fun lightnessScore(pack: ThemePack): Int {
    val bg = pack.color("backgroundColor") ?: return 0
    val keyBg = pack.color("keyBackgroundColor") ?: return 0
    val bgLum = WallpaperPalette.luminance(bg)
    val modeFit = if (pack.isDark) {
        when {
            bgLum <= 0.10 -> 100
            bgLum >= 0.30 -> 0
            else -> (100 - (bgLum - 0.10) * 100 / 0.20).roundToInt()
        }
    } else {
        when {
            bgLum >= 0.85 -> 100
            bgLum <= 0.60 -> 0
            else -> ((bgLum - 0.60) * 100 / 0.25).roundToInt()
        }
    }
    val separation = abs(WallpaperPalette.luminance(keyBg) - bgLum)
    val separationScore = (separation / 0.03 * 100.0).roundToInt().coerceIn(0, 100)
    return ((modeFit + separationScore) / 2.0).roundToInt().coerceIn(0, 100)
}

/** 色相环距离（0..180）。 */
internal fun hueDistance(a: Float, b: Float): Float {
    val d = abs(a - b) % 360f
    return if (d > 180f) 360f - d else d
}

/** HSV → 不透明 ARGB（纯函数；android.graphics.Color 主机单测调不了，故自写）。 */
internal fun hsvToArgb(h: Float, s: Float, v: Float): Int {
    val hh = ((h % 360f) + 360f) % 360f / 60f
    val c = v * s
    val x = c * (1f - abs(hh % 2f - 1f))
    val m = v - c
    val (r, g, b) = when (hh.toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return (0xFF shl 24) or
        (((r + m) * 255f).roundToInt().coerceIn(0, 255) shl 16) or
        (((g + m) * 255f).roundToInt().coerceIn(0, 255) shl 8) or
        ((b + m) * 255f).roundToInt().coerceIn(0, 255)
}

/** ARGB → HSV（h 0..360，s/v 0..1；无彩色时 h=0）。 */
internal fun rgbToHsv(argb: Int): FloatArray {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val h = when {
        delta == 0f -> 0f
        max == r -> 60f * (((g - b) / delta) % 6f)
        max == g -> 60f * ((b - r) / delta + 2f)
        else -> 60f * ((r - g) / delta + 4f)
    }
    val s = if (max == 0f) 0f else delta / max
    return floatArrayOf(((h % 360f) + 360f) % 360f, s, max)
}

private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)
