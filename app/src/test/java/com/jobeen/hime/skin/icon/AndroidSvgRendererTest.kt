// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B3 SVG 渲染器（外观全接批）：[AndroidSvgRenderer] 的纯 JVM 单测。
 *
 * 边界：渲染器本身需 Resources（密度）与 Android 运行时，JVM 上
 * 无法构造；本文件只覆盖不依赖运行时的纯函数（值分类、目标尺寸）。
 * SVG 解码成 Drawable 的真实路径由编译 + 批量 XML 结构核查
 * （13 套主题 785 条 SVG 零解析失败，见 B3 报告）覆盖，键面
 * 真实绘制未真机；render() 永不抛、失败返 null 的契约由调用方
 * [KeyIconLoader] 的回落用例兜底（B2 测试已覆盖）。
 */
class AndroidSvgRendererTest {

    // 13 套图标主题里的真实退格 SVG（路径 + 描边，24×24 viewBox）。
    private val realBackspaceSvg =
        "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"24\" height=\"24\" viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#000000\" stroke-width=\"2.05\" stroke-linecap=\"round\" stroke-linejoin=\"round\"><path d=\"M9 5h10.5a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H9l-6-7Z\"/><path d=\"M12 9.5l5 5M17 9.5l-5 5\"/></svg>"

    private val androidVector =
        "<vector xmlns:android=\"http://schemas.android.com/apk/res/android\" android:width=\"24dp\" android:height=\"24dp\" android:viewportWidth=\"24\" android:viewportHeight=\"24\"><path android:fillColor=\"#000000\" android:pathData=\"M0,0h24v24H0z\"/></vector>"

    @Test
    fun isVectorXml_trueForVectorOnly() {
        assertTrue(AndroidSvgRenderer.isVectorXml(androidVector.trim()))
        assertTrue(
            AndroidSvgRenderer.isVectorXml(
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n$androidVector".trim(),
            ),
        )
        assertFalse(AndroidSvgRenderer.isVectorXml(realBackspaceSvg.trim()))
        assertFalse(AndroidSvgRenderer.isVectorXml("not-an-icon"))
        assertFalse(AndroidSvgRenderer.isVectorXml("   "))
    }

    @Test
    fun defaultSizeDp_is24() {
        assertEquals(24, AndroidSvgRenderer.DEFAULT_SIZE_DP)
    }

    @Test
    fun targetSizePx_givenSizeWinsOtherwiseDefault24dp() {
        assertEquals(72 to 72, AndroidSvgRenderer.targetSizePx(72, 72, 3.0f))
        assertEquals(72 to 72, AndroidSvgRenderer.targetSizePx(0, 0, 3.0f))
        assertEquals(48 to 48, AndroidSvgRenderer.targetSizePx(-1, -1, 2.0f))
        assertEquals(24 to 24, AndroidSvgRenderer.targetSizePx(0, 0, 1.0f))
        assertEquals(24 to 24, AndroidSvgRenderer.targetSizePx(0, 0, 0.0f))
    }

    @Test
    fun normalizeSvgContent_stripsDeclaredSizeAndPrefixes() {
        // 四修光栅化：开标签 width/height 去掉，内容按目标画布
        // 铺满（旧 PictureDrawable 路靠改文档尺寸，同效）；
        // BOM/XML 声明/前导注释一并去掉，xlink 未声明时补。
        val normalized = AndroidSvgRenderer.normalizeSvgContent(
            "\uFEFF<?xml version=\"1.0\"?>\n<!-- c -->" +
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"24\" " +
                "height='24' viewBox=\"0 0 24 24\">" +
                "<use xlink:href=\"#a\"/></svg>",
        )
        assertFalse(normalized.contains("width="))
        assertFalse(normalized.contains("height="))
        assertFalse(normalized.contains("<?xml"))
        assertFalse(normalized.contains("<!--"))
        assertTrue(normalized.contains("xmlns:xlink"))
        assertTrue(normalized.startsWith("<svg"))
    }
}
