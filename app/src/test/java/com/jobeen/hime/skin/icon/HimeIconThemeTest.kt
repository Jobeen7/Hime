// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.R
import com.jobeen.hime.ui.theme.LauncherIcon
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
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
        assertEquals(
            IconThemeIssue(R.string.icon_theme_name_blank),
            valid().copy(name = "  ").validate(slugs, known),
        )
    }

    @Test fun unknownLauncherSlug_rejected() {
        assertEquals(
            IconThemeIssue(R.string.icon_theme_launcher_unknown, listOf("nope")),
            valid().copy(launcherIcon = "nope").validate(slugs, known),
        )
    }

    @Test fun emptyLauncherSlug_meansKeepCurrent() {
        assertNull(valid().copy(launcherIcon = "").validate(slugs, known))
    }

    @Test fun unknownSlot_rejected() {
        // M-F4：槽位改前缀校验后 "keys.nope" 已是已知前缀（值 "mic"
        // 也是注册表名，通过）；未知槽位须用未知前缀测。
        val bad = valid().copy(icons = mapOf("key.nope" to "mic"))
        assertEquals(
            IconThemeIssue(R.string.icon_theme_unknown_slot, listOf("key.nope")),
            bad.validate(slugs, known),
        )
    }

    @Test fun keySlotValueOutsideRegistry_rejected() {
        val bad = valid().copy(icons = mapOf("keys.backspace" to "★"))
        assertEquals(
            IconThemeIssue(R.string.icon_theme_key_not_registered, listOf("keys.backspace", "★")),
            bad.validate(slugs, known),
        )
    }

    @Test fun keySlotValueThroughAlias_accepted() {
        // delete 经 IconAlias 直通（本身就是注册表名）。
        assertNull(valid().copy(icons = mapOf("keys.backspace" to "delete")).validate(slugs, known))
    }

    @Test fun toolbarTextValue_acceptedLongUnknownRejected() {
        // 四修放行：toolbar 短文本/表情按文本图标接受；
        // 超长未知串仍拒绝，不静默吞坏数据。
        assertNull(valid().copy(icons = mapOf("toolbar.undo" to "★")).validate(slugs, known))
        val bad = valid().copy(
            icons = mapOf("toolbar.undo" to "x".repeat(64)),
        )
        assertEquals(
            IconThemeIssue(
                R.string.icon_theme_toolbar_unknown,
                listOf("toolbar.undo", "x".repeat(64)),
            ),
            bad.validate(slugs, known),
        )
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
                // 同义槽位：主题钮在池内叫 palette，toolbar.theme 须映射过去。
                "toolbar.theme" to "palette",
                "keys.backspace" to "delete",
            ),
        )
        assertEquals(
            mapOf(
                "undo" to "redo", "clipboard" to "content_paste",
                "palette" to "palette",
            ),
            toolbarOverridesOf(theme),
        )
    }

    // ---- §3.2-10 图标分类与集合包校验（RED：以下 API 尚未实现） ----

    @Test fun categoryForSlot_fourCategories() {
        assertEquals(HimeIconTheme.CATEGORY_LETTERS, HimeIconTheme.categoryForSlot("keys.letter.a"))
        assertEquals(HimeIconTheme.CATEGORY_TOOLBAR, HimeIconTheme.categoryForSlot("toolbar.undo"))
        assertEquals(HimeIconTheme.CATEGORY_SYSTEM, HimeIconTheme.categoryForSlot("system.hide_keyboard"))
        assertEquals(HimeIconTheme.CATEGORY_FUNCTION_KEYS, HimeIconTheme.categoryForSlot("keys.backspace"))
        assertEquals(HimeIconTheme.CATEGORY_FUNCTION_KEYS, HimeIconTheme.categoryForSlot("keys.space"))
    }

    @Test fun disabledCategories_roundTripKeepsSlots() {
        // 禁用只关开关，不删已配槽位（与来源仓同提交的往返口径一致）。
        val icons = mapOf(
            "keys.space" to "space",
            "keys.backspace" to "delete",
            "toolbar.undo" to "redo",
            "system.hide_keyboard" to "keyboard_hide",
        )
        val theme = HimeIconTheme(
            name = "categories",
            icons = icons,
            disabledCategories = setOf(
                HimeIconTheme.CATEGORY_FUNCTION_KEYS,
                HimeIconTheme.CATEGORY_LETTERS,
            ),
        )
        val decoded = Json.decodeFromString<HimeIconTheme>(Json.encodeToString(theme))
        assertEquals(icons, decoded.icons)
        assertEquals(theme.disabledCategories, decoded.disabledCategories)
        assertNull(decoded.resolveEnabledIcon("keys.space"))
        assertNull(decoded.resolveEnabledIcon("keys.backspace"))
        assertEquals("redo", decoded.resolveEnabledIcon("toolbar.undo"))
        assertEquals("keyboard_hide", decoded.resolveEnabledIcon("system.hide_keyboard"))
        assertEquals(
            "space",
            decoded.copy(disabledCategories = emptySet()).resolveEnabledIcon("keys.space"),
        )
    }

    @Test fun isCategoryEnabled_disabledCategoryIsOff() {
        val theme = valid().copy(disabledCategories = setOf(HimeIconTheme.CATEGORY_TOOLBAR))
        assertTrue(!theme.isCategoryEnabled(HimeIconTheme.CATEGORY_TOOLBAR))
        assertTrue(theme.isCategoryEnabled(HimeIconTheme.CATEGORY_FUNCTION_KEYS))
    }

    @Test fun resolveEnabledIcon_blankValueIsNull() {
        assertNull(valid().resolveEnabledIcon("toolbar.missing"))
    }

    @Test fun unknownDisabledCategory_rejected() {
        assertEquals(
            IconThemeIssue(R.string.icon_theme_unknown_category, listOf("nope")),
            valid().copy(disabledCategories = setOf("nope")).validate(slugs, known),
        )
    }

    @Test fun toolbarOverridesOf_disabledToolbarCategorySuppressed() {
        val theme = valid().copy(disabledCategories = setOf(HimeIconTheme.CATEGORY_TOOLBAR))
        assertEquals(emptyMap<String, String>(), toolbarOverridesOf(theme))
        assertEquals(
            mapOf("undo" to "redo", "clipboard" to "content_paste"),
            toolbarOverridesOf(theme.copy(disabledCategories = emptySet())),
        )
    }

    @Test fun iconScaleFor_spaceFallsBackToKeyScale() {
        val theme = HimeIconTheme(name = "t", keyIconScale = 1.5f)
        assertEquals(1.5f, theme.iconScaleFor("keys.space"))
        assertEquals(1.5f, theme.iconScaleFor("keys.backspace"))
        assertEquals(1f, theme.iconScaleFor("toolbar.undo"))
        assertEquals(0.8f, theme.copy(spaceIconScale = 0.8f).iconScaleFor("keys.space"))
        assertEquals(1.5f, theme.copy(spaceIconScale = 0.8f).iconScaleFor("keys.backspace"))
    }

    @Test fun iconScaleFor_clampsAndNonFiniteFallback() {
        val theme = HimeIconTheme(name = "t", toolbarIconScale = 5f, keyIconScale = 0.1f)
        // 双 clamp：主题夹 [0.6,1.8]，用户缺省 100%。
        assertEquals(1.8f, theme.iconScaleFor("toolbar.undo"))
        assertEquals(0.6f, theme.iconScaleFor("keys.backspace"))
        assertEquals(1f, theme.copy(toolbarIconScale = Float.NaN).iconScaleFor("toolbar.undo"))
        assertEquals(
            1f,
            theme.copy(keyIconScale = Float.POSITIVE_INFINITY).iconScaleFor("keys.backspace"),
        )
    }

    @Test fun scalesAndCategories_jsonRoundTrip() {
        val theme = valid().copy(
            toolbarIconScale = 1.25f,
            keyIconScale = 0.9f,
            spaceIconScale = 1.1f,
            disabledCategories = setOf(HimeIconTheme.CATEGORY_SYSTEM),
        )
        val decoded = Json.decodeFromString<HimeIconTheme>(Json.encodeToString(theme))
        assertEquals(theme, decoded)
    }

    @Test fun codec_roundTrip_withCategoriesAndScales() {
        val theme = valid().copy(
            toolbarIconScale = 1.25f,
            keyIconScale = 0.9f,
            disabledCategories = setOf(HimeIconTheme.CATEGORY_TOOLBAR),
        )
        val code = IconThemeQrCodec.encode(theme)
        assertEquals(theme.normalized(), IconThemeQrCodec.decode(code))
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
        assertTrue(failure is IconThemeDiagException)
        assertEquals(R.string.icon_theme_qr_theme_code, (failure as IconThemeDiagException).template)
    }

    @Test fun codec_empty_rejected() {
        assertTrue(runCatching { IconThemeQrCodec.decode("  ") }.isFailure)
        assertTrue(runCatching { IconThemeQrCodec.decode(IconThemeQrCodec.PREFIX) }.isFailure)
    }

    @Test fun safeFileName_asciiName() {
        // 精确名哈希后缀防 slug 碰撞同文件：slug + 8 位十六进制哈希。
        assertTrue(
            IconThemeStore.safeFileName("test").matches(Regex("test-[0-9a-f]{8}\\.json")),
        )
        assertTrue(IconThemeStore.safeFileName("Test") != IconThemeStore.safeFileName("test"))
    }

    @Test fun safeFileName_pathTraversal_neverEscapes() {
        val name = IconThemeStore.safeFileName("../../etc/passwd")
        assertTrue(!name.contains("/"))
        assertTrue(name.endsWith(".json"))
    }

    @Test fun safeFileName_blankName_fallsBackToHash() {
        assertTrue(IconThemeStore.safeFileName("   ").startsWith("theme-"))
    }

    // ---- M-F4：内置图标主题文件须通过 validate() ----

    @Test fun svgValueInKeySlot_accepted() {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 48 48\"></svg>"
        assertNull(valid().copy(icons = mapOf("keys.backspace" to svg)).validate(slugs, known))
    }

    @Test fun unknownPrefixSlot_rejected() {
        val bad = valid().copy(icons = mapOf("foo.bar" to "mic"))
        assertEquals(
            IconThemeIssue(R.string.icon_theme_unknown_slot, listOf("foo.bar")),
            bad.validate(slugs, known),
        )
    }

    @Test fun builtinIconThemes_passValidation() {
        // M-F4 守门（报告 FMT-M4 失败测试草图，全量 15 套）：
        // pulan 70 图标／最长 4047；全量最长 18370（zhijianshenghua）、
        // 最多 125 图标（shuicai）。现状首个错误即 too_many_icons。
        // BL-5：品牌名 twin 已删（sise 已升 v196 69 图标），
        // 盘上 14 套。
        val dir = bundledIconThemesDir()
        val files = dir.listFiles { f -> f.extension == "json" }?.sortedBy { it.name }.orEmpty()
        assertTrue("bundled icon themes: ${files.size}", files.size >= 14)
        for (file in files) {
            // 严格 Json 会因未知键 thumbnail_svg（预览缩略图，非模型字段）
            // 拒收全部 14 套：解码用宽容实例，与生产侧 IconThemeStore 同口径。
            val theme = JsonUtil.lenient.decodeFromString<HimeIconTheme>(file.readText())
            assertNull("${file.name}: ${theme.validate(slugs, known)}", theme.validate(slugs, known))
        }
    }

    private fun bundledIconThemesDir(): java.io.File {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = java.io.File(dir, "src/main/assets/skin/bundled/icon_themes")
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        throw IllegalStateException("bundled icon_themes dir not found")
    }

    @Test fun iconThemeSelectionStale_emptyAppliedTheme() {
        // 空主题覆盖全文后：包名对得上但图标为空，选中态失效，
        // 否则行上挂“已使用”且无法重应用。
        assertTrue(iconThemeSelectionStale("wuti", HimeIconTheme(name = "wuti")))
        assertTrue(
            iconThemeSelectionStale(
                "wuti",
                HimeIconTheme(name = "other", icons = mapOf("toolbar.undo" to "x")),
            ),
        )
        assertTrue(iconThemeSelectionStale(null, valid()))
        assertFalse(
            iconThemeSelectionStale(
                "wuti",
                HimeIconTheme(name = "wuti", icons = mapOf("toolbar.undo" to "x")),
            ),
        )
    }

    @Test fun menuOverridesOf_mapsMenuIdsToThemeSlots() {
        // 展开菜单网格与工具栏条同口径接图标主题：菜单 id 经同义
        // 槽位取图（槽位名均为随包主题实测在位），无同义槽位的
        // 菜单项（预测／候选注释／性能）不硬映射、保持默认图标。
        val theme = HimeIconTheme(
            name = "t",
            icons = mapOf(
                "keys.emoji" to "emoji_img",
                "keys.symbols" to "symbol_img",
                "toolbar.clipboard" to "clip_img",
                "toolbar.cursor_move" to "cursor_img",
                "toolbar.theme" to "theme_img",
                "toolbar.reload_config" to "reload_img",
                "toolbar.rime_schema_menu" to "schema_img",
                "system.settings" to "settings_img",
                "system.voice_input" to "voice_img",
                "toolbar.chinese_conversion.traditional" to "trad_img",
                "keys.language_ascii" to "ascii_img",
                "keys.quickphrase" to "phrase_img",
            ),
        )
        assertEquals(
            mapOf(
                "emoji" to "emoji_img",
                "symbol" to "symbol_img",
                "clipboard" to "clip_img",
                "cursor" to "cursor_img",
                "theme" to "theme_img",
                "reload_engine" to "reload_img",
                "schema_settings" to "schema_img",
                "settings" to "settings_img",
                "voice" to "voice_img",
                "traditional_chinese" to "trad_img",
                "ascii_mode" to "ascii_img",
                "phrases" to "phrase_img",
            ),
            menuOverridesOf(theme),
        )
    }

    @Test fun menuOverridesOf_disabledCategoryFallsThrough() {
        // 分类禁用时该槽位不取用，继续找下一个候选（与工具栏同口径）。
        val theme = HimeIconTheme(
            name = "t",
            icons = mapOf(
                "toolbar.voice" to "toolbar_voice",
                "system.voice_input" to "system_voice",
            ),
            disabledCategories = setOf(HimeIconTheme.CATEGORY_TOOLBAR),
        )
        assertEquals(mapOf("voice" to "system_voice"), menuOverridesOf(theme))
    }

    @Test fun slotTables_matchBundledMeasuredSets() {
        // 词表与随包主题实测对齐：toolbar.* 29 槽、system.* 8 槽
        // 逐名一致（2026-12-13 实测），词表不再是过期子集。
        assertEquals(29, HimeIconTheme.TOOLBAR_SLOTS.size)
        assertTrue("toolbar.random_theme" in HimeIconTheme.TOOLBAR_SLOTS)
        assertEquals(8, HimeIconTheme.SYSTEM_SLOTS.size)
        assertTrue("toolbar.rime_schema_menu" in HimeIconTheme.TOOLBAR_SLOTS)
        assertTrue("toolbar.add_word" in HimeIconTheme.TOOLBAR_SLOTS)
        assertTrue("system.settings" in HimeIconTheme.SYSTEM_SLOTS)
        assertTrue("system.back" in HimeIconTheme.SYSTEM_SLOTS)
    }

    @Test fun fixedOverridesOf_mapsFixedSlots() {
        // 固定槽（左菜单／文本编辑返回／右收起）与中央池钮同走
        // 图标主题覆盖：主题里有 toolbar.more／system.back／
        // system.hide_keyboard 时三槽都取主题图，不再恒画内置图。
        val theme = HimeIconTheme(
            name = "t",
            icons = mapOf(
                "toolbar.more" to "menu_img",
                "system.back" to "back_img",
                "system.hide_keyboard" to "close_img",
                "toolbar.clipboard" to "clip_img",
            ),
        )
        assertEquals(
            mapOf(
                "menu" to "menu_img", "back" to "back_img",
                "close" to "close_img", "clipboard_pill" to "clip_img",
            ),
            fixedOverridesOf(theme),
        )
    }

    @Test fun fixedOverridesOf_disabledCategoriesFallBack() {
        // 分类禁用回落：toolbar 分类关 → 菜单槽消失；system 分类
        // 关 → 返回／收起槽消失（渲染器回落内置图，配置不删除）。
        val icons = mapOf(
            "toolbar.more" to "menu_img",
            "system.back" to "back_img",
            "system.hide_keyboard" to "close_img",
        )
        assertEquals(
            mapOf("back" to "back_img", "close" to "close_img"),
            fixedOverridesOf(
                HimeIconTheme(
                    name = "t", icons = icons,
                    disabledCategories = setOf(HimeIconTheme.CATEGORY_TOOLBAR),
                ),
            ),
        )
        assertEquals(
            mapOf("menu" to "menu_img"),
            fixedOverridesOf(
                HimeIconTheme(
                    name = "t", icons = icons,
                    disabledCategories = setOf(HimeIconTheme.CATEGORY_SYSTEM),
                ),
            ),
        )
    }

    @Test fun bundledIconThemes_toolbarSlotsComplete() {
        // 素材完整性守门：每套随包主题对工具栏默认构成
        // （左固定菜单＋中央默认五项＋右固定收起）与文本编辑
        // 返回，候选槽至少一槽在位且非空——缺槽即回落内置图，
        // 与两侧主题图混排（真机 .20 全选／复制／粘贴三钮）。
        val required = mapOf(
            "menu" to listOf("toolbar.more"),
            "emoji" to listOf("toolbar.emoji", "keys.emoji"),
            "select_all" to listOf("toolbar.select_all", "text_editor.select_all"),
            "copy" to listOf("toolbar.copy", "text_editor.copy"),
            "paste" to listOf("toolbar.paste", "text_editor.paste"),
            "clipboard" to listOf("toolbar.clipboard"),
            "back" to listOf("system.back"),
            "close" to listOf("system.hide_keyboard"),
            "traditional" to listOf(
                "toolbar.traditional_chinese",
                "toolbar.chinese_conversion.traditional",
            ),
            "simplified" to listOf("toolbar.chinese_conversion.simplified"),
            "add_phrase" to listOf("toolbar.add_word"),
        )
        val dir = bundledIconThemesDir()
        val files = dir.listFiles { f -> f.extension == "json" }?.sortedBy { it.name }.orEmpty()
        assertTrue("bundled icon themes: ${files.size}", files.size >= 14)
        val missing = mutableListOf<String>()
        for (file in files) {
            val theme = JsonUtil.lenient.decodeFromString<HimeIconTheme>(file.readText())
            for ((id, slots) in required) {
                if (slots.none { theme.icons[it]?.isNotBlank() == true }) {
                    missing += "${file.name}:$id"
                }
            }
        }
        assertEquals("missing toolbar slots", emptyList<String>(), missing)
    }

    @Test fun toolbarOverridesOf_jsToolsNotShadowedByMore() {
        // more 已归左固定菜单槽：command_panel 钮取 js_tools，
        // 不再被 toolbar.more 恒遮蔽。
        val theme = HimeIconTheme(
            name = "t",
            icons = mapOf(
                "toolbar.more" to "more_img",
                "toolbar.js_tools" to "js_img",
            ),
        )
        assertEquals("js_img", toolbarOverridesOf(theme)["command_panel"])
        assertEquals("more_img", fixedOverridesOf(theme)["menu"])
    }

    @Test fun menuOverridesOf_settingsNotShadowedBySystemSettings() {
        // 设置钮开主设置页：settings_global 优先，
        // system.settings 不再恒遮两 toolbar 设置槽。
        val theme = HimeIconTheme(
            name = "t",
            icons = mapOf(
                "system.settings" to "sys_img",
                "toolbar.settings_ime" to "ime_img",
                "toolbar.settings_global" to "global_img",
            ),
        )
        assertEquals("global_img", menuOverridesOf(theme)["settings"])
        val noGlobal = theme.copy(
            icons = theme.icons - "toolbar.settings_global",
        )
        assertEquals("ime_img", menuOverridesOf(noGlobal)["settings"])
    }

    @Test fun menuOverridesOf_languageSwitchFallbackForAsciiMode() {
        // 同义错位修正：无 language_switch_ascii 的主题，
        // ascii_mode 回落 toolbar.language_switch 不回落内置图。
        val theme = HimeIconTheme(
            name = "t",
            icons = mapOf("toolbar.language_switch" to "lang_img"),
        )
        assertEquals("lang_img", menuOverridesOf(theme)["ascii_mode"])
    }

    @Test fun overridesOf_traditionalStateIcon() {
        // 简繁状态换图：繁体态取 traditional 槽、简体态取
        // simplified 槽；工具栏覆盖附带另一态 alt 供翻转重建。
        val theme = HimeIconTheme(
            name = "t",
            icons = mapOf(
                "toolbar.chinese_conversion.traditional" to "trad_img",
                "toolbar.chinese_conversion.simplified" to "simp_img",
            ),
        )
        assertEquals(
            "trad_img",
            toolbarOverridesOf(theme, traditionalEnabled = true)["traditional_chinese"],
        )
        assertEquals(
            "simp_img",
            toolbarOverridesOf(theme, traditionalEnabled = true)["traditional_chinese_alt"],
        )
        assertEquals(
            "simp_img",
            toolbarOverridesOf(theme, traditionalEnabled = false)["traditional_chinese"],
        )
        assertEquals(
            "trad_img",
            menuOverridesOf(theme, traditionalEnabled = true)["traditional_chinese"],
        )
        assertEquals(
            "simp_img",
            menuOverridesOf(theme, traditionalEnabled = false)["traditional_chinese"],
        )
    }
}
