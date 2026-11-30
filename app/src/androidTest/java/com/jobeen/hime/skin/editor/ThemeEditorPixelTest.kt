// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.library.BuiltinPreviewLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 主题编辑器像素测试（施工方案 §2.3 第 7 条，硬验收）：
 * 同主题/键盘/宽高下，预览与真机渲染 0 像素差。
 *
 * 本机未跑（需真机/模拟器）：主机单测无 Android 桩，Bitmap 与
 * Drawable 画不出来；决议层 0 差已由 PreviewLiveParityTest 覆盖，
 * 本测试只验「同一决议 → 同一像素」这一层（两条画路都调
 * KeyFacePainter.stateDrawable，同一 Drawable、同一矩形）。
 *
 * 画路 A（预览）：KeyFacePainter.drawFace。
 * 画路 B（真机）：KeyFacePainter.stateDrawable（KeyView
 * setupBackgroundWithPress 组装的同一 Drawable）+ 画进同一矩形。
 * 两路各画一张 Bitmap，逐像素比对。
 */
@RunWith(AndroidJUnit4::class)
class ThemeEditorPixelTest {

    private val density: Float
        get() = InstrumentationRegistry.getInstrumentation()
            .targetContext.resources.displayMetrics.density

    private fun scheme(): KeyboardColors.ColorScheme {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        return KeyboardColors.resolve(ctx)
    }

    private fun renderKey(
        scheme: KeyboardColors.ColorScheme,
        def: KeyDef,
        widthPx: Int,
        heightPx: Int,
        viaPreview: Boolean,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val face = KeyFacePainter.resolveFace(scheme, def)
        val rect = RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat())
        if (viaPreview) {
            KeyFacePainter.drawFace(canvas, rect, face, pressed = false, density)
        } else {
            val drawable = KeyFacePainter.stateDrawable(face, pressed = false, density)
            drawable.setBounds(0, 0, widthPx, heightPx)
            drawable.draw(canvas)
        }
        return bitmap
    }

    private fun assertBitmapsEqual(a: Bitmap, b: Bitmap) {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        val pa = IntArray(a.width * a.height)
        val pb = IntArray(b.width * b.height)
        a.getPixels(pa, 0, a.width, 0, 0, a.width, a.height)
        b.getPixels(pb, 0, b.width, 0, 0, b.width, b.height)
        var diff = 0
        var firstDiff = -1
        for (i in pa.indices) {
            if (pa[i] != pb[i]) {
                diff++
                if (firstDiff < 0) firstDiff = i
            }
        }
        assertEquals("像素差 $diff 处，首处下标 $firstDiff", 0, diff)
    }

    @Test
    fun previewAndLive_samePixelsForEveryBuiltinKey() {
        val scheme = scheme()
        var checked = 0
        for (layout in EditorKeyboards.ALL) {
            val (_, defs) = EditorKeyboards.defs(layout)
            for (row in defs) {
                for (def in row) {
                    // 跳过无边框键：常态全透明，两路都画透明，无需比对。
                    val face = KeyFacePainter.resolveFace(scheme, def)
                    if (!face.hasShape) continue
                    val a = renderKey(scheme, def, 108, 162, viaPreview = true)
                    val b = renderKey(scheme, def, 108, 162, viaPreview = false)
                    assertBitmapsEqual(a, b)
                    checked++
                }
            }
        }
        assertTrue("至少比对一批键", checked > 0)
    }

    @Test
    fun previewAndLive_samePixelsWhenPressed() {
        val scheme = scheme()
        val (_, defs) = EditorKeyboards.defs(BuiltinPreviewLayout.QWERTY)
        val def = defs[0][0]
        val face = KeyFacePainter.resolveFace(scheme, def)
        val a = Bitmap.createBitmap(108, 162, Bitmap.Config.ARGB_8888)
        KeyFacePainter.drawFace(
            Canvas(a), RectF(0f, 0f, 108f, 162f), face, pressed = true, density,
        )
        val b = Bitmap.createBitmap(108, 162, Bitmap.Config.ARGB_8888)
        KeyFacePainter.stateDrawable(face, pressed = true, density).apply {
            setBounds(0, 0, 108, 162)
            draw(Canvas(b))
        }
        assertBitmapsEqual(a, b)
    }
}
