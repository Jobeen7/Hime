// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import com.jobeen.hime.ui.theme.LauncherIcon
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** C25 图标主题：校验、工具栏覆盖映射、二维码编解码（纯函数）。 */
class HimeIconThemeTest {

    private val slugs = LauncherIcon.SLUGS.toSet()
    private val known = MaterialSymbols.NAMES.keys

    private fun valid() = HimeIconTheme(
        name = "测试",
        launcherIcon = "feng_tile_cyan",
        icons = mapOf(
            "toolbar.undo" to "redo",
            "toolbar.clipboard" to "content_paste",
            "keys.backspace" to "delete",
        ),
    )

    @Test fun validTheme_passesValidation() {
        assertNull(valid().validate(slugs, known))
    }

    @Test fun emptyName_rejected() {
        assertEquals("主题名为空", valid().copy(name = "  ").validate(slugs, known))
    }

    @Test fun unknownLauncherSlug_rejected() {
        assertTrue(valid().copy(launcherIcon = "nope").validate(slugs, known)!!.contains("桌面图标未知"))
    }

    @Test fun emptyLauncherSlug_meansKeepCurrent() {
        assertNull(valid().copy(launcherIcon = "").validate(slugs, known))
    }

    @Test fun unknownSlot_rejected() {
        val bad = valid().copy(icons = mapOf("keys.nope" to "mic"))
        assertTrue(bad.validate(slugs, known)!!.contains("未知图标槽位"))
    }

    @Test fun keySlotValueOutsideRegistry_rejected() {
        val bad = valid().copy(icons = mapOf("keys.backspace" to "★"))
        assertTrue(bad.validate(slugs, known)!!.contains("键图标不在注册表"))
    }

    @Test fun keySlotValueThroughAlias_accepted() {
        // delete 经 IconAlias 直通（本身就是注册表名）。
        assertNull(valid().copy(icons = mapOf("keys.backspace" to "delete")).validate(slugs, known))
    }

    @Test fun toolbarValueOutsideRegistryAndAssets_rejected() {
        val bad = valid().copy(icons = mapOf("toolbar.undo" to "★"))
        assertTrue(bad.validate(slugs, known)!!.contains("工具栏图标未知"))
    }

    @Test fun toolbarAssetId_accepted() {
        assertNull(valid().copy(icons = mapOf("toolbar.undo" to "redo")).validate(slugs, known))
    }

    @Test fun toolbarOverridesOf_onlyHimePoolIds() {
        val theme = HimeIconTheme(
            name = "t",
            icons = mapOf(
                "toolbar.undo" to "redo",
                "toolbar.clipboard" to "content_paste",
                // 参考侧独有按钮名：保留在主题内，但不进渲染接线。
                "toolbar.random_theme" to "palette",
                "keys.backspace" to "delete",
            ),
        )
        assertEquals(
            mapOf("undo" to "redo", "clipboard" to "content_paste"),
            toolbarOverridesOf(theme),
        )
    }

    @Test fun codec_roundTrip() {
        val theme = valid()
        val code = IconThemeQrCodec.encode(theme)
        assertTrue(code.startsWith(IconThemeQrCodec.PREFIX))
        assertEquals(theme, IconThemeQrCodec.decode(code))
    }

    @Test fun codec_legacyRawJsonStillImports() {
        val theme = valid()
        val raw = Json.encodeToString(theme)
        assertEquals(theme, IconThemeQrCodec.decode(raw))
    }

    @Test fun codec_unknownSchema_rejected() {
        val raw = IconThemeQrCodec.PREFIX +
            """{"schema":"future","iconTheme":{"name":"x"}}"""
        val failure = runCatching { IconThemeQrCodec.decode(raw) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test fun codec_themeCodePrefix_rejectedAsWrongType() {
        val failure = runCatching {
            IconThemeQrCodec.decode("IMEKBTHEME:abc")
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure!!.message!!.contains("主题码"))
    }

    @Test fun codec_empty_rejected() {
        assertTrue(runCatching { IconThemeQrCodec.decode("  ") }.isFailure)
        assertTrue(runCatching { IconThemeQrCodec.decode(IconThemeQrCodec.PREFIX) }.isFailure)
    }

    @Test fun safeFileName_asciiName() {
        assertEquals("test.json", IconThemeStore.safeFileName("test"))
    }

    @Test fun safeFileName_pathTraversal_neverEscapes() {
        val name = IconThemeStore.safeFileName("../../etc/passwd")
        assertTrue(!name.contains("/"))
        assertTrue(name.endsWith(".json"))
    }

    @Test fun safeFileName_blankName_fallsBackToHash() {
        assertTrue(IconThemeStore.safeFileName("   ").startsWith("theme-"))
    }
}
