// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jobeen.hime.input.keyboard.impl.CskinLayoutKeyboard
import com.jobeen.hime.input.panel.CskinPanelRenderer
import com.jobeen.hime.skin.compat.cskin.CskinConfigParser
import com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument
import com.jobeen.hime.skin.runtime.CskinInputState
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真实视图渲染截图：优先读 /sdcard/Download/v9.3.cskin 真包，
 * 无包时用合成同构 YAML（CI 无样本包）。PNG 存
 * /sdcard/Download/hime-screenshots/。
 */
@RunWith(AndroidJUnit4::class)
class CskinScreenshotTest {

    private val outDir = File("/sdcard/Download/hime-screenshots")

    private fun packDoc(mode: String, stem: String): CskinLayoutDocument? {
        val pack = File("/sdcard/Download/v9.3.cskin")
        if (!pack.exists()) return null
        ZipFile(pack).use { zip ->
            val entry = zip.entries().toList()
                .firstOrNull { it.name.endsWith("$mode/$stem.yaml") } ?: return null
            val yaml = zip.getInputStream(entry).readBytes().decodeToString()
            return CskinConfigParser.parseLayoutDocument(yaml, 2)
        }
    }

    private fun syntheticDoc(dark: Boolean, stem: String): CskinLayoutDocument {
        val bg = if (dark) "#1C1C1E" else "#D1D4D9"
        val key = if (dark) "#3A3A3C" else "#FFFFFF"
        val sys = if (dark) "#2C2C2E" else "#ABB0BA"
        val text = if (dark) "#FFFFFF" else "#000000"
        val rows = when (stem) {
            "NumericPortrait" -> listOf("123", "456", "789", "0")
            "PanelPortrait" -> listOf("abcd", "efgh")
            else -> listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        }
        val sb = StringBuilder()
        sb.append("keyboardHeight: 260\ntoolbarHeight: 44\npreeditHeight: 20\n")
        if (stem == "PanelPortrait") sb.append("floatTargetScale: {x: 0.8, y: 0.6}\n")
        sb.append("keyboardStyle: {backgroundStyle: \"kbBg\"}\n")
        sb.append("kbBg: {buttonStyleType: \"geometry\", normalColor: \"$bg\"}\n")
        sb.append("keyBg: {buttonStyleType: \"geometry\", normalColor: \"$key\", cornerRadius: 8.5, insets: {top: 5, bottom: 5, left: 3, right: 3}}\n")
        sb.append("sysBg: {buttonStyleType: \"geometry\", normalColor: \"$sys\", cornerRadius: 8.5, insets: {top: 5, bottom: 5, left: 3, right: 3}}\n")
        sb.append("toolbarLayout:\n  - HStack: {subviews: [{Cell: \"menuButton\"}]}\n")
        sb.append("menuButton: {action: {floatKeyboardType: \"panel\"}, foregroundStyle: \"menuFg\"}\n")
        sb.append("menuFg: {buttonStyleType: \"text\", text: \"menu\", fontSize: 14, normalColor: \"$text\"}\n")
        sb.append("horizontalCandidatesLayout:\n  - HStack: {subviews: [{Cell: \"horizontalCandidates\"}]}\n")
        sb.append("horizontalCandidates: {type: \"horizontalCandidates\"}\n")
        sb.append("keyboardLayout:\n")
        for (row in rows) {
            sb.append("  - HStack:\n      subviews:\n")
            for (c in row) sb.append("        - Cell: \"${c}Button\"\n")
        }
        if (stem == "PinyinPortrait") {
            sb.append("  - HStack:\n      subviews:\n        - Cell: \"numericButton\"\n        - Cell: \"spaceButton\"\n        - Cell: \"enterButton\"\n")
        }
        for (row in rows) for (c in row) {
            sb.append("${c}Button: {action: {character: \"$c\"}, backgroundStyle: \"keyBg\", foregroundStyle: \"${c}Fg\"}\n")
            sb.append("${c}Fg: {buttonStyleType: \"text\", text: \"$c\", fontSize: 22, normalColor: \"$text\"}\n")
        }
        sb.append("numericButton: {action: \"numericButton\", backgroundStyle: \"sysBg\", foregroundStyle: \"numFg\"}\n")
        sb.append("numFg: {buttonStyleType: \"text\", text: \"123\", fontSize: 16, normalColor: \"$text\"}\n")
        sb.append("spaceButton: {action: \"space\", backgroundStyle: \"keyBg\", foregroundStyle: \"spaceFg\"}\n")
        sb.append("spaceFg: {buttonStyleType: \"text\", text: \"\$rimeSchemaName\", fontSize: 16, normalColor: \"$text\"}\n")
        sb.append("enterButton: {action: \"enter\", backgroundStyle: \"sysBg\", foregroundStyle: \"enterFg\"}\n")
        sb.append("enterFg: {buttonStyleType: \"text\", text: \"\$returnKeyType\", fontSize: 16, normalColor: \"$text\"}\n")
        return CskinConfigParser.parseLayoutDocument(sb.toString(), 2)
    }

    private fun doc(mode: String, stem: String): CskinLayoutDocument =
        packDoc(mode, stem) ?: syntheticDoc(mode == "dark", stem)

    private fun render(view: View, w: Int, h: Int, name: String, bg: Int) {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bg)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, w, h)
        view.draw(canvas)
        outDir.mkdirs()
        FileOutputStream(File(outDir, name)).use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        assertTrue(File(outDir, name).length() > 0)
    }

    @Test fun captureFiveScreens() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val w = 1080
            for ((mode, dark, file) in listOf(
                Triple("light", false, "01-pinyin-light.png"),
                Triple("dark", true, "02-pinyin-dark.png"),
            )) {
                val d = doc(mode, "PinyinPortrait")
                val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                root.addView(CskinPanelRenderer(ctx, d, dark = dark, schemeName = "万象"))
                root.addView(
                    CskinLayoutKeyboard(ctx, d, dark = dark, schemeName = "万象", fillHeight = true),
                    LinearLayout.LayoutParams(w, 780),
                )
                render(root, w, 920, file, if (dark) Color.BLACK else Color.WHITE)
            }
            val num = doc("light", "NumericPortrait")
            render(
                CskinLayoutKeyboard(ctx, num, schemeName = "万象", fillHeight = true),
                w, 780, "03-numeric.png", Color.WHITE,
            )
            val panel = doc("dark", "PanelPortrait")
            val card = FrameLayout(ctx)
            card.addView(CskinLayoutKeyboard(ctx, panel, dark = true, fillHeight = true))
            render(card, (w * 0.8).toInt(), 520, "04-panel.png", Color.DKGRAY)
            // 打字候选栏 + Preedit 外观（禁纯黑块）
            val d = doc("light", "PinyinPortrait")
            val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            val preedit = TextView(ctx).apply { text = "ni hao"; textSize = 18f }
            val preBox = FrameLayout(ctx).apply { addView(preedit) }
            CskinPanelRenderer.applyPreeditStyle(preBox, preedit, d, dark = false)
            root.addView(preBox, LinearLayout.LayoutParams(w, 90))
            val bar = CskinPanelRenderer(ctx, d, schemeName = "万象")
            bar.updateState(CskinInputState(preediting = true))
            bar.setCandidates(listOf("你好", "你号", "拟好"))
            root.addView(bar)
            root.addView(
                CskinLayoutKeyboard(ctx, d, schemeName = "万象", fillHeight = true),
                LinearLayout.LayoutParams(w, 780),
            )
            render(root, w, 1010, "05-typing-preedit.png", Color.WHITE)
        }
    }
}
