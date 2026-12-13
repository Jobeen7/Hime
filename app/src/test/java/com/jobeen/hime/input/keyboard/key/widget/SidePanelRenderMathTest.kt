// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.key.widget

import android.graphics.Color
import android.graphics.RectF
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.key.KeyDef
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 侧栏横屏双列纯函数（§3.1-7）：列数／行数／内容高／最大滚动／落点
 * 下标均为纯数学，不依赖 Context，可 JVM 单测。渲染方法只做转发。
 */
class SidePanelRenderMathTest {

    @Test
    fun `single column unless dual column in landscape`() {
        assertEquals(1, sidePanelColumnCount(dualColumnInLandscape = false, isLandscape = false))
        assertEquals(1, sidePanelColumnCount(dualColumnInLandscape = false, isLandscape = true))
        assertEquals(1, sidePanelColumnCount(dualColumnInLandscape = true, isLandscape = false))
        assertEquals(2, sidePanelColumnCount(dualColumnInLandscape = true, isLandscape = true))
    }

    @Test
    fun `row count ceils by column count`() {
        assertEquals(17, sidePanelRowCount(17, 1))
        assertEquals(9, sidePanelRowCount(17, 2))
        assertEquals(2, sidePanelRowCount(4, 2))
        assertEquals(0, sidePanelRowCount(0, 2))
    }

    @Test
    fun `content height follows row count`() {
        assertEquals(170f, sidePanelContentHeight(10f, 17, 1))
        assertEquals(90f, sidePanelContentHeight(10f, 17, 2))
        assertEquals(0f, sidePanelContentHeight(10f, 0, 2))
    }

    @Test
    fun `max scroll is zero when content fits`() {
        assertEquals(0f, sidePanelMaxScroll(panelHeight = 100f, itemHeight = 10f, itemCount = 4, columnCount = 1))
        assertEquals(130f, sidePanelMaxScroll(panelHeight = 40f, itemHeight = 10f, itemCount = 17, columnCount = 1))
        assertEquals(50f, sidePanelMaxScroll(panelHeight = 40f, itemHeight = 10f, itemCount = 17, columnCount = 2))
        assertEquals(0f, sidePanelMaxScroll(panelHeight = 100f, itemHeight = 10f, itemCount = 17, columnCount = 2))
    }

    private fun panel(): RectF = RectF().apply {
        left = 0f
        top = 0f
        right = 40f
        bottom = 40f
    }

    @Test
    fun `index at single column maps y to row`() {
        val p = panel()
        assertEquals(0, sidePanelIndexAt(1, p, 5f, 5f, 0f, 17, 10f))
        assertEquals(1, sidePanelIndexAt(1, p, 5f, 15f, 0f, 17, 10f))
        assertEquals(3, sidePanelIndexAt(1, p, 5f, 35f, 0f, 17, 10f))
        assertEquals(-1, sidePanelIndexAt(1, p, 5f, 45f, 0f, 17, 10f))
        assertEquals(-1, sidePanelIndexAt(1, p, 5f, -5f, 0f, 17, 10f))
        // 滚动 10：y=5 处显示第 1 行
        assertEquals(1, sidePanelIndexAt(1, p, 5f, 5f, 10f, 17, 10f))
        // 滚出末项
        assertEquals(-1, sidePanelIndexAt(1, p, 5f, 5f, 170f, 17, 10f))
    }

    @Test
    fun `index at dual column maps x to column and y to row`() {
        val p = panel()
        assertEquals(0, sidePanelIndexAt(2, p, 5f, 5f, 0f, 17, 10f))
        assertEquals(1, sidePanelIndexAt(2, p, 35f, 5f, 0f, 17, 10f))
        assertEquals(2, sidePanelIndexAt(2, p, 5f, 15f, 0f, 17, 10f))
        assertEquals(3, sidePanelIndexAt(2, p, 35f, 15f, 0f, 17, 10f))
        assertEquals(-1, sidePanelIndexAt(2, p, 5f, 45f, 0f, 17, 10f))
        // 末项 16 在第 8 行第 0 列
        val tall = panel().apply { bottom = 90f }
        assertEquals(16, sidePanelIndexAt(2, tall, 5f, 85f, 0f, 17, 10f))
        // 第 8 行第 1 列是第 17 项，不存在
        assertEquals(-1, sidePanelIndexAt(2, tall, 35f, 85f, 0f, 17, 10f))
    }

    @Test
    fun `shared window background makes side panel container transparent`() {
        val scheme = KeyboardColors.ColorScheme(
            keyBackground = 0xD2FFFFFF.toInt(), keyPressed = 1, keyBorderStroke = 2,
            specialKeyBackground = 3, specialKeyPressed = 4, specialKeyBorderStroke = 5,
            accentKeyBackground = 6, accentKeyPressed = 7, accentKeyBorderStroke = 8,
            keyText = 9, specialKeyText = 10, accentKeyText = 11, altText = 12,
            background = 0xFF78A0D2.toInt(),
            backgroundImageAsset = "scenery/ink.png",
            panel = KeyboardColors.ColorScheme.PanelColors(1, 2, 3, 4, 5, 6, 7, 8, 9),
            pinner = KeyboardColors.ColorScheme.PinnerColors(1, 2, 3),
        )
        val shared = SidePanelRender.Style.fromTheme(
            scheme, KeyDef.Appearance.Text("x", 14f), sharedBackground = true,
        )
        assertEquals(Color.TRANSPARENT, shared.backgroundColor)
        assertEquals(scheme.keyBackground, shared.panelColor)
        val opaque = SidePanelRender.Style.fromTheme(
            scheme, KeyDef.Appearance.Text("x", 14f), sharedBackground = false,
        )
        assertEquals(scheme.background, opaque.backgroundColor)
    }
}
