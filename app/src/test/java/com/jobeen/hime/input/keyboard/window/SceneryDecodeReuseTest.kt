// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P-07 守门（性能组）：风景大图按显示尺寸解码，变换位图复用。
 * 证据复核结论：两点均已在基底实现，本项不改代码。
 * ① 按显示尺寸解码——`applyWindowBackground` 请求带真实宽高
 * （`reqW = width`、`reqH = height`），`sampleSizeFor` 按请求尺寸算采样；
 * 1448×1086 风景图在 1080 宽屏上足额解出是显示所需，不是浪费。
 * ② 变换位图复用——`transformedBackgroundBitmap` 按效果键
 * （`effectCacheKey`：资产 + 半径 + 亮度）缓存，键命中即复用，键变化时
 * 旧图回收后重算；无效果时直接挂原图。
 * 残留：非玻璃 + 有效果主题下，源图（`windowBackgroundBitmap`）与变换图
 * （`windowBackgroundTransformedBitmap`）两份全尺寸位图同时持有。唯一能
 * 去掉变换图的路子是非玻璃路也走玻璃层 RenderEffect（与玻璃路同口径），
 * 但玻璃层是 CENTER_CROP，旧非玻璃路是 BitmapDrawable 拉伸铺满——改路
 * 等于改背景几何（拉伸→裁剪），是可见行为变化，须真机视觉验收，不在本
 * 性能批内静默改；RenderEffect 路子记为后续项（见最终报告）。
 */
class SceneryDecodeReuseTest {

    @Test fun requestUsesDisplaySizeAndTransformIsCached() {
        val source = mainSource("input/keyboard/window/KeyboardWindowView.kt")
        // ① 请求带真实宽高。
        assertTrue(source.contains("val reqW = width"))
        assertTrue(source.contains("val reqH = height"))
        assertTrue(source.contains("SkinImageStore.request(context, assetId, reqW, reqH)"))
        // ② 变换位图按效果键缓存复用。
        assertTrue(source.contains("windowBackgroundEffectKey == key"))
        assertTrue(source.contains("windowBackgroundTransformedBitmap = transformed"))
        assertTrue(source.contains("effectCacheKey(windowBackgroundAsset, blurRadiusPx, brightness)"))
    }

    private fun mainSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/$relative")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found: $relative")
    }
}
