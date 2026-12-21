// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.icon

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import com.jobeen.hime.base.log.DiagPackage
import com.jobeen.hime.base.speech.cloud.Base64Codec
import com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.pack.IconThemePack
import com.jobeen.hime.skin.pack.ThemeBinding
import com.jobeen.hime.skin.pack.ThemeBindingApplier
import com.jobeen.hime.testsupport.FakePrefs
import com.jobeen.hime.testsupport.tempDir
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具栏图标四修回归（2026-12-14 A/B/C 三组定案）：
 * 主题已生效，断环在渲染 tint 落地——单色 SVG 解成
 * PictureDrawable 后消费侧 setTint 无效（SVG 槽全黑、PNG 槽
 * 正常）；键面 PNG 烘焙 tint 被清 imageTintList 抹掉。
 * 按来源仓 D 逐项移植：取图 Info 化、SVG 光栅化
 * BitmapDrawable、clone/mutate、键面去烘焙、近黑换墨、
 * tint 判定三处、resync 核内容、删除推送刷新、文本/file
 * 值放行、诊断快照补图标字段。
 */
class ToolbarIconFix4Test {

    private class FakeContext(val filesDirFile: File) : ContextWrapper(null) {
        private val prefsByName = mutableMapOf<String, FakePrefs>()
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            prefsByName.getOrPut(name) { FakePrefs() }
        override fun getFilesDir(): File = filesDirFile
    }

    private val filesDir: File = tempDir("toolbar-icon-fix4-test")
    private val context = FakeContext(filesDir)

    @After
    fun tearDown() {
        IconThemeManager.invalidate()
        filesDir.deleteRecursively()
    }

    private object JdkBase64Codec : Base64Codec {
        override fun decode(input: String): ByteArray =
            java.util.Base64.getDecoder().decode(input)
        override fun encodeToString(bytes: ByteArray): String =
            java.util.Base64.getEncoder().encodeToString(bytes)
    }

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

    private class CapturingPngRenderer(val drawable: Drawable) : PngIconRenderer {
        var lastTint: Int? = -1
        override fun render(
            pngBytes: ByteArray, widthPx: Int, heightPx: Int, tintColor: Int?,
        ): Drawable? {
            lastTint = tintColor
            return drawable
        }
    }

    private class CapturingSvgRenderer(val drawable: Drawable) : SvgRenderer {
        var lastSvg: String? = null
        var lastTint: Int? = -1
        override fun render(
            svgText: String, widthPx: Int, heightPx: Int, tintColor: Int?,
        ): Drawable? {
            lastSvg = svgText
            lastTint = tintColor
            return drawable
        }
    }

    private val onePxPngBase64 =
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII="

    // ---- tint 判定三处对齐来源仓 ----

    @Test fun multiGraySvgIsNotMonochrome() {
        // 多灰阶可编码高光/阴影，整图染色会压平（来源仓口径）；
        // 近黑部分由换墨路处理，不走整图 tint。
        val svg = "<svg viewBox='0 0 24 24'>" +
            "<path fill='#333333' stroke='#ffffff' d='M0 0h24v24H0z'/></svg>"
        assertFalse(KeyIconValueParser.svgIsMonochrome(svg))
        val single = "<svg viewBox='0 0 24 24'>" +
            "<path fill='#000000' stroke='#000000' d='M0 0h24v24H0z'/></svg>"
        assertTrue(KeyIconValueParser.svgIsMonochrome(single))
    }

    @Test fun styleAndStopColorDoNotDecideMonochrome() {
        // 来源仓只认 fill/stroke 属性：style 里的色与渐变
        // stop-color 不计入单色判定（渐变靠换墨保留）。
        val styled = "<svg viewBox='0 0 24 24'>" +
            "<path style='fill:#ff0000' fill='#000000' d='M0 0h24v24H0z'/></svg>"
        assertTrue(KeyIconValueParser.svgIsMonochrome(styled))
        val gradient = "<svg viewBox='0 0 24 24'><defs><linearGradient id='g'>" +
            "<stop offset='0' stop-color='#ff0000'/></linearGradient></defs>" +
            "<path fill='#000000' d='M0 0h24v24H0z'/></svg>"
        assertTrue(KeyIconValueParser.svgIsMonochrome(gradient))
    }

    @Test fun unknownFillValueSkippedNotColorful() {
        // fill='url(#g)' 等解析不了的值跳过不判多色（来源仓
        // parseSvgColor 失败即 continue）；命名色认全表。
        val url = "<svg viewBox='0 0 24 24'>" +
            "<path fill='url(#g)' stroke='#000000' d='M0 0h24v24H0z'/></svg>"
        assertTrue(KeyIconValueParser.svgIsMonochrome(url))
        val named = "<svg viewBox='0 0 24 24'>" +
            "<path fill='red' d='M0 0h24v24H0z'/></svg>"
        assertFalse(KeyIconValueParser.svgIsMonochrome(named))
        val namedGray = "<svg viewBox='0 0 24 24'>" +
            "<path fill='dimgray' stroke='dimgray' d='M0 0h24v24H0z'/></svg>"
        assertTrue(KeyIconValueParser.svgIsMonochrome(namedGray))
    }

    // ---- 去烘焙 + 近黑换墨 ----

    @Test fun loaderDoesNotBakeTintIntoDrawable() {
        // tint 由消费侧按 Info 标志落 imageTintList/setTint；
        // 加载器烘焙会被键面清 tintList 抹掉（四修断环 2）。
        val png = CapturingPngRenderer(unsafeDrawable())
        val svg = CapturingSvgRenderer(unsafeDrawable())
        val loader = KeyIconLoader(
            codec = JdkBase64Codec, pngRenderer = png, svgRenderer = svg,
        )
        loader.load(
            "data:image/png;tint=1;base64,$onePxPngBase64", "keys.backspace",
            KeyIconLoadOptions(tintColor = 0xFFD8C2BE.toInt()),
        )
        assertNull("png tint must not be baked", png.lastTint)
        loader.load(
            "<svg viewBox='0 0 24 24'><path fill='#000000' d='M0 0h24v24H0z'/></svg>",
            "toolbar.more",
            KeyIconLoadOptions(tintColor = 0xFFD8C2BE.toInt()),
        )
        assertNull("svg tint must not be baked", svg.lastTint)
    }

    @Test fun multicolorSvgNearBlackRecoloredToInk() {
        // 多色图（黑笔画+色点）不整图染色，但近黑笔画换墨色，
        // 深色底上可见、色点保留（来源仓 recolorNearBlack）。
        val svg = CapturingSvgRenderer(unsafeDrawable())
        val loader = KeyIconLoader(
            codec = JdkBase64Codec,
            pngRenderer = CapturingPngRenderer(unsafeDrawable()),
            svgRenderer = svg,
        )
        loader.load(
            "<svg viewBox='0 0 24 24'>" +
                "<path fill=\"#000000\" d=\"M0 0h24v24H0z\"/>" +
                "<circle fill=\"#ff88aa\" cx=\"6\" cy=\"6\" r=\"3\"/></svg>",
            "keys.backspace",
            KeyIconLoadOptions(tintColor = 0xFFD8C2BE.toInt()),
        )
        val rendered = svg.lastSvg ?: ""
        assertTrue("near-black stroke recolored: $rendered", "#D8C2BE" in rendered)
        assertTrue("color dot preserved: $rendered", "#ff88aa" in rendered)
        assertFalse("near-black gone: $rendered", "#000000" in rendered)
    }

    // ---- 文本/file 值放行 ----

    @Test fun sanitizedKeepsTextAndFileValues() {
        val theme = HimeIconTheme(
            name = "text-theme",
            icons = mapOf(
                "toolbar.more" to "★",
                "system.back" to "file:button_icons/back.png",
                "toolbar.clipboard" to "<svg viewBox='0 0 24 24'></svg>",
            ),
        )
        val kept = theme.sanitized(emptySet(), emptySet())
        assertEquals("★", kept.icons["toolbar.more"])
        assertEquals("file:button_icons/back.png", kept.icons["system.back"])
        assertTrue(kept.icons.containsKey("toolbar.clipboard"))
    }

    // ---- 删除推送刷新 ----

    @Test fun deletingActiveThemePushesRefresh() {
        IconThemeStore.save(
            context,
            HimeIconTheme(
                name = "doomed",
                icons = mapOf(
                    "toolbar.clipboard" to "<svg viewBox='0 0 24 24'></svg>",
                ),
            ),
        )
        IconThemeManager.applyTheme(
            context,
            IconThemeStore.load(context, "doomed")!!,
        )
        val revisionBefore = SkinLibraryPrefs.getIconThemeRevision(context)
        assertTrue(IconThemeStore.delete(context, "doomed"))
        // 已建键盘须收到刷新（代次 bump），生效回默认。
        assertTrue(
            "delete must bump icon theme revision",
            SkinLibraryPrefs.getIconThemeRevision(context) > revisionBefore,
        )
        assertEquals("默认", IconThemeManager.activeTheme(context).name)
    }

    // ---- resync 核内容 ----

    @Test fun resyncHealsStaleBoundIconContent() {
        val pack = IconThemePack(
            iconThemeId = "icon:wuti",
            assetPath = "skin/bundled/icon_themes/wuti.json",
            name = "wuti",
            author = "",
            version = 1,
            iconKeys = emptySet(),
        )
        val binding = ThemeBinding(iconThemeId = "icon:wuti")
        val bytes: (IconThemePack) -> ByteArray = {
            """{"name":"wuti","version":1,"icons":{
              "toolbar.clipboard":"<svg viewBox='0 0 24 24'></svg>"}}"""
                .toByteArray()
        }
        context.getSharedPreferences("skin_library", Context.MODE_PRIVATE)
            .edit().putString("active_pack_family", "fam-a").apply()
        // family 一致但图标覆盖指向已删/旧目标：只核 family 的
        // 旧口径永不自愈，核内容后须重应用绑定。
        BoundThemeOverrides.set(
            context,
            BoundThemeOverrides.Overrides(
                familyId = "fam-a",
                iconThemeId = "icon:ghost",
                iconThemeName = "ghost",
            ),
        )
        assertTrue(
            ThemeBindingApplier.resyncCurrentBinding(
                context, bindingOf = { binding },
                iconPackOf = { pack }, iconThemeBytesOf = bytes,
            ),
        )
        assertEquals("icon:wuti", BoundThemeOverrides.iconThemeId(context))
        assertEquals("wuti", BoundThemeOverrides.iconThemeName(context))
    }

    // ---- 诊断快照图标字段 ----

    @Test fun diagSnapshotCarriesIconThemeFields() {
        val section = DiagPackage.formatSnapshotSection(
            DiagPackage.Snapshot(
                themeId = "monet",
                lightThemeId = "light",
                darkThemeId = "amoled",
                resolvedThemeId = "pack:caramel-ember",
                colorMode = "system",
                activePackFamily = "caramel",
                backgroundImageAsset = null,
                sceneryId = null,
                userBackgroundOverride = null,
                diagnosticMode = true,
                lastSchemaId = null,
                lastKeyboardName = null,
                lastKeyboardType = null,
            ),
        )
        assertTrue(section.contains("图标主题"))
    }

    // ---- 渲染落地源码守门（Android 接线环） ----

    @Test fun svgRasterizedToBitmapDrawable() {
        val source = mainSource("skin/icon/AndroidSvgRenderer.kt")
        assertTrue(
            "svg must rasterize to BitmapDrawable (tintable)",
            source.contains("BitmapDrawable"),
        )
        assertFalse(
            "PictureDrawable does not take setTint (fix4 root cause)",
            source.contains("PictureDrawable("),
        )
    }

    @Test fun consumersUseTintFlagNotRegexRecheck() {
        val toolbar = mainSource("input/panel/toolbar/ToolbarRenderer.kt")
        assertFalse(
            "toolbar must not recompute tint by regex",
            toolbar.contains("toolbarIconValueNeedsTint"),
        )
        val keyView = mainSource("input/keyboard/key/KeyView.kt")
        assertTrue(
            "key face must set imageTintList from tintWithTheme flag",
            keyView.contains("tintWithTheme"),
        )
    }

    private fun mainSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/$relative")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("source not found: $relative")
    }
}
