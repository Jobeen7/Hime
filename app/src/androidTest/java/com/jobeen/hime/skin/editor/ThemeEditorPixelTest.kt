// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.LayerDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.key.ImageKeyView
import com.jobeen.hime.input.keyboard.key.ImageTextKeyView
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyView
import com.jobeen.hime.input.keyboard.key.SidePanelKeyView
import com.jobeen.hime.input.keyboard.key.TextKeyView
import com.jobeen.hime.skin.library.BuiltinPreviewLayout
import com.jobeen.hime.skin.model.KeyPerStyleShadow
import com.jobeen.hime.skin.model.KeyShadowLayer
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
 * 本测试只验「同一决议 → 同一像素」这一层。
 *
 * 画路 A（预览）：KeyFacePainter.drawFace。
 * 画路 B（真机）：真 KeyView 构造期 setupBackgroundWithPress 组装
 * 的背景（backgroundForTest 取出），画进同一矩形——D12 起
 * KeyView 本身改调 KeyFacePainter，画路 B 不再是画笔的第二份
 * 调用，而是生产路径本身。前两条旧单测保留为画笔内自洽守卫。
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

    /** 按外观建真 KeyView（AltText 是 Text 的子类，走 TextKeyView；背景构造与子类无关）。
     *  SidePannel 走生产同口径 SidePanelKeyView（BaseKeyboard.createKeyView），
     *  其背景同样由 KeyView.setupBackgroundWithPress 建，与预览同源比对。 */
    private fun keyViewFor(
        ctx: Context,
        scheme: KeyboardColors.ColorScheme,
        def: KeyDef,
    ): KeyView = when (val a = def.appearance) {
        is KeyDef.Appearance.ImageText -> ImageTextKeyView(ctx, scheme, a)
        is KeyDef.Appearance.Image -> ImageKeyView(ctx, scheme, a)
        is KeyDef.Appearance.SidePannel -> SidePanelKeyView(ctx, scheme, a)
        is KeyDef.Appearance.Text -> TextKeyView(ctx, scheme, a)
    }

    /** 预览画一键：矩形预先内缩键间距（与真机 LayerDrawable 的层内缩同一口径）。 */
    private fun renderPreview(
        scheme: KeyboardColors.ColorScheme,
        def: KeyDef,
        widthPx: Int,
        heightPx: Int,
        pressed: Boolean,
        hMargin: Int,
        vMargin: Int,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val face = KeyFacePainter.resolveFace(scheme, def)
        val rect = RectF(
            hMargin.toFloat(), vMargin.toFloat(),
            (widthPx - hMargin).toFloat(), (heightPx - vMargin).toFloat(),
        )
        KeyFacePainter.drawFace(Canvas(bitmap), rect, face, pressed, density)
        return bitmap
    }

    /** 真机画一键：取 KeyView 背景 LayerDrawable（常态层 + 按压层），画进同一矩形。 */
    private fun renderKeyView(view: KeyView, widthPx: Int, heightPx: Int, pressed: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val bg = view.backgroundForTest() as? LayerDrawable
            ?: error("KeyView 未建背景")
        // 稳态模拟须与生产交叉淡化的终态一致：按下时常态层已淡出
        // （alpha 0）、按压层全显；抬起时反之。只置按压层 alpha 会
        // 把双层叠加当成按下态，与预览的按压单层逐像素不等——断言
        // 口径（0 像素差）本身未动，改的只是稳态模拟与生产一致。
        if (pressed) {
            bg.getDrawable(0).alpha = 0
            bg.getDrawable(1).alpha = 255
        } else {
            bg.getDrawable(0).alpha = 255
            bg.getDrawable(1).alpha = 0
        }
        bg.setBounds(0, 0, widthPx, heightPx)
        bg.draw(Canvas(bitmap))
        return bitmap
    }

    private fun assertKeyViewMatchesPreview(
        ctx: Context,
        scheme: KeyboardColors.ColorScheme,
        def: KeyDef,
    ) {
        // 视图构造与绘制放主线程（View 层级操作的标准做法）；断言
        // 失败原样抛出，不吞。
        var failure: Throwable? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            try {
                val view = keyViewFor(ctx, scheme, def)
                for (pressed in listOf(false, true)) {
                    val a = renderPreview(
                        scheme, def, 108, 162, pressed, view.hMargin, view.vMargin,
                    )
                    val b = renderKeyView(view, 108, 162, pressed)
                    assertBitmapsEqual(a, b)
                }
            } catch (t: Throwable) {
                failure = t
            }
        }
        failure?.let { throw it }
    }

    /**
     * D12 主验收：真 KeyView 背景与预览 0 像素差（全部内置键，常态 + 按压）。
     * 覆盖全局阴影/内阴影分叉的，是下一条单测的专用方案与专用键。
     */
    @Test
    fun previewAndRealKeyView_samePixelsForEveryBuiltinKey() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val scheme = scheme()
        var checked = 0
        for (layout in EditorKeyboards.ALL) {
            val (_, defs) = EditorKeyboards.defs(layout)
            for (row in defs) {
                for (def in row) {
                    // 跳过无边框键：常态全透明，两路都画透明，无需比对。
                    val face = KeyFacePainter.resolveFace(scheme, def)
                    if (!face.hasShape) continue
                    assertKeyViewMatchesPreview(ctx, scheme, def)
                    checked++
                }
            }
        }
        assertTrue("至少比对一批键", checked > 0)
    }

    /**
     * D12 分叉点验收：全局阴影方案（阴影色 + 尺寸 + 偏移）与内阴影
     * 单键——旧版 KeyView 两处都不画（预览画），委托后必须 0 像素差。
     */
    @Test
    fun previewAndRealKeyView_samePixelsWithGlobalShadowAndInnerShadow() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val baseScheme = scheme()
        val shadowScheme = baseScheme.copy(
            keyShadowColor = 0x88000000.toInt(),
            keyShadowDp = 4f,
            keyShadowDyDp = 2f,
        )
        val (_, defs) = EditorKeyboards.defs(BuiltinPreviewLayout.QWERTY)
        val def = defs[0][0]
        assertKeyViewMatchesPreview(ctx, shadowScheme, def)

        val innerAppearance = KeyDef.Appearance.Text("A", 22f).also {
            it.skinInnerShadow = KeyPerStyleShadow(
                normal = KeyShadowLayer(
                    color = 0x88000000.toInt(),
                    opacity = 1f,
                    radiusDp = 3f,
                    offsetXDp = 0f,
                    offsetYDp = 1f,
                ),
                pressed = null,
            )
        }
        assertKeyViewMatchesPreview(ctx, baseScheme, KeyDef(innerAppearance, emptySet()))
    }
}
