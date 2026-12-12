// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 键盘内截图（E02）纯逻辑：授权判定、裁剪框运算、文件名。 */
class KbScreenshotTest {

    @Test
    fun authStatus_apiBelow30_isUnsupported() {
        assertEquals(
            KbScreenshot.AuthStatus.UNSUPPORTED_API,
            KbScreenshot.authStatus(29, true),
        )
        assertEquals(
            KbScreenshot.AuthStatus.UNSUPPORTED_API,
            KbScreenshot.authStatus(24, false),
        )
    }

    @Test
    fun authStatus_api30_serviceOff_isNotAuthorized() {
        assertEquals(
            KbScreenshot.AuthStatus.NOT_AUTHORIZED,
            KbScreenshot.authStatus(30, false),
        )
        assertEquals(
            KbScreenshot.AuthStatus.NOT_AUTHORIZED,
            KbScreenshot.authStatus(34, false),
        )
    }

    @Test
    fun authStatus_api30_serviceOn_isAuthorized() {
        assertEquals(
            KbScreenshot.AuthStatus.AUTHORIZED,
            KbScreenshot.authStatus(30, true),
        )
    }

    @Test
    fun fileName_hasPrefixAndPngSuffix() {
        val name = KbScreenshot.fileName(1_765_000_000_000L)
        assertTrue(name.startsWith("hime_screenshot_"))
        assertTrue(name.endsWith(".png"))
        // yyyyMMdd_HHmmss：14 位数字段。
        val stamp = name.removePrefix("hime_screenshot_").removeSuffix(".png")
        assertEquals(15, stamp.length)
        assertTrue(stamp[8] == '_')
        assertTrue(stamp.filter { it != '_' }.all { it.isDigit() })
    }

    @Test
    fun fullCrop_isValidAndCoversWholeImage() {
        val rect = KbScreenshot.fullCrop()
        assertTrue(rect.isValid())
        val px = rect.toPixels(1080, 2400)
        assertEquals(KbScreenshot.IntRect(0, 0, 1080, 2400), px)
    }

    @Test
    fun crop_toPixels_clampsOutOfBounds() {
        val px = KbScreenshot.CropRect(-0.1f, -0.2f, 1.2f, 1.1f).toPixels(100, 200)
        assertEquals(KbScreenshot.IntRect(0, 0, 100, 200), px)
    }

    @Test
    fun crop_toPixels_atLeastOnePixel() {
        val px = KbScreenshot.CropRect(0.999f, 0.999f, 1f, 1f).toPixels(100, 200)
        assertTrue(px.width >= 1 && px.height >= 1)
        assertTrue(px.x + px.width <= 100 && px.y + px.height <= 200)
    }

    @Test
    fun crop_moveBy_staysInside() {
        val rect = KbScreenshot.CropRect(0.1f, 0.1f, 0.5f, 0.5f)
        val moved = rect.moveBy(0.9f, 0.9f)
        assertEquals(0.6f, moved.left, 0.001f)
        assertEquals(0.6f, moved.top, 0.001f)
        assertEquals(0.4f, moved.width(), 0.001f)
        val back = moved.moveBy(-0.9f, -0.9f)
        assertEquals(0f, back.left, 0.001f)
        assertEquals(0f, back.top, 0.001f)
    }

    @Test
    fun crop_resize_keepsMinimumEdge() {
        // 右边向左收到不足最小边：钳在最小边，不反穿。
        val rect = KbScreenshot.CropRect(0.1f, 0.1f, 0.5f, 0.5f)
        val resized = rect.resize(KbScreenshot.CropEdge.RIGHT, -0.9f, 0f)
        assertTrue(resized.isValid())
        assertEquals(KbScreenshot.MIN_CROP_FRACTION, resized.width(), 0.001f)
        assertEquals(0.1f, resized.left, 0.001f)
    }

    @Test
    fun crop_resizeMove_isSameAsMoveBy() {
        val rect = KbScreenshot.CropRect(0.2f, 0.2f, 0.6f, 0.6f)
        assertEquals(
            rect.moveBy(0.1f, -0.05f),
            rect.resize(KbScreenshot.CropEdge.MOVE, 0.1f, -0.05f),
        )
    }

    @Test
    fun edgeAt_cornersWinOverEdges() {
        val rect = KbScreenshot.CropRect(0.2f, 0.2f, 0.8f, 0.8f)
        assertEquals(KbScreenshot.CropEdge.TOP_LEFT, KbScreenshot.edgeAt(rect, 0.2f, 0.2f))
        assertEquals(KbScreenshot.CropEdge.BOTTOM_RIGHT, KbScreenshot.edgeAt(rect, 0.8f, 0.8f))
        assertEquals(KbScreenshot.CropEdge.LEFT, KbScreenshot.edgeAt(rect, 0.2f, 0.5f))
        assertEquals(KbScreenshot.CropEdge.TOP, KbScreenshot.edgeAt(rect, 0.5f, 0.2f))
        assertEquals(KbScreenshot.CropEdge.MOVE, KbScreenshot.edgeAt(rect, 0.5f, 0.5f))
        assertNull(KbScreenshot.edgeAt(rect, 0.05f, 0.05f))
        assertNull(KbScreenshot.edgeAt(rect, 0.95f, 0.5f))
    }

    @Test
    fun registry_kbScreenshot_isPreviewFloating() {
        // 断言 67：E02 登记 kb_screenshot（FLOATING／PREVIEW，未真机验证，
        // 常驻浮球未接、识字未做，见 FeatureRegistry 注释）。总数 67：
        // E02 支基线时 53，组内 E07（neural_rerank）+ E03（poetry_prompts）
        // 各加 1，拼组后为 65，C07 加 contacts_permission 后为 66，
        // §3.2-4 加 scheme_tools 后为 67；2026-12-12 方案工具整删后为 66
        // （与 FuzzyConvertStopbloodTest 一致；S22 删 addon_api 后 67→66）。
        val entry = FeatureRegistry.entries.single { it.id == "kb_screenshot" }
        assertEquals(FeatureRegistry.Category.FLOATING, entry.category)
        assertEquals(FeatureRegistry.Status.PREVIEW, entry.status)
        assertEquals(61, FeatureRegistry.entries.size)
    }

    @Test
    fun gate_kbScreenshot_exists() {
        assertTrue(
            MergeFeatureGate.Feature.entries.contains(
                MergeFeatureGate.Feature.KB_SCREENSHOT,
            ),
        )
        assertFalse(MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.KB_SCREENSHOT))
    }
}
