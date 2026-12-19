// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Xml
import androidx.vectordrawable.graphics.drawable.VectorDrawableCompat
import com.caverock.androidsvg.SVG
import java.io.StringReader
import kotlin.math.roundToInt

/**
 * SVG 渲染器：把图标主题里的 SVG／Android Vector 文本转成
 * Android Drawable，接 [KeyIconLoader] 的 [SvgRenderer] 缝口。
 *
 * 库：com.caverock:androidsvg-aar 1.4（Apache 2.0，纯 SVG→Drawable，
 * 无原生代码）。
 *
 * - 内联 SVG（四修照来源仓移植）：先规范化（去 BOM/XML 声明/
 *   前导注释、去开标签 width/height、补 xlink 命名空间），
 *   规范化稿解析失败退原文；按目标尺寸光栅化为 BitmapDrawable
 *   ——PictureDrawable 不吃消费侧 setTint（四修定案：单色 SVG
 *   槽全黑、PNG 槽正常），位图 setTint/imageTintList 必然生效。
 *   目标尺寸由调用方（加载器按缩放算过）传入；未给时默认 24dp。
 * - Android Vector XML：AndroidSVG 不认，走 VectorDrawableCompat
 *   解析（矢量图 setTint 生效，不光栅化）。
 * - 着色：加载器不再烘焙 tint（tintColor 恒 null 传入），
 *   单色判定随 [IconDrawableInfo] 交消费侧落 tint；此处保留
 *   参数只为缝口兼容，收到非空仍以 SRC_IN 滤镜染之。
 * - 失败口径：解析失败／尺寸异常／渲染抛错一律返回 null
 *   （调用方回落现有图标），不抛异常。
 */
class AndroidSvgRenderer(
    private val resources: Resources,
) : SvgRenderer {

    override fun render(
        svgText: String,
        widthPx: Int,
        heightPx: Int,
        tintColor: Int?,
    ): Drawable? {
        val trimmed = svgText.trim()
        if (trimmed.isEmpty()) return null
        if (isVectorXml(trimmed)) {
            return renderVector(trimmed)?.applyTint(tintColor)
        }
        val svg = parseSvg(trimmed) ?: return null
        val (targetWidth, targetHeight) =
            targetSizePx(widthPx, heightPx, resources.displayMetrics.density)
        return runCatching {
            val bitmap = Bitmap.createBitmap(
                targetWidth, targetHeight, Bitmap.Config.ARGB_8888,
            )
            val canvas = Canvas(bitmap)
            // AndroidSVG 绘制时回填文档 bounds/渐变引用；同一文档
            // 并发光栅化（预览与键盘）须同步（来源仓同口径）。
            synchronized(svg) {
                svg.renderToCanvas(
                    canvas,
                    RectF(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat()),
                )
            }
            BitmapDrawable(resources, bitmap).applyTint(tintColor)
        }.getOrNull()
    }

    /** 规范化稿先行、原文兜底（来源仓 svgCandidates 同序）。 */
    private fun parseSvg(raw: String): SVG? {
        for (candidate in listOf(normalizeSvgContent(raw), raw.trim()).distinct()) {
            val document = runCatching { SVG.getFromString(candidate) }.getOrNull()
            if (document != null &&
                runCatching { document.documentAspectRatio }.isSuccess
            ) {
                return document
            }
        }
        return null
    }

    private fun Drawable.applyTint(tintColor: Int?): Drawable {
        if (tintColor != null) {
            colorFilter = android.graphics.PorterDuffColorFilter(
                tintColor, android.graphics.PorterDuff.Mode.SRC_IN,
            )
        }
        return this
    }

    private fun renderVector(xml: String): Drawable? = runCatching {
        val parser = Xml.newPullParser().apply { setInput(StringReader(xml)) }
        VectorDrawableCompat.createFromXml(resources, parser)
    }.getOrNull()

    companion object {
        /** 未给目标尺寸时的默认边（dp，与图标主题 SVG 的 24×24 主流一致）。 */
        const val DEFAULT_SIZE_DP = 24

        /** 是否 Android Vector XML（`<vector`，可带 `<?xml …?>` 前缀）。 */
        fun isVectorXml(trimmed: String): Boolean =
            trimmed.startsWith("<vector") ||
                (trimmed.startsWith("<?xml") && "<vector" in trimmed)

        /**
         * SVG 规范化（纯函数，四修照来源仓 normalizeSvgContent
         * 移植）：去 BOM、XML 声明、前导注释与开标签前的杂质，
         * 去开标签 width/height（尺寸由目标画布定，SVG 自带
         * width 会让内容缩在左上），用到 xlink 未声明时补命名空间。
         */
        fun normalizeSvgContent(raw: String): String {
            val withoutBom = raw.removePrefix("\uFEFF")
            val withoutXmlDecl = withoutBom.replaceFirst(
                Regex("""^\s*<\?xml[^>]*\?>\s*"""), "",
            )
            val withoutLeadingComments = withoutXmlDecl.replaceFirst(
                Regex("""^(\s*<!--.*?-->\s*)+""", RegexOption.DOT_MATCHES_ALL),
                "",
            )
            val svgStart = Regex("""<svg\b""", RegexOption.IGNORE_CASE)
                .find(withoutLeadingComments)?.range?.first
            val content = if (svgStart != null) {
                withoutLeadingComments.substring(svgStart)
            } else {
                withoutLeadingComments
            }
            val openingTag = Regex("""<svg\b[^>]*>""", RegexOption.IGNORE_CASE)
                .find(content)?.value ?: return content
            val normalizedOpening = openingTag
                .replace(Regex("""\swidth\s*=\s*"[^"]*"""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\sheight\s*=\s*"[^"]*"""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\swidth\s*=\s*'[^']*'""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\sheight\s*=\s*'[^']*'""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\swidth\s*=\s*[^\s>]+""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\sheight\s*=\s*[^\s>]+""", RegexOption.IGNORE_CASE), "")
            var normalized = content.replaceFirst(openingTag, normalizedOpening)
            if (normalized.contains("xlink:") && !normalized.contains("xmlns:xlink")) {
                normalized = normalized.replaceFirst(
                    Regex("""<svg\b([^>]*)>""", RegexOption.IGNORE_CASE),
                    """<svg$1 xmlns:xlink="http://www.w3.org/1999/xlink">""",
                )
            }
            return normalized
        }

        /**
         * 目标像素尺寸（纯函数，可 JVM 单测）：调用方给了正尺寸就用
         * 它；否则按 24dp × 密度取默认边（密度非法时按 1.0 计）。
         */
        fun targetSizePx(widthPx: Int, heightPx: Int, density: Float): Pair<Int, Int> {
            val safeDensity = if (density > 0f) density else 1.0f
            val fallback = (DEFAULT_SIZE_DP * safeDensity).roundToInt().coerceAtLeast(1)
            val width = if (widthPx > 0) widthPx else fallback
            val height = if (heightPx > 0) heightPx else fallback
            return width to height
        }
    }
}
