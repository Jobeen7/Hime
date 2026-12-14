// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.graphics.drawable.Drawable
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import com.jobeen.hime.base.speech.cloud.Base64Codec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B2 图标加载（外观全接批）：值解析、缩放、着色决策、SVG 分发、缓存。
 * 纯 JVM 单测（无 Robolectric）：Android 位图路径经 [PngIconRenderer] /
 * [SvgRenderer] 假实现注入；生产实现 [AndroidPngIconRenderer] 只做
 * BitmapFactory 解码 + 缩放 + 着色，CI 编译覆盖、未在 JVM 上执行。
 */
class KeyIconLoaderTest {

    /** JVM 可用的 Base64 编解码（生产用 AndroidBase64Codec，口径一致）。 */
    private object JdkBase64Codec : Base64Codec {
        override fun decode(input: String): ByteArray =
            java.util.Base64.getDecoder().decode(input)

        override fun encodeToString(bytes: ByteArray): String =
            java.util.Base64.getEncoder().encodeToString(bytes)
    }

    /** 1x1 透明 PNG（标准 fixture）。 */
    private val onePxPngBase64 =
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII="

    private fun pngUri(tint: Boolean = false): String =
        if (tint) "data:image/png;tint=1;base64,$onePxPngBase64"
        else "data:image/png;base64,$onePxPngBase64"

    /**
     * android.jar 桩里 Drawable.<init> 直接抛 "Stub!"，且本仓 JVM 单测无
     * Robolectric / Mockito；allocateInstance 跳过构造器只建空壳，
     * FakeDrawable 又覆写了全部抽象方法，运行时不触任何桩方法。
     * 仅单测用，生产代码不碰 Unsafe。
     */
    private fun unsafeDrawable(): Drawable {
        val field = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        field.isAccessible = true
        val unsafe = field.get(null) as sun.misc.Unsafe
        return unsafe.allocateInstance(FakeDrawable::class.java) as Drawable
    }

    private class FakeDrawable : Drawable() {
        override fun draw(canvas: Canvas) = Unit
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSPARENT
    }

    private class FakePngRenderer(val drawable: Drawable) : PngIconRenderer {
        var calls = 0
        var lastBytes: ByteArray? = null
        var lastWidth = -1
        var lastHeight = -1
        var lastTint: Int? = -1
        override fun render(
            pngBytes: ByteArray,
            widthPx: Int,
            heightPx: Int,
            tintColor: Int?,
        ): Drawable? {
            calls++
            lastBytes = pngBytes
            lastWidth = widthPx
            lastHeight = heightPx
            lastTint = tintColor
            return drawable
        }
    }

    private class FakeSvgRenderer(val drawable: Drawable) : SvgRenderer {
        var calls = 0
        var lastSvg: String? = null
        override fun render(
            svgText: String,
            widthPx: Int,
            heightPx: Int,
            tintColor: Int?,
        ): Drawable? {
            calls++
            lastSvg = svgText
            return drawable
        }
    }

    private fun loader(
        png: PngIconRenderer = FakePngRenderer(unsafeDrawable()),
        svg: SvgRenderer = FakeSvgRenderer(unsafeDrawable()),
    ) = KeyIconLoader(
        codec = JdkBase64Codec,
        pngRenderer = png,
        svgRenderer = svg,
    )

    private val scales = IconScales(keyIconScale = 0.95f, spaceIconScale = 1.15f)

    // ---- 值解析 ----

    @Test fun pngDataUri_decodesBytes() {
        val parsed = KeyIconValueParser.parse(pngUri(), JdkBase64Codec)
        assertNotNull(parsed)
        assertEquals(IconValueKind.PNG_DATA_URI, parsed!!.kind)
        assertFalse(parsed.tint)
        assertEquals(
            java.util.Base64.getDecoder().decode(onePxPngBase64).toList(),
            parsed.pngBytes!!.toList(),
        )
    }

    @Test fun pngDataUri_tintFlagParsed() {
        assertTrue(KeyIconValueParser.parse(pngUri(tint = true), JdkBase64Codec)!!.tint)
        assertFalse(KeyIconValueParser.parse(pngUri(tint = false), JdkBase64Codec)!!.tint)
    }

    @Test fun pngDataUri_tintTrueAndSpacingVariantsParsed() {
        // 对端口径：data URI 参数按 ; 切分、trim+小写后等于
        // tint=1 或 tint=true 即染色，其余不染。
        assertTrue(KeyIconValueParser.parse(
            "data:image/png;tint=true;base64,$onePxPngBase64", JdkBase64Codec)!!.tint)
        assertTrue(KeyIconValueParser.parse(
            "data:image/png; Tint=1 ;base64,$onePxPngBase64", JdkBase64Codec)!!.tint)
        assertFalse(KeyIconValueParser.parse(
            "data:image/png;tint=0;base64,$onePxPngBase64", JdkBase64Codec)!!.tint)
    }

    @Test fun inlineSvg_monochromeNeedsTintColorfulDoesNot() {
        // 对端口径：SVG 全部 fill/stroke 为灰阶才染色，任一彩色不染。
        val mono = "<svg xmlns=\"http://www.w3.org/2000/svg\"><path fill=\"#333333\" stroke=\"#ffffff\" d=\"M0 0h24v24H0z\"/></svg>"
        assertTrue(KeyIconValueParser.parse(mono, JdkBase64Codec)!!.tint)
        val color = "<svg xmlns=\"http://www.w3.org/2000/svg\"><path fill=\"#ff0000\" d=\"M0 0h24v24H0z\"/></svg>"
        assertFalse(KeyIconValueParser.parse(color, JdkBase64Codec)!!.tint)
        val mixed = "<svg xmlns=\"http://www.w3.org/2000/svg\"><path fill=\"#333333\"/><path fill=\"rgb(0,128,255)\"/></svg>"
        assertFalse(KeyIconValueParser.parse(mixed, JdkBase64Codec)!!.tint)
    }

    @Test fun pngDataUri_badBase64_returnsNull() {
        assertNull(
            KeyIconValueParser.parse("data:image/png;base64,!!!not-base64!!!", JdkBase64Codec),
        )
    }

    @Test fun pngDataUri_missingPayload_returnsNull() {
        assertNull(KeyIconValueParser.parse("data:image/png;base64,", JdkBase64Codec))
    }

    @Test fun inlineSvg_classifiedAndTextPreserved() {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"24\" height=\"24\"><circle cx=\"6\" cy=\"6\" r=\"3\"/></svg>"
        val parsed = KeyIconValueParser.parse(svg, JdkBase64Codec)
        assertEquals(IconValueKind.INLINE_SVG, parsed!!.kind)
        assertEquals(svg, parsed.svgText)
    }

    @Test fun xmlPrefixedSvg_classified() {
        val svg = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\"><path d=\"M0 0h24v24H0z\"/></svg>"
        assertEquals(
            IconValueKind.INLINE_SVG,
            KeyIconValueParser.parse(svg, JdkBase64Codec)!!.kind,
        )
    }

    @Test fun svgPrefixedSvg_classifiedAndPrefixStripped() {
        // M-F4：水彩主题 4 键用 `svg:` 方案前缀 + 内联 SVG；解析器须认
        // 该前缀，去掉后按内联 SVG 走，svgText 收去掉前缀的原文。
        val body = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"24\" height=\"24\"><circle cx=\"6\" cy=\"6\" r=\"3\"/></svg>"
        val parsed = KeyIconValueParser.parse("svg:$body", JdkBase64Codec)
        assertEquals(IconValueKind.INLINE_SVG, parsed!!.kind)
        assertEquals(body, parsed.svgText)
        // 前缀后非 SVG 仍是不支持，不冒充。
        assertEquals(
            IconValueKind.UNSUPPORTED,
            KeyIconValueParser.parse("svg:not-an-svg", JdkBase64Codec)!!.kind,
        )
    }

    @Test fun androidVector_classified() {
        val vector = "<vector xmlns:android=\"http://schemas.android.com/apk/res/android\" android:width=\"24dp\" android:height=\"24dp\" android:viewportWidth=\"24\" android:viewportHeight=\"24\"><path android:fillColor=\"#000000\" android:pathData=\"M0,0h24v24H0z\"/></vector>"
        val parsed = KeyIconValueParser.parse(vector, JdkBase64Codec)
        assertEquals(IconValueKind.ANDROID_VECTOR, parsed!!.kind)
        assertEquals(vector, parsed.svgText)
    }

    @Test fun blankValue_returnsNull() {
        assertNull(KeyIconValueParser.parse("   ", JdkBase64Codec))
        assertNull(KeyIconValueParser.parse("", JdkBase64Codec))
    }

    @Test fun unknownValue_unsupported() {
        val parsed = KeyIconValueParser.parse("not-an-icon", JdkBase64Codec)
        assertEquals(IconValueKind.UNSUPPORTED, parsed!!.kind)
    }

    // ---- 缩放 ----

    @Test fun spaceSlot_usesSpaceScale() {
        assertEquals(1.15f, IconScales.scaleForSlot("keys.space", scales))
    }

    @Test fun otherKeySlot_usesKeyScale() {
        assertEquals(0.95f, IconScales.scaleForSlot("keys.backspace", scales))
        assertEquals(0.95f, IconScales.scaleForSlot("keys.return.default", scales))
    }

    @Test fun scale_missingDefaultsToOne() {
        assertEquals(1.0f, IconScales.scaleForSlot("keys.space", IconScales()))
    }

    @Test fun scale_clampedToSaneRange() {
        // 双 clamp：主题夹 [0.6,1.8]，用户缺省 100%。
        assertEquals(1.8f, IconScales.scaleForSlot("keys.space", IconScales(spaceIconScale = 5.0f)))
        assertEquals(0.6f, IconScales.scaleForSlot("keys.space", IconScales(spaceIconScale = 0.01f)))
        assertEquals(1.0f, IconScales.scaleForSlot("keys.space", IconScales(spaceIconScale = 0.0f)))
        assertEquals(1.0f, IconScales.scaleForSlot("keys.space", IconScales(spaceIconScale = Float.NaN)))
    }

    @Test fun scaledSize_roundsToInt() {
        assertEquals(95 to 76, IconScales.scaledSize(100, 80, 0.95f))
        assertEquals(115 to 92, IconScales.scaledSize(100, 80, 1.15f))
        assertEquals(0 to 0, IconScales.scaledSize(0, 0, 0.95f))
    }

    // ---- 加载：PNG ----

    @Test fun pngLoad_callsRendererWithDecodedBytesAndScaledSize() {
        val png = FakePngRenderer(unsafeDrawable())
        val drawable = loader(png = png).load(
            pngUri(),
            "keys.backspace",
            KeyIconLoadOptions(scales = scales, baseWidthPx = 100, baseHeightPx = 80),
        )
        assertEquals(png.drawable, drawable)
        assertEquals(1, png.calls)
        assertEquals(
            java.util.Base64.getDecoder().decode(onePxPngBase64).toList(),
            png.lastBytes!!.toList(),
        )
        assertEquals(95, png.lastWidth)
        assertEquals(76, png.lastHeight)
        assertNull(png.lastTint)
    }

    @Test fun pngLoad_tintPassedOnlyWhenFlagAndColor() {
        val png = FakePngRenderer(unsafeDrawable())
        val l = loader(png = png)
        // tint=1 + 有色值 → 传色值
        l.load(pngUri(tint = true), "keys.backspace", KeyIconLoadOptions(tintColor = 0xFF112233.toInt()))
        assertEquals(0xFF112233.toInt(), png.lastTint)
        // tint=1 + 无色值 → 不着色
        l.clearCache()
        l.load(pngUri(tint = true), "keys.backspace", KeyIconLoadOptions(tintColor = null))
        assertNull(png.lastTint)
        // 无 tint 标记 + 有色值 → 不着色
        l.clearCache()
        l.load(pngUri(tint = false), "keys.backspace", KeyIconLoadOptions(tintColor = 0xFF112233.toInt()))
        assertNull(png.lastTint)
    }

    @Test fun pngLoad_spaceSlotUsesSpaceScale() {
        val png = FakePngRenderer(unsafeDrawable())
        loader(png = png).load(
            pngUri(),
            "keys.space",
            KeyIconLoadOptions(scales = scales, baseWidthPx = 100, baseHeightPx = 80),
        )
        assertEquals(115, png.lastWidth)
        assertEquals(92, png.lastHeight)
    }

    @Test fun pngLoad_badBase64_returnsNullWithoutRendererCall() {
        val png = FakePngRenderer(unsafeDrawable())
        assertNull(loader(png = png).load("data:image/png;base64,!!!", "keys.backspace", KeyIconLoadOptions()))
        assertEquals(0, png.calls)
    }

    // ---- 加载：SVG ----

    @Test fun svgLoad_delegatesToSvgRenderer() {
        val svg = FakeSvgRenderer(unsafeDrawable())
        val text = "<svg xmlns=\"http://www.w3.org/2000/svg\"><circle cx=\"6\" cy=\"6\" r=\"3\"/></svg>"
        val drawable = loader(svg = svg).load(
            text,
            "keys.numpad",
            KeyIconLoadOptions(scales = scales, baseWidthPx = 100, baseHeightPx = 80),
        )
        assertEquals(svg.drawable, drawable)
        assertEquals(1, svg.calls)
        assertEquals(text, svg.lastSvg)
    }

    @Test fun svgLoad_noOpRendererReturnsNull() {
        val l = KeyIconLoader(
            codec = JdkBase64Codec,
            pngRenderer = FakePngRenderer(unsafeDrawable()),
            svgRenderer = NoOpSvgRenderer,
        )
        assertNull(
            l.load(
                "<svg xmlns=\"http://www.w3.org/2000/svg\"><circle cx=\"6\" cy=\"6\" r=\"3\"/></svg>",
                "keys.numpad",
                KeyIconLoadOptions(),
            ),
        )
    }

    // ---- 加载：缓存与杂项 ----

    @Test fun cache_secondLoadHitsCache() {
        val png = FakePngRenderer(unsafeDrawable())
        val l = loader(png = png)
        val opts = KeyIconLoadOptions(scales = scales, baseWidthPx = 100, baseHeightPx = 80)
        val first = l.load(pngUri(), "keys.backspace", opts)
        val second = l.load(pngUri(), "keys.backspace", opts)
        assertEquals(first, second)
        assertEquals(1, png.calls)
        assertEquals(1, l.cacheSize())
    }

    @Test fun cache_differentTint_misses() {
        val png = FakePngRenderer(unsafeDrawable())
        val l = loader(png = png)
        l.load(pngUri(tint = true), "keys.backspace", KeyIconLoadOptions(tintColor = 0xFF000000.toInt()))
        l.load(pngUri(tint = true), "keys.backspace", KeyIconLoadOptions(tintColor = 0xFFFFFFFF.toInt()))
        assertEquals(2, png.calls)
    }

    @Test fun cache_clearCache_evicts() {
        val png = FakePngRenderer(unsafeDrawable())
        val l = loader(png = png)
        l.load(pngUri(), "keys.backspace", KeyIconLoadOptions())
        l.clearCache()
        assertEquals(0, l.cacheSize())
        l.load(pngUri(), "keys.backspace", KeyIconLoadOptions())
        assertEquals(2, png.calls)
    }

    @Test fun unsupportedValue_returnsNullWithoutRendererCall() {
        val png = FakePngRenderer(unsafeDrawable())
        val svg = FakeSvgRenderer(unsafeDrawable())
        assertNull(loader(png = png, svg = svg).load("not-an-icon", "keys.backspace", KeyIconLoadOptions()))
        assertEquals(0, png.calls)
        assertEquals(0, svg.calls)
    }

    @Test fun blankValue_loadReturnsNull() {
        assertNull(loader().load("  ", "keys.backspace", KeyIconLoadOptions()))
    }
}
