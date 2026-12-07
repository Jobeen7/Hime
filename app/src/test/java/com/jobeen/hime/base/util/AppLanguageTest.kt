// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.util

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C10 应用语言切换单测：归一化纯函数 + 设置面英文覆盖回归。
 * 覆盖回归的口径：主设置页（MainScreen）、外观页（AppearanceScreen）、
 * 设置页共用组件（ScreenComponent、SettingsPage）与设置目录
 * （MainSettingsCatalog）引用的全部 R.string 键，必须在 values-en 有
 * 翻译；其余约 1500 键（键盘／方案／语音／AI 等）暂无翻译、回落中文，
 * 不在本测试口径内（见 values-en 头注）。
 */
class AppLanguageTest {

    @Test fun normalizeTagKeepsSupported() {
        assertEquals("", AppLanguage.normalizeTag(""))
        assertEquals("", AppLanguage.normalizeTag(null))
        assertEquals("zh-CN", AppLanguage.normalizeTag("zh-CN"))
        assertEquals("en", AppLanguage.normalizeTag("en"))
    }

    @Test fun normalizeTagFoldsRegionalVariants() {
        // 框架侧可能给带地区的 tag：按语种归一。
        assertEquals("en", AppLanguage.normalizeTag("en-US"))
        assertEquals("en", AppLanguage.normalizeTag("EN"))
        // 繁体暂无翻译，回落简体，不冒充已翻译。
        assertEquals("zh-CN", AppLanguage.normalizeTag("zh-TW"))
        assertEquals("zh-CN", AppLanguage.normalizeTag("zh-Hant-TW"))
    }

    @Test fun normalizeTagFallsBackForUnsupported() {
        assertEquals("", AppLanguage.normalizeTag("de"))
        assertEquals("", AppLanguage.normalizeTag("ja"))
        assertEquals("", AppLanguage.normalizeTag("not-a-language"))
    }

    @Test fun localeForTagMatchesNormalize() {
        assertNull(AppLanguage.localeForTag(""))
        assertNull(AppLanguage.localeForTag("de"))
        assertEquals("en", AppLanguage.localeForTag("en")?.language)
        assertEquals("zh", AppLanguage.localeForTag("zh-CN")?.language)
        assertEquals("en", AppLanguage.localeForTag("en-US")?.language)
    }

    @Test fun supportedTagsAreFollowSystemZhCnEnInOrder() {
        // 顺序即外观页弹窗顺序：跟随系统／简体中文／English。
        assertEquals(listOf("", "zh-CN", "en"), AppLanguage.supportedTags)
    }

    @Test fun settingsSurfaceCoveredByEnglish() {
        val root = resolveProjectRoot()
        val surfaceFiles = listOf(
            "src/main/java/com/jobeen/hime/ui/screen/MainScreen.kt",
            "src/main/java/com/jobeen/hime/ui/screen/AppearanceScreen.kt",
            "src/main/java/com/jobeen/hime/ui/screen/ScreenComponent.kt",
            "src/main/java/com/jobeen/hime/ui/screen/SettingsPage.kt",
            "src/main/java/com/jobeen/hime/ui/screen/MainSettingsCatalog.kt",
            // G3-N-P2-2：皮肤库页新增文案键同样须有英文（该页引用的键已全覆盖）。
            "src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt",
            // G3-P2-2：布局编辑页／取色器／符号板二级分类／语音页的
            // 硬编码文案抽资源后，同样须有英文；诊断文案来源文件
            // （布局 JSON／YAML／跨端）引用的格式串键亦然。
            "src/main/java/com/jobeen/hime/ui/screen/LayoutEditScreen.kt",
            "src/main/java/com/jobeen/hime/skin/editor/ThemeColorPicker.kt",
            "src/main/java/com/jobeen/hime/skin/symbol/SubClassifiedSymbols.kt",
            "src/main/java/com/jobeen/hime/ui/screen/VoiceSettingsScreen.kt",
            "src/main/java/com/jobeen/hime/skin/compat/LayoutModelJson.kt",
            "src/main/java/com/jobeen/hime/skin/compat/LayoutYamlCodec.kt",
            "src/main/java/com/jobeen/hime/skin/compat/CrossDeviceJson.kt",
            // EXT-P2-2：AI 设置页首次使用确认的新增文案键同样须有英文。
            "src/main/java/com/jobeen/hime/ui/screen/AiSettingsScreen.kt",
            // 第七遍 G3-P2-1～P2-5：性能页／开销模型／布局编辑动作名表／
            // 统计页／零散片段／诊断来源文件的文案键同样须有英文。
            "src/main/java/com/jobeen/hime/ui/screen/PerformanceSettingsScreen.kt",
            "src/main/java/com/jobeen/hime/data/merge/PerformanceCosts.kt",
            "src/main/java/com/jobeen/hime/ui/screen/InputStatsScreen.kt",
            "src/main/java/com/jobeen/hime/ui/screen/TranslationPacksScreen.kt",
            "src/main/java/com/jobeen/hime/ui/screen/VoiceAiSettingsScreen.kt",
            "src/main/java/com/jobeen/hime/ui/screen/KeyboardSettingsScreen.kt",
            "src/main/java/com/jobeen/hime/ui/settings/DictionaryLookupPanel.kt",
            "src/main/java/com/jobeen/hime/ui/screen/IconThemeEditorScreen.kt",
            "src/main/java/com/jobeen/hime/ui/screen/LayoutEditorScreen.kt",
            "src/main/java/com/jobeen/hime/skin/compat/LayoutYamlCodec.kt",
            "src/main/java/com/jobeen/hime/skin/layout/LayoutEditorValidator.kt",
            "src/main/java/com/jobeen/hime/skin/icon/HimeIconTheme.kt",
            "src/main/java/com/jobeen/hime/skin/icon/IconThemeQrCodec.kt",
            "src/main/java/com/jobeen/hime/skin/compat/CrossDeviceJson.kt",
            "src/main/java/com/jobeen/hime/skin/appearance/WallpaperPalette.kt",
            "src/main/java/com/jobeen/hime/ui/screen/AppearanceEditorScreen.kt",
            "src/main/java/com/jobeen/hime/skin/editor/ThemeEditorPreview.kt",
            "src/main/java/com/jobeen/hime/skin/compat/BdsSkinParser.kt",
            "src/main/java/com/jobeen/hime/skin/compat/AppearanceJsonReader.kt",
            "src/main/java/com/jobeen/hime/skin/compat/ThemeModelBuilder.kt",
            "src/main/java/com/jobeen/hime/skin/store/SkinImporter.kt",
        )
        val referenced = surfaceFiles.flatMap { rel ->
            val file = File(root, rel)
            assertTrue("找不到 $rel（root=$root）", file.isFile)
            // android.R.string.*（系统串，如 ok／cancel）不计入本仓英文覆盖。
            Regex("""(?<!android\.)R\.string\.([A-Za-z0-9_]+)""").findAll(file.readText())
                .map { it.groupValues[1] }
        }.toSet()
        assertTrue("设置面未引用任何文案键", referenced.isNotEmpty())

        val defaultKeys = mutableMapOf<String, String>()
        for (name in listOf("strings.xml", "strings_settings.xml", "strings_clipboard.xml",
            "strings_layout.xml", "strings_theme_pack.xml", "strings_userdict.xml",
            "layout_assistant_strings.xml")) {
            val file = File(root, "src/main/res/values/$name")
            assertTrue("找不到 values/$name", file.isFile)
            defaultKeys += parseStrings(file.readText())
        }
        val enKeys = mutableMapOf<String, String>()
        for (name in listOf("strings.xml", "strings_settings.xml", "strings_clipboard.xml",
            "strings_layout.xml", "strings_theme_pack.xml", "strings_userdict.xml",
            "layout_assistant_strings.xml")) {
            val file = File(root, "src/main/res/values-en/$name")
            if (!file.isFile) continue
            enKeys += parseStrings(file.readText())
        }
        assertTrue("values-en 下没有读到任何文案", enKeys.isNotEmpty())

        val missing = referenced.filter { it !in enKeys }.sorted()
        assertTrue("设置面缺英文翻译：$missing", missing.isEmpty())
        val orphans = enKeys.keys.filter { it !in defaultKeys }.sorted()
        assertTrue("values-en 有默认文案不存在的孤儿键：$orphans", orphans.isEmpty())
        // 格式参数必须与默认一致（否则运行时 Format 崩溃）。
        val badFormat = referenced.filter { key ->
            val def = defaultKeys[key] ?: return@filter false
            val en = enKeys[key] ?: return@filter false
            formatSpecs(def) != formatSpecs(en)
        }.sorted()
        assertTrue("英文翻译格式参数与默认不一致：$badFormat", badFormat.isEmpty())
    }

    private fun parseStrings(xml: String): Map<String, String> =
        Regex("""<string name="([^"]+)">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).associate { it.groupValues[1] to it.groupValues[2] }

    private fun formatSpecs(text: String): List<String> =
        Regex("""%(\d+\$)?[sdf]""").findAll(text).map { it.value }.toList()

    private fun resolveProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/values/strings.xml").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到模块根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
