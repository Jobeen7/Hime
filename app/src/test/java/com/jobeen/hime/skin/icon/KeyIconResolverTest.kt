// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.inputmethod.EditorInfo
import com.jobeen.hime.base.speech.cloud.Base64Codec
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B3 渲染接线（外观全接批）：[KeyIconResolver] 的纯 JVM 单测。
 *
 * 覆盖：回车 7 态、大小写 3 态、其余槽位、三种回落（无槽位／
 * 值缺失／加载失败）、tint 与基准尺寸透传、主题 JSON 缩放解析。
 * Android 位图路径与 B2 同口径：经假渲染器注入，生产实现只由
 * CI 编译覆盖、未在 JVM 上执行；键面真实绘制未真机。
 */
class KeyIconResolverTest {

    private object JdkBase64Codec : Base64Codec {
        override fun decode(input: String): ByteArray =
            java.util.Base64.getDecoder().decode(input)

        override fun encodeToString(bytes: ByteArray): String =
            java.util.Base64.getEncoder().encodeToString(bytes)
    }

    /** 与 B2 测试同口径：Unsafe 跳过 Drawable 桩构造器（仅单测用）。 */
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

    private class FakePngRenderer(private val drawable: Drawable?) : PngIconRenderer {
        var calls = 0
        var lastTint: Int? = -1
        var lastWidth = -1
        var lastHeight = -1
        override fun render(
            pngBytes: ByteArray,
            widthPx: Int,
            heightPx: Int,
            tintColor: Int?,
        ): Drawable? {
            calls++
            lastTint = tintColor
            lastWidth = widthPx
            lastHeight = heightPx
            return drawable
        }
    }

    private class FakeSvgRenderer(private val drawable: Drawable?) : SvgRenderer {
        var calls = 0
        var lastSvg: String? = null
        override fun render(
            svgText: String,
            widthPx: Int,
            heightPx: Int,
            tintColor: Int?,
        ): Drawable? {
            calls++
            lastSvg = svgText
            return drawable
        }
    }

    private val onePxPngBase64 =
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII="

    private fun pngUri(tint: Boolean = false): String =
        if (tint) "data:image/png;tint=1;base64,$onePxPngBase64"
        else "data:image/png;base64,$onePxPngBase64"

    private val svgText =
        "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"24\" height=\"24\" viewBox=\"0 0 24 24\"><path d=\"M9 5h10.5a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H9l-6-7Z\"/></svg>"

    private val scales = IconScales(keyIconScale = 0.95f, spaceIconScale = 1.15f)

    /** 槽位 → 值；记下解析方实际要过的槽位（断言状态→槽位的映射）。 */
    private class RecordingSource(values: Map<String, String>) {
        private val map = values
        val seenSlots = mutableListOf<String>()
        val lookup: (String) -> String? = { slot ->
            seenSlots += slot
            map[slot]
        }
    }

    private fun resolver(
        source: RecordingSource,
        png: FakePngRenderer = FakePngRenderer(unsafeDrawable()),
        svg: FakeSvgRenderer = FakeSvgRenderer(unsafeDrawable()),
    ) = KeyIconResolver(
        iconValueForSlot = source.lookup,
        loader = KeyIconLoader(codec = JdkBase64Codec, pngRenderer = png, svgRenderer = svg),
        scales = scales,
    )

    private fun key(id: String, action: KeyboardAction, explicitSlot: String? = null) =
        KeyDef(
            appearance = KeyDef.Appearance.Text("label", 22f),
            behaviors = setOf(KeyDef.Behavior.Press(action)),
            id = id,
        ).apply { skinIconSlot = explicitSlot }

    @Test fun letterAndNumberKeys_readTheirThemeSlots() {
        val cases = listOf(
            Triple(KeyIds.Qwerty.KEY_A, KeyboardAction.KeySequenceAction("a"), "keys.letter.a"),
            Triple(KeyIds.Number.NUM_KEY_7, KeyboardAction.CommitAction("7"), "keys.numpad.7"),
        )
        for ((id, action, slot) in cases) {
            val source = RecordingSource(mapOf(slot to svgText))
            assertTrue(resolver(source).drawableForKey(key(id, action)) != null)
            assertEquals(listOf(slot), source.seenSlots)
        }
    }

    @Test fun explicitLayoutSlot_winsOverOrdinaryKeyFallback() {
        val source = RecordingSource(mapOf("keys.custom" to svgText, "keys.letter.a" to svgText))
        assertTrue(resolver(source).drawableForKey(
            key(KeyIds.Qwerty.KEY_A, KeyboardAction.KeySequenceAction("a"), "keys.custom"),
        ) != null)
        assertEquals(listOf("keys.custom"), source.seenSlots)
    }

    @Test fun missingExplicitSlot_fallsBackToLetterTheme() {
        val source = RecordingSource(mapOf("keys.letter.a" to svgText))
        assertTrue(resolver(source).drawableForKey(
            key(KeyIds.Qwerty.KEY_A, KeyboardAction.KeySequenceAction("a"), "keys.custom"),
        ) != null)
        assertEquals(listOf("keys.custom", "keys.letter.a"), source.seenSlots)
    }

    @Test fun importedDefaultReturnSlot_followsEditorState() {
        val source = RecordingSource(mapOf("keys.return.send" to svgText, "keys.return.default" to svgText))
        assertTrue(resolver(source).drawableForKey(
            key("custom:enter", KeyboardAction.ReturnAction(), "keys.return.default"),
            editorAction = EditorInfo.IME_ACTION_SEND,
        ) != null)
        assertEquals(listOf("keys.return.send"), source.seenSlots)
    }

    @Test fun importedCapsSlot_followsStateButCustomSlotStaysFixed() {
        val source = RecordingSource(mapOf("keys.capslock.lock" to svgText, "keys.custom.shift" to svgText))
        val icons = resolver(source)
        assertTrue(icons.drawableForKey(
            key("custom:shift", KeyboardAction.CapsAction, "keys.capslock.none"),
            capsState = KeyIconSlotMap.CapsIconState.LOCK,
        ) != null)
        assertTrue(icons.drawableForKey(
            key("custom:shift", KeyboardAction.CapsAction, "keys.custom.shift"),
            capsState = KeyIconSlotMap.CapsIconState.LOCK,
        ) != null)
        assertEquals(listOf("keys.capslock.lock", "keys.custom.shift"), source.seenSlots)
    }

    @Test fun asciiToggle_usesDedicatedSlotThenLegacyLanguageFallback() {
        val source = RecordingSource(mapOf("keys.language" to svgText))
        assertTrue(resolver(source).drawableForKey(
            key("custom:ascii", KeyboardAction.ToggleAsciiModeAction),
        ) != null)
        assertEquals(listOf("keys.language_ascii", "keys.language"), source.seenSlots)
    }

    @Test fun missingNumpadSpaceIcon_fallsBackToGenericSpaceIcon() {
        val source = RecordingSource(mapOf("keys.space" to svgText))
        assertTrue(resolver(source).drawableForKey(key(KeyIds.Number.NUM_SPACE, KeyboardAction.SpaceAction)) != null)
        assertEquals(listOf("keys.numpad.space", "keys.space"), source.seenSlots)
    }

    @Test fun remappedLetterKey_usesNewFunctionalActionIcon() {
        val source = RecordingSource(mapOf("keys.letter.a" to svgText, "keys.backspace" to svgText))
        assertTrue(resolver(source).drawableForKey(key(KeyIds.Qwerty.KEY_A, KeyboardAction.BackspaceAction)) != null)
        assertEquals(listOf("keys.backspace"), source.seenSlots)
    }

    @Test fun registeredSymbolAndAliasValuesUseThemeGlyphRatherThanFactoryFallback() {
        val seen = mutableListOf<Pair<String, Int>>()
        val icon = unsafeDrawable()
        val source = RecordingSource(mapOf("keys.backspace" to "backspace", "keys.space" to "return"))
        val resolver = KeyIconResolver(source.lookup,
            KeyIconLoader(codec = JdkBase64Codec, pngRenderer = FakePngRenderer(null)),
            IconScales(keyIconScale = 0.95f, spaceIconScale = 1.15f),
            symbolLoader = { name, size -> seen += name to size; IconDrawableInfo(icon, true) })
        val backspace = resolver.drawableInfoFor(KeyboardAction.BackspaceAction, baseWidthPx = 100, baseHeightPx = 80)
        val space = resolver.drawableInfoFor(KeyboardAction.SpaceAction, baseWidthPx = 100, baseHeightPx = 80)
        assertTrue(backspace?.drawable === icon)
        assertTrue(backspace?.tintWithTheme == true)
        assertTrue(space?.drawable === icon)
        assertEquals(listOf("backspace" to 76, "keyboard_return" to 92), seen)
    }

    @Test fun actualFactorySchemaSwitchKeyUsesLanguageThemeSlot() {
        val def = com.jobeen.hime.input.keyboard.impl.QwertyKeyboard.buildLayout(KeyDef.Appearance.Variant.Normal)
            .flatten().single { it.id == KeyIds.Qwerty.KEY_SCHEMA }
        val source = RecordingSource(mapOf("keys.language" to svgText))
        assertTrue(resolver(source).drawableForKey(def) != null)
        assertEquals(listOf("keys.language"), source.seenSlots)
    }

    @Test fun encodedOrUnknownValuesNeverEnterRegisteredSymbolRenderer() {
        var symbolCalls = 0
        val source = RecordingSource(mapOf("keys.backspace" to svgText, "keys.space" to "not_registered"))
        val resolver = KeyIconResolver(source.lookup,
            KeyIconLoader(codec = JdkBase64Codec, pngRenderer = FakePngRenderer(null), svgRenderer = FakeSvgRenderer(unsafeDrawable())),
            symbolLoader = { _, _ -> symbolCalls++; null })
        assertTrue(resolver.drawableFor(KeyboardAction.BackspaceAction) != null)
        assertNull(resolver.drawableFor(KeyboardAction.SpaceAction))
        assertEquals(0, symbolCalls)
    }

    // ---- 回车 7 态 ----

    @Test
    fun returnAction_sevenEditorActions_mapToSevenSlots() {
        val cases = listOf(
            EditorInfo.IME_ACTION_UNSPECIFIED to "keys.return.default",
            EditorInfo.IME_ACTION_GO to "keys.return.go",
            EditorInfo.IME_ACTION_SEARCH to "keys.return.search",
            EditorInfo.IME_ACTION_SEND to "keys.return.send",
            EditorInfo.IME_ACTION_NEXT to "keys.return.next",
            EditorInfo.IME_ACTION_PREVIOUS to "keys.return.previous",
            EditorInfo.IME_ACTION_DONE to "keys.return.done",
        )
        for ((editorAction, slot) in cases) {
            val source = RecordingSource(mapOf(slot to svgText))
            val drawable = resolver(source).drawableFor(
                KeyboardAction.ReturnAction(),
                editorAction = editorAction,
            )
            assertTrue("editorAction=$editorAction 应出图", drawable != null)
            assertEquals(listOf(slot), source.seenSlots)
        }
    }

    @Test
    fun returnAction_unknownEditorAction_fallsBackToDefaultSlot() {
        val source = RecordingSource(mapOf("keys.return.default" to svgText))
        val drawable = resolver(source).drawableFor(
            KeyboardAction.ReturnAction(),
            editorAction = EditorInfo.IME_ACTION_NONE,
        )
        assertTrue(drawable != null)
        assertEquals(listOf("keys.return.default"), source.seenSlots)
    }

    @Test
    fun returnAction_missingStateIcon_fallsBackToDefaultThemeIcon() {
        val source = RecordingSource(mapOf("keys.return.default" to svgText))
        val drawable = resolver(source).drawableFor(
            KeyboardAction.ReturnAction(),
            editorAction = EditorInfo.IME_ACTION_SEND,
        )
        assertTrue(drawable != null)
        assertEquals(listOf("keys.return.send", "keys.return.default"), source.seenSlots)
    }

    // ---- 大小写 3 态 ----

    @Test
    fun capsAction_threeStates_mapToThreeSlots() {
        val cases = listOf(
            KeyIconSlotMap.CapsIconState.NONE to "keys.capslock.none",
            KeyIconSlotMap.CapsIconState.ONCE to "keys.capslock.once",
            KeyIconSlotMap.CapsIconState.LOCK to "keys.capslock.lock",
        )
        for ((capsState, slot) in cases) {
            val source = RecordingSource(mapOf(slot to svgText))
            val drawable = resolver(source).drawableFor(
                KeyboardAction.CapsAction,
                capsState = capsState,
            )
            assertTrue("capsState=$capsState 应出图", drawable != null)
            assertEquals(listOf(slot), source.seenSlots)
        }
    }

    @Test
    fun capsAction_missingStateIcon_fallsBackToDefaultThemeIcon() {
        val source = RecordingSource(mapOf("keys.capslock.none" to svgText))
        val drawable = resolver(source).drawableFor(
            KeyboardAction.CapsAction,
            capsState = KeyIconSlotMap.CapsIconState.LOCK,
        )
        assertTrue(drawable != null)
        assertEquals(listOf("keys.capslock.lock", "keys.capslock.none"), source.seenSlots)
    }

    // ---- 其余槽位 ----

    @Test
    fun otherActions_mapToExpectedSlots() {
        val cases = listOf(
            KeyboardAction.BackspaceAction to "keys.backspace",
            KeyboardAction.SpaceAction to "keys.space",
            KeyboardAction.LangSwitchAction to "keys.language",
            KeyboardAction.LayoutSwitchAction("Emoji") to "keys.emoji",
            KeyboardAction.ShowPhraseViewAction to "keys.quickphrase",
        )
        for ((action, slot) in cases) {
            val source = RecordingSource(mapOf(slot to svgText))
            val drawable = resolver(source).drawableFor(action)
            assertTrue("action=$action 应出图", drawable != null)
            assertEquals(listOf(slot), source.seenSlots)
        }
    }

    // ---- 回落：无图标时返回 null，调用方保留现有逻辑 ----

    @Test
    fun unknownAction_returnsNullWithoutLoaderCall() {
        val png = FakePngRenderer(unsafeDrawable())
        val svg = FakeSvgRenderer(unsafeDrawable())
        val source = RecordingSource(emptyMap())
        val drawable = resolver(source, png = png, svg = svg).drawableFor(
            KeyboardAction.CommitAction("x"),
        )
        assertNull(drawable)
        assertEquals(0, png.calls)
        assertEquals(0, svg.calls)
        assertTrue(source.seenSlots.isEmpty())
    }

    @Test
    fun slotWithoutValue_returnsNull() {
        val png = FakePngRenderer(unsafeDrawable())
        val source = RecordingSource(emptyMap())
        assertNull(resolver(source, png = png).drawableFor(KeyboardAction.BackspaceAction))
        assertEquals(0, png.calls)
        assertEquals(listOf("keys.backspace"), source.seenSlots)
    }

    @Test
    fun blankValue_returnsNull() {
        val source = RecordingSource(mapOf("keys.backspace" to "   "))
        assertNull(resolver(source).drawableFor(KeyboardAction.BackspaceAction))
    }

    @Test
    fun loaderFailure_returnsNull() {
        val source = RecordingSource(mapOf("keys.backspace" to pngUri()))
        val png = FakePngRenderer(null)
        assertNull(resolver(source, png = png).drawableFor(KeyboardAction.BackspaceAction))
        assertEquals(1, png.calls)
    }

    // ---- 透传：tint 与尺寸 ----

    @Test
    fun pngTintAndBaseSize_forwardedToRenderer() {
        val png = FakePngRenderer(unsafeDrawable())
        val source = RecordingSource(mapOf("keys.backspace" to pngUri(tint = true)))
        val drawable = resolver(source, png = png).drawableFor(
            KeyboardAction.BackspaceAction,
            tintColor = 0xFF112233.toInt(),
            baseWidthPx = 100,
            baseHeightPx = 80,
        )
        assertTrue(drawable != null)
        // 四修去烘焙：tint 标志随 Info，渲染器不收色值。
        assertNull(png.lastTint)
        // 固有宽高比定尺寸：1x1 方图高=80×0.95=76、宽=高。
        assertEquals(76, png.lastWidth)
        assertEquals(76, png.lastHeight)
    }

    @Test
    fun spaceSlot_usesSpaceScale() {
        val png = FakePngRenderer(unsafeDrawable())
        val source = RecordingSource(mapOf("keys.space" to pngUri()))
        resolver(source, png = png).drawableFor(
            KeyboardAction.SpaceAction,
            baseWidthPx = 100,
            baseHeightPx = 80,
        )
        assertEquals(92, png.lastWidth)
        assertEquals(92, png.lastHeight)
    }

    // ---- 主题 JSON 顶层缩放字段 ----

    @Test
    fun scalesFromThemeBytes_readsTopLevelScales() {
        val bytes = """{"name":"t","version":1,"key_icon_scale":0.95,"space_icon_scale":1.15,"icons":{}}"""
            .toByteArray(Charsets.UTF_8)
        assertEquals(IconScales(0.95f, 1.15f), KeyIconResolver.scalesFromThemeBytes(bytes))
    }

    @Test
    fun scalesFromThemeBytes_spaceMissingFallsBackToKeyScale() {
        // 对端口径：空格缩放缺失时回退键面缩放，不回退 1.0。
        val bytes = """{"name":"t","version":1,"key_icon_scale":0.95,"icons":{}}"""
            .toByteArray(Charsets.UTF_8)
        assertEquals(IconScales(0.95f, 0.95f), KeyIconResolver.scalesFromThemeBytes(bytes))
    }

    @Test
    fun scalesFromThemeBytes_missingOrBadValues_defaultToOne() {
        val missing = """{"name":"t","version":1,"icons":{}}""".toByteArray(Charsets.UTF_8)
        assertEquals(IconScales(), KeyIconResolver.scalesFromThemeBytes(missing))
        val bad = """{"name":"t","version":1,"key_icon_scale":"x","space_icon_scale":0,"icons":{}}"""
            .toByteArray(Charsets.UTF_8)
        // 非数值 → 缺省 1.0；0 由 scaleForSlot 回落 1.0（此处只断言解析不抛、值如实保留）。
        val parsed = KeyIconResolver.scalesFromThemeBytes(bad)
        assertEquals(1.0f, parsed.keyIconScale)
        assertEquals(0.0f, parsed.spaceIconScale)
        val corrupt = "not json".toByteArray(Charsets.UTF_8)
        assertEquals(IconScales(), KeyIconResolver.scalesFromThemeBytes(corrupt))
    }
}
