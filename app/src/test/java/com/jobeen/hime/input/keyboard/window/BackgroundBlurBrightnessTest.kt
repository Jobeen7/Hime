// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C1+C2 背景模糊半径 + 背景亮度：纯函数单测（JVM 可跑，不碰 Bitmap）。
 *
 * 口径（勘查结论，见报告）：
 * - 16 套内置包均无模糊/亮度键；字段是 Hime 自家格式新增可选字段，
 *   不照搬任何外部键名——外部模型用 `blurRadius`（0–25）与
 *   `brightness`（0–100，默认 70 即加深 30%），Hime 取同一数值
 *   范围、改乘子语义：`backgroundBlurRadius` dp（0–25，0 = 不模糊）、
 *   `backgroundBrightness` 乘子（0–2，1.0 = 不变），缺失即现行值，
 *   旧包外观逐字节不变。
 * - 位图变换只在主题刷新时做（走已有缓存位图路径），不进 onMeasure
 *   热路径；Bitmap 本身 JVM 单测跑不起来（仓内禁 Robolectric），
 *   渲染接线另由源码护栏测试锁定（见本文件末尾两项）。
 */
class BackgroundBlurBrightnessTest {

    @Test fun blurRadiusNormalized() {
        assertEquals(0f, BackgroundImageEffect.normalizeBlurRadiusDp(Float.NaN), 0f)
        assertEquals(0f, BackgroundImageEffect.normalizeBlurRadiusDp(-5f), 0f)
        assertEquals(0f, BackgroundImageEffect.normalizeBlurRadiusDp(0f), 0f)
        assertEquals(10f, BackgroundImageEffect.normalizeBlurRadiusDp(10f), 0f)
        assertEquals(25f, BackgroundImageEffect.normalizeBlurRadiusDp(30f), 0f)
        assertEquals(25f, BackgroundImageEffect.normalizeBlurRadiusDp(Float.POSITIVE_INFINITY), 0f)
    }

    @Test fun brightnessNormalized() {
        assertEquals(1f, BackgroundImageEffect.normalizeBrightness(Float.NaN), 0f)
        assertEquals(0f, BackgroundImageEffect.normalizeBrightness(-1f), 0f)
        assertEquals(0f, BackgroundImageEffect.normalizeBrightness(0f), 0f)
        assertEquals(0.7f, BackgroundImageEffect.normalizeBrightness(0.7f), 0f)
        assertEquals(1f, BackgroundImageEffect.normalizeBrightness(1f), 0f)
        assertEquals(2f, BackgroundImageEffect.normalizeBrightness(3f), 0f)
        assertEquals(2f, BackgroundImageEffect.normalizeBrightness(Float.POSITIVE_INFINITY), 0f)
    }

    @Test fun needsTransformOnlyWhenEffectSet() {
        assertFalse(BackgroundImageEffect.needsTransform(0f, 1f))
        assertTrue(BackgroundImageEffect.needsTransform(10f, 1f))
        assertTrue(BackgroundImageEffect.needsTransform(0f, 0.7f))
        assertTrue(BackgroundImageEffect.needsTransform(10f, 0.7f))
        // 非法值先归一化再判定：负半径 / NaN 亮度都不触发变换。
        assertFalse(BackgroundImageEffect.needsTransform(-5f, Float.NaN))
    }

    @Test fun shouldApplyBlurNeedsImageAndRadius() {
        assertTrue(BackgroundImageEffect.shouldApplyBlur(hasImage = true, blurRadiusDp = 10f))
        assertFalse(BackgroundImageEffect.shouldApplyBlur(hasImage = false, blurRadiusDp = 10f))
        assertFalse(BackgroundImageEffect.shouldApplyBlur(hasImage = true, blurRadiusDp = 0f))
        assertFalse(BackgroundImageEffect.shouldApplyBlur(hasImage = true, blurRadiusDp = -5f))
    }

    @Test fun blurRadiusPxScalesWithDensity() {
        assertEquals(25f, BackgroundImageEffect.blurRadiusPx(10f, 2.5f), 0f)
        assertEquals(0f, BackgroundImageEffect.blurRadiusPx(0f, 2.5f), 0f)
        assertEquals(25f, BackgroundImageEffect.blurRadiusPx(30f, 1f), 0f)
    }

    @Test fun brightnessMatrixScalesRgbKeepsAlpha() {
        val m = BackgroundImageEffect.brightnessColorMatrix(0.5f)
        assertEquals(20, m.size)
        // 对角线：R/G/B 缩 0.5，A 保持 1；偏移全 0。
        assertEquals(0.5f, m[0], 0f)
        assertEquals(0.5f, m[6], 0f)
        assertEquals(0.5f, m[12], 0f)
        assertEquals(1f, m[18], 0f)
        assertEquals(0f, m[4], 0f)
        assertEquals(0f, m[9], 0f)
        assertEquals(0f, m[14], 0f)
        assertEquals(0f, m[19], 0f)
        // 其余位全 0。
        for (i in m.indices) {
            if (i !in setOf(0, 6, 12, 18)) assertEquals(0f, m[i], 0f)
        }
        // 亮度 1 = 单位矩阵（不变）。
        val identity = BackgroundImageEffect.brightnessColorMatrix(1f)
        assertEquals(1f, identity[0], 0f)
        assertEquals(1f, identity[6], 0f)
        assertEquals(1f, identity[12], 0f)
        assertEquals(1f, identity[18], 0f)
    }

    @Test fun effectCacheKeyDistinguishesEffects() {
        val a = BackgroundImageEffect.effectCacheKey("asset:x", 10f, 1f)
        val b = BackgroundImageEffect.effectCacheKey("asset:x", 10f, 1f)
        val c = BackgroundImageEffect.effectCacheKey("asset:x", 5f, 1f)
        val d = BackgroundImageEffect.effectCacheKey("asset:x", 10f, 0.7f)
        val e = BackgroundImageEffect.effectCacheKey("asset:y", 10f, 1f)
        assertEquals(a, b)
        assertTrue(a != c)
        assertTrue(a != d)
        assertTrue(a != e)
    }

    // ---- 渲染接线护栏（Bitmap JVM 单测跑不起来，按仓内既有口径
    // KawaiiPanelBackgroundRecycleTest 扫源码锁定约定）----

    private fun windowViewSource(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, "app/src/main/java/com/jobeen/hime/input/keyboard/window/KeyboardWindowView.kt")
            if (f.isFile) return f.readText()
            dir = dir.parentFile
        }
        throw AssertionError("找不到 KeyboardWindowView.kt")
    }

    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        if (start < 0) return ""
        // 下一个同级 private fun / fun 起点之前即本函数体。
        val next = source.indexOf("\n    private fun ", start + signature.length)
            .takeIf { it >= 0 } ?: source.indexOf("\n    fun ", start + signature.length)
            .takeIf { it >= 0 } ?: source.length
        return source.substring(start, next)
    }

    @Test fun applyBackgroundBitmapWiresBlurAndBrightness() {
        val body = functionBody(windowViewSource(), "private fun applyBackgroundBitmap(")
        assertTrue("applyBackgroundBitmap missing", body.isNotEmpty())
        // 两路都接效果量：玻璃层走 RenderEffect 半径 + 亮度滤镜，
        // 非玻璃路走主题刷新时一次位图变换，不直接挂原图。
        assertTrue("glass path must forward blur radius", body.contains("showGlassLayer("))
        assertTrue("non-glass path must use transformed bitmap", body.contains("transformedBackgroundBitmap("))
        assertTrue("no-effect path must fall back to raw bitmap", body.contains("clearTransformedBackground()"))
    }

    @Test fun showGlassLayerAppliesThemeBlurAndBrightness() {
        val body = functionBody(windowViewSource(), "private fun showGlassLayer(")
        assertTrue("showGlassLayer missing", body.isNotEmpty())
        // 主题半径 > 0 时取代写死的玻璃半径，= 0 时保留原有玻璃语义；
        // 亮度走 ImageView 色滤镜，= 1 时清除滤镜。
        assertTrue("theme blur radius must reach RenderEffect", body.contains("blurRadiusPx"))
        assertTrue("brightness must reach a color filter", body.contains("ColorMatrixColorFilter"))
        assertTrue("brightness 1 must clear the filter", body.contains("clearColorFilter()"))
    }

    @Test fun transformedBitmapRecycledOnEffectChange() {
        val body = functionBody(windowViewSource(), "private fun transformedBackgroundBitmap(")
        assertTrue("transformedBackgroundBitmap missing", body.isNotEmpty())
        // 效果键变化时旧变换位图必须回收（无主位图不泄漏），回收前查 isRecycled。
        assertTrue("stale transformed bitmap must be recycled", body.contains("clearTransformedBackground()"))
        val clear = functionBody(windowViewSource(), "private fun clearTransformedBackground(")
        assertTrue("clearTransformedBackground missing", clear.isNotEmpty())
        assertTrue("recycle must be guarded by isRecycled", clear.contains("isRecycled"))
        assertTrue("recycle must happen", clear.contains(".recycle()"))
    }
}
