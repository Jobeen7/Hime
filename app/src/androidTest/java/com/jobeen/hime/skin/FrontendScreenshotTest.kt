package com.jobeen.hime.skin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Environment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jobeen.hime.input.keyboard.impl.FrontendInputState
import com.jobeen.hime.input.keyboard.impl.FrontendLayoutKeyboard
import com.jobeen.hime.skin.frontend.FrontendLayoutStore
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class FrontendScreenshotTest {
    @Test fun renderFrontendScreens() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val doc = FrontendLayoutStore.activeDocument(ctx)
        assertNotNull(doc)
        val outDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "hime-screenshots",
        ).apply { mkdirs() }
        fun shot(name: String, dark: Boolean, layout: String, state: FrontendInputState) {
            val view = FrontendLayoutKeyboard(
                ctx, doc!!, FrontendLayoutStore.activePopup(ctx), dark, {}, {},
            )
            view.showLayout(layout)
            view.setState(state)
            val w = 1080; val h = 720
            view.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bmp))
            FileOutputStream(File(outDir, name)).use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        val base = FrontendInputState(schemaName = "万象拼音", returnLabel = "换行")
        shot("01-pinyin-light.png", false, "default", base)
        shot("02-pinyin-dark.png", true, "default", base)
        shot("03-numeric.png", false, "numpad", base)
        shot("05-typing-preedit.png", false, "default", base.copy(composing = true))
    }
}
