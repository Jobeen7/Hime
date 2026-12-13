// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.PictureDrawable
import android.util.Xml
import androidx.vectordrawable.graphics.drawable.VectorDrawableCompat
import com.caverock.androidsvg.SVG
import java.io.StringReader
import kotlin.math.roundToInt

/**
 * B3 SVG 渲染器（外观全接批）：把图标主题里的 SVG／Android Vector
 * 文本转成 Android Drawable，接 [KeyIconLoader] 的 [SvgRenderer] 缝口。
 *
 * 库：com.caverock:androidsvg-aar 1.4（Apache 2.0，纯 SVG→Drawable，
 * 无原生代码；AAR 202,395 字节，classes.jar 222,137 字节，R8 后
 * 仅留实际用到的解析／渲染类）。
 *
 * - 内联 SVG：AndroidSVG 解析 → 按目标尺寸 renderToPicture →
 *   PictureDrawable（矢量，键面缩放不糊）。目标尺寸由调用方
 *   （加载器按 key_icon_scale／space_icon_scale 算过）传入；
 *   未给时默认 24dp（图标主题 SVG 的 width 字段口径不一，
 *   有的只有 viewBox、有的宽 0.6～800 不等，不可直接沿用）。
 * - Android Vector XML（内置图标主题里仅 1 条）：AndroidSVG 不认，
 *   走 VectorDrawableCompat.createFromXml 解析。
 * - 着色：加载器只对带染色标记的 PNG 与全灰阶单色 SVG 传
 *   tintColor；此处以 SRC_IN 颜色滤镜染之（PictureDrawable 的
 *   setTint 不保证生效，滤镜口径与位图染色一致）。
 * - 失败口径：解析失败／尺寸异常／渲染抛错一律返回 null（调用方
 *   回落现有图标），不抛异常。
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
        val svg = runCatching { SVG.getFromString(trimmed) }.getOrNull() ?: return null
        val (targetWidth, targetHeight) =
            targetSizePx(widthPx, heightPx, resources.displayMetrics.density)
        return runCatching {
            // 文档尺寸改到目标边再渲染：SVG 自带 width/height（如 24）
            // 时 renderToPicture 只建目标画布、内容仍按文档尺寸画在
            // 左上，图标极小且偏移；无 width 只有 viewBox 的套才正常。
            // 这是预览/键面/工具栏三处共用的唯一解码口，修此处全通。
            val (docWidth, docHeight) = documentSizeForTarget(targetWidth, targetHeight)
            svg.setDocumentWidth(docWidth.toFloat())
            svg.setDocumentHeight(docHeight.toFloat())
            PictureDrawable(svg.renderToPicture(targetWidth, targetHeight))
                .applyTint(tintColor)
        }.getOrNull()
    }

    private fun Drawable.applyTint(tintColor: Int?): Drawable {
        if (tintColor != null) {
            colorFilter = PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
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
         * 目标像素尺寸（纯函数，可 JVM 单测）：调用方给了正尺寸就用
         * 它；否则按 24dp × 密度取默认边（密度非法时按 1.0 计）。
         */
        /**
         * 渲染前写入 SVG 文档的尺寸（纯函数）：恒等于目标像素边，
         * 覆盖 SVG 自带 width/height，使 viewBox 内容铺满目标画布。
         */
        fun documentSizeForTarget(targetWidth: Int, targetHeight: Int): Pair<Int, Int> =
            targetWidth.coerceAtLeast(1) to targetHeight.coerceAtLeast(1)

        fun targetSizePx(widthPx: Int, heightPx: Int, density: Float): Pair<Int, Int> {
            val safeDensity = if (density > 0f) density else 1.0f
            val fallback = (DEFAULT_SIZE_DP * safeDensity).roundToInt().coerceAtLeast(1)
            val width = if (widthPx > 0) widthPx else fallback
            val height = if (heightPx > 0) heightPx else fallback
            return width to height
        }
    }
}
