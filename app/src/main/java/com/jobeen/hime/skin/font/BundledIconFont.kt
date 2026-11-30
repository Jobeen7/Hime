// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.font

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import com.jobeen.hime.skin.diag.DiagLog

/**
 * 内置字体图标（F09b）：随包发行的 `assets/skin/bundled/fonts/bundled-icon-font.otf`
 * （COLR 彩色字形字体，19,580 B）。
 *
 * 覆盖面（实测 cmap，共 25 个码位）：空格 / 不换行空格 / £ / 22 个汉字
 * （全 切 剪 卿 厯 厵 叇 复 容 尾 撤 清 目 符 编 複 贴 趘 返 重 颜 首）。
 * 它不是通用字体，是这 22 个汉字的彩色字形来源——只在主键字体
 * 缺这些字时才顶上，其余文字一律不动。
 *
 * 接入口径（“多字体按序补缺”，纯函数核心 + Android 侧探针）：
 * 1. 文本不含覆盖码位 → 直接用主键字体（不探针、不加载图标字体）；
 * 2. 主键字体有全部字形 → 主键字体；
 * 3. 否则图标字体有全部字形 → 图标字体；
 * 4. 否则回主键字体（系统回退链兜底，绝不空白、绝不以 .notdef 方框示人——
 *    Paint.hasGlyph 为 false 时调用方仍画主键字体，由系统回退处理）。
 * 字体加载失败 → 回主键字体 + 一次性 WARN（只记异常类名）。
 * 本文件除 [resolveForLabel]/[typeface] 外均为纯函数，可 JVM 单测；
 * 字体文件有效性由交付时的 APK 内核对与真机验证。
 */
object BundledIconFont {

    /** 图标字体在 assets 内的路径。 */
    const val ASSET_PATH = "skin/bundled/fonts/bundled-icon-font.otf"

    /**
     * 图标字体 cmap 实测覆盖的码位（25 个；由字体文件本身决定，
     * 不是推测——见交付报告的 fontTools 核对）。
     */
    val COVERED_CODE_POINTS: Set<Int> = setOf(
        0x20, 0xA0, 0xA3,
        0x5168, 0x5207, 0x526A, 0x537F, 0x53AF, 0x53B5, 0x53C7,
        0x590D, 0x5BB9, 0x5C3E, 0x64A4, 0x6E05, 0x76EE,
        0x7B26, 0x7F16, 0x8907, 0x8D34, 0x8D98, 0x8FD4,
        0x91CD, 0x989C, 0x9996,
    )

    /** 文本是否含图标字体覆盖的码位（纯函数；不含则无需探针）。 */
    fun needsIconFont(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (cp in COVERED_CODE_POINTS) return true
            i += Character.charCount(cp)
        }
        return false
    }

    /**
     * 按序取第一个能画出全部字形的候选（纯函数，可 JVM 单测）：
     * candidates 按优先级排序；hasGlyph 由调用方注入（测试用假探针，
     * 真机用 Paint.hasGlyph）。无候选能画全时返回 null（调用方回主键字体）。
     */
    fun <T> pickFirstWithGlyph(
        text: String,
        candidates: List<T>,
        hasGlyph: (T, String) -> Boolean,
    ): T? {
        if (text.isEmpty()) return null
        for (candidate in candidates) {
            if (runCatching { hasGlyph(candidate, text) }.getOrDefault(false)) {
                return candidate
            }
        }
        return null
    }

    @Volatile
    private var cachedTypeface: Typeface? = null

    @Volatile
    private var typefaceFailedLogged = false

    /** 图标字体 Typeface（缓存；加载失败返回 null 并记一次性日志）。 */
    fun typeface(context: Context): Typeface? {
        cachedTypeface?.let { return it }
        val loaded = runCatching {
            Typeface.createFromAsset(context.assets, ASSET_PATH)
        }.getOrElse {
            if (!typefaceFailedLogged) {
                typefaceFailedLogged = true
                DiagLog.w(
                    "font", "bundled_icon_font_failed",
                    mapOf("error" to it.javaClass.simpleName),
                )
            }
            null
        }
        if (loaded != null) cachedTypeface = loaded
        return loaded
    }

    private val iconGlyphProbeCache = LinkedHashMap<String, Boolean>()
    private const val PROBE_CACHE_MAX = 128

    /**
     * 键面/候选文本的字形回落（调用方：主键字体已定、文本已知时调）：
     * 不含覆盖码位 → 主键字体；主键字体能画全 → 主键字体；
     * 图标字体能画全 → 图标字体；否则主键字体（系统回退兜底）。
     * 图标字体加载失败 → 主键字体。探针结果按文本缓存（上限 128 项，
     * 超限清 oldest；键面文本数为个位数，恒不触发）。
     */
    fun resolveForLabel(context: Context, base: Typeface, text: String): Typeface {
        if (text.isEmpty() || !needsIconFont(text)) return base
        val basePaint = Paint().apply { typeface = base }
        if (runCatching { basePaint.hasGlyph(text) }.getOrDefault(true)) return base
        val icon = typeface(context) ?: return base
        val iconHas = synchronized(iconGlyphProbeCache) {
            iconGlyphProbeCache[text]?.let { return@synchronized it }
            val probed = runCatching {
                Paint().apply { typeface = icon }.hasGlyph(text)
            }.getOrDefault(false)
            if (iconGlyphProbeCache.size >= PROBE_CACHE_MAX) iconGlyphProbeCache.clear()
            iconGlyphProbeCache[text] = probed
            probed
        }
        return if (iconHas) icon else base
    }
}
