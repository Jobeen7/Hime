// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import com.jobeen.hime.base.speech.cloud.AndroidBase64Codec
import com.jobeen.hime.base.speech.cloud.Base64Codec
import kotlin.math.roundToInt

/**
 * B2 图标加载（外观全接批）：把图标主题里的图标值转成 Android Drawable。
 *
 * 只建加载器，不接渲染：调用方（B3，KeyView / BaseKeyboard 的键路径）
 * 传图标值字符串（[com.jobeen.hime.skin.pack.IconThemeRegistry.svgFor]
 * 返回的原始值）与键槽位，拿 Drawable 去画。本文件不动 KeyView /
 * BaseKeyboard，不碰设置页 / 编辑器页。
 *
 * 图标值的三种实测形式（内置图标主题 JSON 全量统计）：
 * - `data:image/png[;tint=1];base64,…`：base64 PNG；`tint=1` 时调用方
 *   传键文字色着色（无标记或无色值时不着色）。
 * - 内联 SVG（`<svg …>`，或 `<?xml …?>` 前缀 + `<svg`）：Android 原生
 *   不支持 SVG；经 [SvgRenderer] 缝口分发，生产默认
 *   [AndroidSvgRenderer]（com.caverock:androidsvg-aar 1.4，B3 接入）。
 * - Android Vector XML（`<vector xmlns:android=…>`，仅 1 处）：与 SVG
 *   同走 [SvgRenderer] 缝口（[AndroidSvgRenderer] 内转
 *   VectorDrawableCompat 解析）。
 *
 * 缩放：`key_icon_scale` / `space_icon_scale` 是图标主题 JSON 顶层的
 * 字段（实测 0.95 / 1.15–1.32，缺失默认 1.0），HimeIconTheme.kt 里没有
 * 这两个字段——调用方从主题 JSON 读出后经 [IconScales] 传入；空格键
 * （`keys.space`）用 space scale，其余用 key scale。
 *
 * 可测性：值解析 / 缩放 / 缓存键是纯函数（JVM 单测覆盖，不用
 * Robolectric）；Android 位图路径经 [PngIconRenderer] /
 * [SvgRenderer] 注入，生产实现只有 [AndroidPngIconRenderer] 一层薄
 * 壳（BitmapFactory 解码 + 缩放 + 着色），JVM 单测覆盖不到，由 CI
 * 编译 + 代码评审覆盖，不谎称已执行验证。
 */

/** 图标值的形式。 */
enum class IconValueKind {
    /** `data:image/png[;tint=1];base64,…` */
    PNG_DATA_URI,
    /** 内联 SVG 字符串（可带 `<?xml …?>` 前缀）。 */
    INLINE_SVG,
    /** Android Vector XML（`<vector xmlns:android=…>`）。 */
    ANDROID_VECTOR,
    /** `file:button_icons/<name>` 文件图标（四修放行，来源仓同口径）。 */
    FILE_ICON,
    /** 非空但无法识别的值。 */
    UNSUPPORTED,
}

/** [KeyIconValueParser.parse] 的解析结果（纯数据，可 JVM 单测）。 */
data class ParsedIconValue(
    val kind: IconValueKind,
    /** PNG 解码后的字节（仅 [IconValueKind.PNG_DATA_URI]）。 */
    val pngBytes: ByteArray? = null,
    /** data URI 头含 `tint=1`（仅 PNG；着色与否还看调用方是否传色值）。 */
    val tint: Boolean = false,
    /** SVG / Vector 原文（仅 [IconValueKind.INLINE_SVG] / [IconValueKind.ANDROID_VECTOR]）。 */
    val svgText: String? = null,
)

/**
 * 图标值解析（纯函数）：分类 + base64 解码 + tint 标记。
 * 失败口径：空值 / base64 非法 / 空 payload / PNG 魔数不符 → null，
 * 不抛异常；未知非空值 → [IconValueKind.UNSUPPORTED]，不冒充他类。
 * Base64 经 [Base64Codec]（生产 [AndroidBase64Codec]），不另起编解码。
 */
object KeyIconValueParser {

    /** PNG 文件头魔数。 */
    private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    fun parse(value: String, codec: Base64Codec): ParsedIconValue? {
        if (value.isBlank()) return null
        val trimmed = value.trim()
        if (trimmed.startsWith("data:image/png;") || trimmed.startsWith("data:image/png;base64,")) {
            val comma = trimmed.indexOf(',')
            if (comma < 0) return null
            val header = trimmed.substring(0, comma)
            val payload = trimmed.substring(comma + 1)
            if (payload.isBlank() || !header.endsWith(";base64")) return null
            val bytes = runCatching { codec.decode(payload) }.getOrNull() ?: return null
            if (!isPng(bytes) || !pngWithinBudget(bytes)) return null
            return ParsedIconValue(
                kind = IconValueKind.PNG_DATA_URI,
                pngBytes = bytes,
                tint = pngHeaderNeedsTint(header),
            )
        }
        if (trimmed.startsWith("<vector") ||
            (trimmed.startsWith("<?xml") && "<vector" in trimmed)
        ) {
            return ParsedIconValue(kind = IconValueKind.ANDROID_VECTOR, svgText = trimmed)
        }
        if (trimmed.startsWith("<svg") ||
            (trimmed.startsWith("<?xml") && "<svg" in trimmed)
        ) {
            return ParsedIconValue(
                kind = IconValueKind.INLINE_SVG,
                svgText = trimmed,
                tint = svgIsMonochrome(trimmed),
            )
        }
        // M-F4：`svg:` 方案前缀 + 内联 SVG（水彩主题 4 键：keys.language／
        // keys.language_ascii／keys.space／keys.symbols）。前缀是显式
        // 方案标记，去掉后即标准内联 SVG；渲染侧收 svgText 原文。
        if (trimmed.startsWith("svg:")) {
            val body = trimmed.removePrefix("svg:").trimStart()
            if (body.startsWith("<svg")) {
                return ParsedIconValue(
                    kind = IconValueKind.INLINE_SVG,
                    svgText = body,
                    tint = svgIsMonochrome(body),
                )
            }
        }
        if (isFileIconValue(trimmed)) {
            return ParsedIconValue(kind = IconValueKind.FILE_ICON, svgText = trimmed)
        }
        return ParsedIconValue(kind = IconValueKind.UNSUPPORTED)
    }

    /** `file:` 图标值（只认规范相对形，路径穿越在解析层即拒）。 */
    fun isFileIconValue(value: String): Boolean {
        val trimmed = value.trim()
        if (!trimmed.startsWith("file:button_icons/")) return false
        val name = trimmed.removePrefix("file:button_icons/")
        return name.isNotBlank() && '/' !in name && "\\" !in name &&
            name != "." && name != ".."
    }

    /**
     * 短文本/表情图标值（四修放行）：非可渲染值、非 file、长度
     * 不超过 32 的短串按文本图标渲染（来源仓文本值直接上屏）；
     * 资产 id／符号名由消费侧先行解析，不进此路。
     */
    fun textIconValue(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.length > 32) return null
        if (trimmed.startsWith("data:") || trimmed.startsWith("<") ||
            trimmed.startsWith("svg:") || trimmed.startsWith("file:")
        ) {
            return null
        }
        return trimmed
    }

    /**
     * PNG data URI 头是否带染色标记（对端口径）：参数按 `;` 切分，
     * trim+小写后等于 `tint=1` 或 `tint=true` 即染色。
     */
    internal fun pngHeaderNeedsTint(header: String): Boolean =
        header.split(';').any { it.trim().lowercase() in setOf("tint=1", "tint=true") }

    // 只认 fill/stroke 属性（来源仓口径）：style 里的色与渐变
    // stop-color 不计入单色判定，渐变靠近黑换墨保留。
    private val SVG_COLOR_ATTR = Regex(
        """(?i)(?:fill|stroke)\s*=\s*["']([^"']*)["']""",
    )

    /**
     * 内联 SVG 是否单色（四修照来源仓 isSvgMonochrome 移植）：
     * 扫全部 fill/stroke 属性，任一非灰阶即多色；多灰阶同样
     * 判多色（灰阶可编码高光/阴影，整图染色会压平，近黑部分
     * 走换墨路）；none/currentColor/transparent/inherit 与
     * 解析不了的值（url(#g) 等）跳过不判多色；无可判定颜色
     * （默认黑填充）按单色染色。
     */
    internal fun svgIsMonochrome(svg: String): Boolean {
        val grays = mutableSetOf<Int>()
        for (match in SVG_COLOR_ATTR.findAll(svg)) {
            val raw = match.groupValues[1].trim().lowercase()
            if (raw in setOf("none", "currentcolor", "transparent", "inherit")) continue
            val rgb = parseSvgColor(raw) ?: continue
            if (rgb.first != rgb.second || rgb.second != rgb.third) return false
            grays.add(rgb.first)
            if (grays.size > 1) return false
        }
        return true
    }

    /** 近黑阈值（来源仓 NEAR_BLACK_MAX）：每通道不超过此值即近黑。 */
    internal const val NEAR_BLACK_MAX = 0x30

    /**
     * 近黑换墨（四修照来源仓 recolorNearBlack 移植）：多色 SVG
     * 的近黑 fill/stroke 换成墨色（键/工具栏图标色），色点、
     * 渐变、透明度原样保留；深色底上黑笔画可见，浅色底墨色
     * 本就近黑观感不变。
     */
    internal fun recolorNearBlack(svg: String, inkColor: Int): String {
        val hex = "#%06X".format(inkColor and 0xFFFFFF)
        return SVG_COLOR_ATTR.replace(svg) { match ->
            val raw = match.groupValues[1].trim().lowercase()
            val rgb = parseSvgColor(raw) ?: return@replace match.value
            val nearBlack = rgb.first <= NEAR_BLACK_MAX &&
                rgb.second <= NEAR_BLACK_MAX && rgb.third <= NEAR_BLACK_MAX
            if (!nearBlack) {
                match.value
            } else {
                val attr = match.value.substringBefore('=')
                val quote = if ('"' in match.value) '"' else '\''
                "$attr=$quote$hex$quote"
            }
        }
    }

    /**
     * SVG 颜色解析：#rgb/#rrggbb（带 alpha 的 #argb/#aarrggbb
     * 全透明跳过）、rgb()/rgba()、命名色全表（与平台
     * Color.parseColor 同表）；解析不了返回 null（调用方跳过）。
     */
    private fun parseSvgColor(raw: String): Triple<Int, Int, Int>? {
        if (raw.startsWith("#")) {
            val hex = raw.drop(1)
            val full = when (hex.length) {
                3 -> hex.map { "$it$it" }.joinToString("")
                4 -> {
                    if (hex[0] == '0') return null
                    hex.drop(1).map { "$it$it" }.joinToString("")
                }
                6 -> hex
                8 -> {
                    if (hex.take(2) == "00") return null
                    hex.drop(2)
                }
                else -> return null
            }
            return Triple(
                full.substring(0, 2).toIntOrNull(16) ?: return null,
                full.substring(2, 4).toIntOrNull(16) ?: return null,
                full.substring(4, 6).toIntOrNull(16) ?: return null,
            )
        }
        if (raw.startsWith("rgb")) {
            val parts = raw.substringAfter('(').substringBefore(')')
                .split(',').map { it.trim() }
            if (parts.size < 3) return null
            if (parts.size >= 4 && (parts[3].toFloatOrNull() ?: 1f) == 0f) return null
            val channels = parts.take(3).map {
                if (it.endsWith("%")) {
                    it.dropLast(1).toFloatOrNull()?.let { v -> (v * 255f / 100f).toInt() }
                } else {
                    it.toIntOrNull()
                }
            }
            if (channels.any { it == null }) return null
            return Triple(channels[0]!!, channels[1]!!, channels[2]!!)
        }
        return NAMED_SVG_COLORS[raw]
    }

    /** 命名色表（平台 Color.parseColor 同表，值抄 CSS 标准色）。 */
    private val NAMED_SVG_COLORS: Map<String, Triple<Int, Int, Int>> = mapOf(
        "black" to Triple(0, 0, 0),
        "darkgray" to Triple(0x44, 0x44, 0x44),
        "darkgrey" to Triple(0x44, 0x44, 0x44),
        "gray" to Triple(0x88, 0x88, 0x88),
        "grey" to Triple(0x88, 0x88, 0x88),
        "lightgray" to Triple(0xCC, 0xCC, 0xCC),
        "lightgrey" to Triple(0xCC, 0xCC, 0xCC),
        "white" to Triple(0xFF, 0xFF, 0xFF),
        "red" to Triple(0xFF, 0, 0),
        "green" to Triple(0, 0xFF, 0),
        "blue" to Triple(0, 0, 0xFF),
        "yellow" to Triple(0xFF, 0xFF, 0),
        "cyan" to Triple(0, 0xFF, 0xFF),
        "magenta" to Triple(0xFF, 0, 0xFF),
        "aqua" to Triple(0, 0xFF, 0xFF),
        "fuchsia" to Triple(0xFF, 0, 0xFF),
        "lime" to Triple(0, 0xFF, 0),
        "maroon" to Triple(0x80, 0, 0),
        "navy" to Triple(0, 0, 0x80),
        "olive" to Triple(0x80, 0x80, 0),
        "purple" to Triple(0x80, 0, 0x80),
        "silver" to Triple(0xC0, 0xC0, 0xC0),
        "teal" to Triple(0, 0x80, 0x80),
    )

    /** PNG 魔数判定（编辑器选图与解析侧同口径）。 */
    internal fun isPngBytes(bytes: ByteArray): Boolean = isPng(bytes)

    private fun isPng(bytes: ByteArray): Boolean {
        if (bytes.size < PNG_MAGIC.size) return false
        return PNG_MAGIC.indices.all { bytes[it] == PNG_MAGIC[it] }
    }

    /** IHDR 尺寸预算：小文件声明巨幅像素（解码炸弹）在解析期即拒。 */
    internal fun pngWithinBudget(bytes: ByteArray): Boolean {
        if (bytes.size < 24) return false
        fun be32(at: Int): Long =
            ((bytes[at].toLong() and 0xFF) shl 24) or
                ((bytes[at + 1].toLong() and 0xFF) shl 16) or
                ((bytes[at + 2].toLong() and 0xFF) shl 8) or
                (bytes[at + 3].toLong() and 0xFF)
        val w = be32(16)
        val h = be32(20)
        return w in 1..MAX_ICON_SIDE_PX && h in 1..MAX_ICON_SIDE_PX &&
            w * h <= MAX_ICON_PIXELS
    }

    const val MAX_ICON_SIDE_PX = 2048L
    const val MAX_ICON_PIXELS = 4_194_304L

    private val SVG_VIEW_BOX = Regex(
        """viewBox\s*=\s*["']\s*[-+0-9.]+\s+[-+0-9.]+\s+([0-9.]+)\s+([0-9.]+)""",
    )
    private val VECTOR_VIEWPORT = Regex(
        """viewportWidth\s*=\s*["']([0-9.]+)["'][^>]*viewportHeight\s*=\s*["']([0-9.]+)["']""",
    )

    /**
     * 图标值固有尺寸（宽 to 高，未知返回 null）：PNG 读已解码
     * 字节的 IHDR，SVG 读 viewBox，Vector 读 viewport。供加载器
     * 按固有宽高比定目标尺寸——方形基准框曾把宽贴图
     * （空格 264x72）压成正方形。取已解析结果不重复解码，
     * 负缓存口径不变。
     */
    fun intrinsicSize(parsed: ParsedIconValue?): Pair<Float, Float>? {
        val bytes = parsed?.pngBytes
        if (bytes != null) {
            if (bytes.size < 24 || !isPng(bytes)) return null
            fun be32(at: Int): Long =
                ((bytes[at].toLong() and 0xFF) shl 24) or
                    ((bytes[at + 1].toLong() and 0xFF) shl 16) or
                    ((bytes[at + 2].toLong() and 0xFF) shl 8) or
                    (bytes[at + 3].toLong() and 0xFF)
            val w = be32(16)
            val h = be32(20)
            if (w !in 1..MAX_ICON_SIDE_PX || h !in 1..MAX_ICON_SIDE_PX) return null
            return w.toFloat() to h.toFloat()
        }
        val body = parsed?.svgText ?: return null
        val match = SVG_VIEW_BOX.find(body) ?: VECTOR_VIEWPORT.find(body) ?: return null
        val w = match.groupValues[1].toFloatOrNull() ?: return null
        val h = match.groupValues[2].toFloatOrNull() ?: return null
        if (w <= 0f || h <= 0f || !w.isFinite() || !h.isFinite()) return null
        return w to h
    }
}

/**
 * 图标缩放（纯数据 + 纯函数）：值来自图标主题 JSON 顶层
 * `key_icon_scale` / `space_icon_scale`，缺失默认 1.0。
 */
data class IconScales(
    val keyIconScale: Float = 1.0f,
    val spaceIconScale: Float = 1.0f,
    /** 工具栏图标缩放（toolbar./system. 槽；缺省跟 keyIconScale）。 */
    val toolbarIconScale: Float? = null,
    /** 用户图标倍率（百分比，偏好 iconScalePercent；缺省 100）。 */
    val userIconScalePercent: Int = 100,
) {
    companion object {
        const val SPACE_SLOT = "keys.space"

        // 双 clamp 口径（解包坐实，数值抄证据）：主题缩放先夹
        // [0.6, 1.8]，用户倍率夹 [70, 160]%，乘积再夹上限 2.0。
        const val MIN_THEME_SCALE = 0.6f
        const val MAX_THEME_SCALE = 1.8f
        const val MIN_USER_PERCENT = 70
        const val MAX_USER_PERCENT = 160
        const val MAX_SCALE = 2.0f
        const val MIN_ASPECT = 0.5f
        const val MAX_ASPECT = 4.5f

        /** 生效缩放 = clamp(theme,0.6,1.8) × clamp(user,70,160)/100，上限 2.0；非法主题值按 1.0、非法用户值按 100 计。 */
        fun effectiveScale(themeScale: Float, userIconScalePercent: Int): Float {
            val theme = themeScale.takeIf { it.isFinite() && it > 0f } ?: 1.0f
            val user = userIconScalePercent.takeIf { it > 0 } ?: 100
            val product = theme.coerceIn(MIN_THEME_SCALE, MAX_THEME_SCALE) *
                (user.coerceIn(MIN_USER_PERCENT, MAX_USER_PERCENT) / 100f)
            return product.coerceAtMost(MAX_SCALE)
        }

        /**
         * 槽位缩放分流（来源仓口径）：空格用 space scale，
         * keys./text_editor. 用 key scale，其余（toolbar./
         * system.）用 toolbar scale，再乘用户倍率（双 clamp）。
         */
        fun scaleForSlot(slot: String, scales: IconScales): Float {
            val raw = when {
                slot == SPACE_SLOT -> scales.spaceIconScale
                slot.startsWith("keys.") || slot.startsWith("text_editor.") ->
                    scales.keyIconScale
                else -> scales.toolbarIconScale ?: scales.keyIconScale
            }
            return effectiveScale(raw, scales.userIconScalePercent)
        }

        /** 宽高比夹 [0.5, 4.5]（解包坐实）：超宽收宽、超高收高。 */
        fun clampAspect(widthPx: Int, heightPx: Int): Pair<Int, Int> {
            if (widthPx <= 0 || heightPx <= 0) return widthPx to heightPx
            val aspect = widthPx.toFloat() / heightPx
            return when {
                aspect > MAX_ASPECT -> (heightPx * MAX_ASPECT).toInt().coerceAtLeast(1) to heightPx
                aspect < MIN_ASPECT -> widthPx to (widthPx / MIN_ASPECT).toInt().coerceAtLeast(1)
                else -> widthPx to heightPx
            }
        }

        /** 按缩放算目标像素尺寸（四舍五入；无基准尺寸时返回 0 to 0，调用方用原图尺寸）。 */
        fun scaledSize(widthPx: Int, heightPx: Int, scale: Float): Pair<Int, Int> {
            if (widthPx <= 0 || heightPx <= 0) return 0 to 0
            return clampAspect(
                (widthPx * scale).roundToInt().coerceAtLeast(1),
                (heightPx * scale).roundToInt().coerceAtLeast(1),
            )
        }

        /**
         * 按固有宽高比算目标像素尺寸：高 = 基准高 × 缩放，
         * 宽 = 高 × clamp(固有比, [MIN_ASPECT], [MAX_ASPECT])。
         * 方形图宽 = 高，与旧方形基准框行为一致；宽贴图不再被
         * 压扁。固有尺寸未知时回落 [scaledSize] 基准框口径。
         */
        fun aspectSize(
            baseWidthPx: Int,
            baseHeightPx: Int,
            scale: Float,
            intrinsic: Pair<Float, Float>?,
        ): Pair<Int, Int> {
            if (baseWidthPx <= 0 || baseHeightPx <= 0) return 0 to 0
            val (intrinsicWidth, intrinsicHeight) = intrinsic
                ?: return scaledSize(baseWidthPx, baseHeightPx, scale)
            if (intrinsicWidth <= 0f || intrinsicHeight <= 0f) {
                return scaledSize(baseWidthPx, baseHeightPx, scale)
            }
            val height = (baseHeightPx * scale).roundToInt().coerceAtLeast(1)
            val aspect = (intrinsicWidth / intrinsicHeight)
                .coerceIn(MIN_ASPECT, MAX_ASPECT)
            val width = (height * aspect).roundToInt().coerceAtLeast(1)
            return width to height
        }
    }
}

/** 一次加载的调用方参数。 */
data class KeyIconLoadOptions(
    /**
     * 墨色（键/工具栏图标色）：只对多色 SVG 近黑换墨生效；
     * 单色图 tint 由消费侧按 [IconDrawableInfo.tintWithTheme]
     * 同色落 setTint/imageTintList，加载器不烘焙（四修）。
     * null = 不换墨。
     */
    val tintColor: Int? = null,
    /** 主题 JSON 顶层的 key / space 缩放。 */
    val scales: IconScales = IconScales(),
    /** 键的基准像素尺寸（B3 传入键宽高）；0 = 用 PNG 原图尺寸。 */
    val baseWidthPx: Int = 0,
    val baseHeightPx: Int = 0,
)

/** PNG 字节 → Drawable 的 Android 实现缝口（JVM 单测用假实现注入）。 */
interface PngIconRenderer {
    fun render(pngBytes: ByteArray, widthPx: Int, heightPx: Int, tintColor: Int?): Drawable?
}

/** SVG / Vector 文本 → Drawable 的缝口（生产默认 [AndroidSvgRenderer]）。 */
interface SvgRenderer {
    fun render(svgText: String, widthPx: Int, heightPx: Int, tintColor: Int?): Drawable?
}

/** 兜底 SVG 渲染器：SVG 返回 null，调用方保留默认图标（不以空白冒充）。 */
object NoOpSvgRenderer : SvgRenderer {
    override fun render(svgText: String, widthPx: Int, heightPx: Int, tintColor: Int?): Drawable? = null
}

/** 位图字节解码缝口（JVM 单测无 Android 环境，生产用 [AndroidIconBitmapDecoder]）。 */
interface IconBitmapDecoder {
    fun decode(bytes: ByteArray): Bitmap?
}

/** 生产位图解码：BitmapFactory（minSdk 24 全版本可用）。 */
object AndroidIconBitmapDecoder : IconBitmapDecoder {
    override fun decode(bytes: ByteArray): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (!dimensionsWithinBudget(bounds.outWidth, bounds.outHeight)) {
            return@runCatching null
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, 1024)
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }.getOrNull()

    /** Reject invalid or decompression-bomb dimensions before allocating pixels. */
    internal fun dimensionsWithinBudget(width: Int, height: Int): Boolean =
        width in 1..2048 && height in 1..2048 &&
            width.toLong() * height <= 4_194_304L

    /** 降采样倍率（2 的幂）：使长边不超过 [maxSide]。 */
    internal fun sampleSizeFor(width: Int, height: Int, maxSide: Int): Int {
        val longest = maxOf(width, height)
        var sample = 1
        while (longest / sample > maxSide) sample *= 2
        return sample
    }
}

/**
 * 生产 PNG 渲染：解码 → 按目标尺寸缩放 → BitmapDrawable → tint=1 且有色值时着色。
 * 目标尺寸为 0（调用方未给基准尺寸）时用原图尺寸，不缩放。
 */
class AndroidPngIconRenderer(
    private val resources: Resources,
    private val decoder: IconBitmapDecoder = AndroidIconBitmapDecoder,
) : PngIconRenderer {
    override fun render(pngBytes: ByteArray, widthPx: Int, heightPx: Int, tintColor: Int?): Drawable? {
        val bitmap = decoder.decode(pngBytes) ?: return null
        val scaled = if (widthPx > 0 && heightPx > 0 &&
            (bitmap.width != widthPx || bitmap.height != heightPx)
        ) {
            Bitmap.createScaledBitmap(bitmap, widthPx, heightPx, true)
                .also { if (it !== bitmap) bitmap.recycle() }
        } else {
            bitmap
        }
        return BitmapDrawable(resources, scaled).apply {
            if (tintColor != null) setTintList(ColorStateList.valueOf(tintColor))
        }
    }
}

/**
 * 取图结果（四修照来源仓 IconDrawableInfo 移植）：图与
 * 「是否随主题染色」标志同行，判定在解码侧一次算清，
 * 消费侧不再正则重算。每次返回的 drawable 都是
 * clone+mutate 的独立实例，tint/bounds 不串扰。
 */
data class IconDrawableInfo(
    val drawable: Drawable,
    val tintWithTheme: Boolean,
)

/**
 * 图标加载器：值解析 → 分发（PNG / SVG / Vector）→ 内存缓存。
 * 缓存 key = 槽位 + 着色 + 目标尺寸 + 图标值全文；同一图标不重复解码。
 * LRU 上限默认 64 条（图标值全文约数 KB，键内存可忽略；Drawable 本身
 * 随主题切换由 [clearCache] 释放，调用方在切换图标主题时调一次）。
 * 线程安全：加载与缓存读写同步（渲染在主线程、预热可能在后台线程）。
 */
class KeyIconLoader(
    private val codec: Base64Codec = AndroidBase64Codec,
    private val pngRenderer: PngIconRenderer,
    private val svgRenderer: SvgRenderer = NoOpSvgRenderer,
    private val maxCacheEntries: Int = 64,
    /** file: 图标解析（生产由持有 Context 的一方注入）；null = 不支持。 */
    private val fileIconLoader: ((String, Int?) -> IconDrawableInfo?)? = null,
) {
    /** 生产用构造：PNG 走 [AndroidPngIconRenderer]，SVG 走 [AndroidSvgRenderer]。 */
    constructor(
        resources: Resources,
        codec: Base64Codec = AndroidBase64Codec,
        svgRenderer: SvgRenderer = AndroidSvgRenderer(resources),
        maxCacheEntries: Int = 64,
        fileIconLoader: ((String, Int?) -> IconDrawableInfo?)? = null,
    ) : this(
        codec, AndroidPngIconRenderer(resources), svgRenderer,
        maxCacheEntries, fileIconLoader,
    )

    private val cache =
        object : LinkedHashMap<CacheKey, IconDrawableInfo?>(16, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<CacheKey, IconDrawableInfo?>?,
            ): Boolean = size > maxCacheEntries
        }

    /**
     * 加载图标值对应的 Drawable；非法值 / 解码失败返回 null
     * （调用方保留默认图标），不抛异常。
     */
    private data class CacheKey(
        val slot: String,
        val tintColor: Int?,
        val baseWidthPx: Int,
        val baseHeightPx: Int,
        val scale: Float,
        val value: String,
    )

    /**
     * 加载图标值对应的 Drawable；非法值 / 解码失败返回 null
     * （调用方保留默认图标），不抛异常。
     */
    @Synchronized
    fun load(value: String, slot: String, options: KeyIconLoadOptions = KeyIconLoadOptions()): Drawable? =
        loadInfo(value, slot, options)?.drawable

    /**
     * 取图 Info 化（四修）：tint 判定解码侧一次算清随图返回；
     * 单色图不烘焙（消费侧落 tint），多色 SVG 近黑换墨后
     * 光栅化；返回前 clone+mutate，缓存实例不外借。
     */
    @Synchronized
    fun loadInfo(
        value: String,
        slot: String,
        options: KeyIconLoadOptions = KeyIconLoadOptions(),
    ): IconDrawableInfo? {
        val scale = IconScales.scaleForSlot(slot, options.scales)
        // 先查缓存（含失败的负缓存），命中不再解析/base64 解码/正则扫描；
        // 缓存键用基准尺寸+缩放（目标尺寸由其与固有比唯一决定），
        // 固有尺寸解码只在未命中时做。墨色入键（换墨结果随色变）。
        val key = CacheKey(
            slot, options.tintColor,
            options.baseWidthPx, options.baseHeightPx, scale, value,
        )
        if (cache.containsKey(key)) return cache[key]?.cloned()
        val parsed = KeyIconValueParser.parse(value, codec)
        val (targetWidth, targetHeight) = IconScales.aspectSize(
            options.baseWidthPx, options.baseHeightPx, scale,
            KeyIconValueParser.intrinsicSize(parsed),
        )
        val info: IconDrawableInfo? = when (parsed?.kind) {
            IconValueKind.PNG_DATA_URI -> parsed.pngBytes?.let { bytes ->
                pngRenderer.render(bytes, targetWidth, targetHeight, null)
                    ?.let { IconDrawableInfo(it, parsed.tint) }
            }
            IconValueKind.INLINE_SVG -> parsed.svgText?.let { svg ->
                val ink = options.tintColor?.takeIf { !parsed.tint }
                val body = if (ink != null) {
                    KeyIconValueParser.recolorNearBlack(svg, ink)
                } else {
                    svg
                }
                svgRenderer.render(body, targetWidth, targetHeight, null)
                    ?.let { IconDrawableInfo(it, parsed.tint) }
            }
            IconValueKind.ANDROID_VECTOR -> parsed.svgText?.let { xml ->
                svgRenderer.render(xml, targetWidth, targetHeight, null)
                    ?.let { IconDrawableInfo(it, true) }
            }
            IconValueKind.FILE_ICON -> parsed.svgText?.let { fileValue ->
                fileIconLoader?.invoke(fileValue, options.tintColor)
            }
            else -> null
        }
        cache[key] = info
        return info?.cloned()
    }

    /** clone+mutate（来源仓口径）：消费侧改 tint/bounds 不串缓存。 */
    private fun IconDrawableInfo.cloned(): IconDrawableInfo {
        val copy = runCatching {
            (drawable.constantState?.newDrawable() ?: drawable).mutate()
        }.getOrNull() ?: drawable
        return if (copy === drawable) this else IconDrawableInfo(copy, tintWithTheme)
    }

    /** 缓存条数（单测用）。 */
    @Synchronized
    fun cacheSize(): Int = cache.size

    /** 清缓存（切换图标主题时调）。 */
    @Synchronized
    fun clearCache() {
        cache.clear()
    }
}
