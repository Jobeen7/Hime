// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G3-P2-2 回归：派单所列中文硬编码须抽进 strings.xml（中英文两侧）。
 * 静态断言：所列中文串不得再以字面量出现在 UI 代码里（注释与布局
 * 内容除外——LayoutPackReader 键帽标签、YAML 注释模板不在本项口径内）。
 * 英文覆盖由 AppLanguageTest.settingsSurfaceCoveredByEnglish 兜底。
 */
class G3P2StringsTest {

    @Test
    fun layoutEditScreenHasNoHardcodedChineseLiterals() {
        val source = read("ui/screen/LayoutEditScreen.kt")
        for (literal in listOf(
            "\"无动作\"",
            "\"文字“",
            "\"选项 ",
            "\"片段\"",
            "\"切键盘 ",
            "\"组合／按键序列（原样保留）\"",
            "\"编辑按键\"",
            "\"编辑“",
            "\"当前动作是组合／按键序列",
            "\"已有自创布局：\"",
            "\"选项名\"",
            "\"片段模板\"",
            "\"键盘类型\"",
        )) {
            assertFalse("LayoutEditScreen 仍有中文硬编码：$literal", source.contains(literal))
        }
        assertTrue("describeAction 须走资源串", source.contains("R.string.layout_editor_action_none"))
        assertTrue("对话框标题须走资源串", source.contains("R.string.layout_editor_edit_key"))
    }

    @Test
    fun themeColorPickerHasNoHardcodedChineseLiterals() {
        val source = read("skin/editor/ThemeColorPicker.kt")
        assertFalse("取色器仍有中文硬编码：透明度", source.contains("\"透明度\""))
        assertFalse("取色器仍有中文硬编码：确定", source.contains("\"确定\""))
        assertFalse("取色器仍有中文硬编码：取消", source.contains("\"取消\""))
        assertTrue("透明度须走资源串", source.contains("R.string.theme_color_alpha"))
    }

    @Test
    fun subClassifiedSymbolsHasNoHardcodedAllLabel() {
        val source = read("skin/symbol/SubClassifiedSymbols.kt")
        assertFalse("二级分类“全部”须由调用方传资源串", source.contains("label = \"全部\""))
        assertTrue("fromSingleLevel 须接受调用方传入的全部标签", source.contains("allLabel"))
    }

    @Test
    fun voiceCorrectionExampleComesFromResources() {
        val source = read("ui/screen/VoiceSettingsScreen.kt")
        assertFalse("纠错示例须走资源串", source.contains("\"南崩 难绷"))
        assertTrue("纠错示例须走资源串", source.contains("R.string.voice_correction_example"))
    }

    // ---- 第七遍 G3-P2-1：性能页整页中文硬编码（红：基线两文件仍直存中文） ----
    @Test
    fun performanceScreenHasNoHardcodedChineseLiterals() {
        val screen = read("ui/screen/PerformanceSettingsScreen.kt")
        for (literal in listOf(
            "\"高配\"", "\"中配\"", "\"低配\"",
            "\"装饰特效和涟漪全开", "\"保留装饰特效", "\"关装饰特效和涟漪",
            "\"永不\"", " 分钟\"", "\"按本机配置选",
            "\"CPU 未测\"", "\"内存不到",
            "\"测试中…\"", "\"单线程 ", "\"双线程 ", "\"刚重测\"", "\"没重测：",
            "\"未测\"", " GB 内存\"", " 核\"", "\"最高 ", "\"配置未知\"",
            "\"省电模式开着", "\"没有额外开销\"", "总开销：\"",
            "\"（自定义）\"", "} 分\"",
        )) {
            assertFalse("性能页仍有中文硬编码：$literal", screen.contains(literal))
        }
        assertTrue("档位名须走资源串", screen.contains("R.string.perf_tier_high"))
    }

    @Test
    fun performanceCostsHasNoHardcodedChineseLiterals() {
        val source = read("data/merge/PerformanceCosts.kt")
        for (literal in listOf(
            "\"键盘装饰特效\"", "\"按键涟漪\"", "\"按键音效\"", "\"按键振动\"",
            "\"智能联想\"", "\"候选重排\"", "\"记录打字统计\"", "\"语音模型常驻\"",
            "\"语音模型常驻，多占数百 MB 内存\"",
            "\"每键约 +", "\"内存约 +", "\"性能开销（估算）\"", "\"当前总开销（估算）：",
        )) {
            assertFalse("PerformanceCosts 仍有中文硬编码：$literal", source.contains(literal))
        }
        assertTrue("开销项标题须走资源串", source.contains("R.string.perf_cost_decoration"))
    }

    // ---- 第七遍 G3-P2-2：LayoutEditScreen 动作名表仍硬编码（红） ----
    @Test
    fun layoutEditPickableCommandsComeFromResources() {
        val source = read("ui/screen/LayoutEditScreen.kt")
        for (literal in listOf(
            "\"退格\"", "\"空格\"", "\"回车\"", "\"大写锁定\"", "\"中英切换\"",
            "\"切换输入法\"", "\"收起键盘\"", "\"语音输入\"", "\"撤销\"", "\"重做\"",
            "\"清空\"", "\"光标左移\"", "\"光标右移\"", "\"切换方案\"", "\"方案选择\"",
            "\"切换布局\"", "\"切换方案（指定）\"", "\"直接上屏\"", "\"符号上屏\"",
            "\"打开链接\"", "\"目标布局（Qwerty", "\"方案 id\"", "\"链接（仅 http/https）\"",
            "\"宽度须在 (0, 1] 内\"",
        )) {
            assertFalse("动作名表仍有中文硬编码：$literal", source.contains(literal))
        }
        assertTrue("动作名须走资源串", source.contains("R.string.layout_editor_command_delete"))
        assertTrue("字段标签须走资源串", source.contains("R.string.layout_editor_value_target_layout"))
    }

    // ---- 第七遍 G3-P2-3：诊断文案结构化未收敛（红：各诊断文件仍直存中文） ----
    @Test
    fun yamlDiagnosticsAreStructured() {
        val source = read("skin/compat/LayoutYamlCodec.kt")
        // 旧站位（YamlIssue(null, "<中文>", …)）须清零；带模板的站位是
        // YamlIssue(null, "", R.string.…)，第二参为空串，不计入。
        val untemplated = Regex("YamlIssue\\(null, \"([^\"]*)\"").findAll(source)
            .filter { it.groupValues[1].isNotEmpty() }.toList()
        assertTrue("YamlIssue(null, 旧站位须清零：$untemplated", untemplated.isEmpty())
        for (literal in listOf(
            "\"布局文件超过 1MB\"", "\"YAML 根节点必须是映射\"", "\"缺少 preset_keyboards\"",
            "\"未找到可导入的自定义布局\"", "\"布局 id", "\"布局“", "按键宽度非法",
            "YAML 不支持 Tab 缩进", "缩进须为 2 的倍数", "\"文件为空\"",
            "缩进层级无法解析", "嵌套超过 ", "键“", "无法解析“",
            "不支持流式写法", "双引号未闭合", "单引号未闭合", "转义未闭合",
            "\\\\u 转义不完整", "\\\\u 转义非法", "不支持的转义 ",
            "\"请先选择要导出的布局\"", "\"导出内容超过 1MB",
        )) {
            assertFalse("YAML 诊断仍有中文硬编码：$literal", source.contains(literal))
        }
        assertTrue("YamlException 须带模板", source.contains("YamlException(R.string."))
    }

    @Test
    fun layoutValidatorDiagnosticsAreStructured() {
        val source = read("skin/layout/LayoutEditorValidator.kt")
        for (literal in listOf(
            "\"布局没有任何行\"", "\"布局高度 ", "没有任何按键",
            "与其它键重名", "键宽度 ", "未设置点按动作",
            "点按动作为空文字", "长按动作有 ", "跨行数 ", "行宽度和为 ",
        )) {
            assertFalse("校验诊断仍有中文硬编码：$literal", source.contains(literal))
        }
        assertTrue("校验问题须带模板", source.contains("R.string.layout_issue_"))
    }

    @Test
    fun layoutEditorScreenDiagnosticsAreStructured() {
        val source = read("ui/screen/LayoutEditorScreen.kt")
        for (literal in listOf(
            "\"导入失败\"", "\"导出失败\"", "\"布局文件不存在或已损坏\"",
            "\"无法写入所选文件\"", "\"无法读取所选文件\"",
            "\"不是有效的布局 JSON 文件\"", "\"布局保存失败",
            "\"未找到可导入的布局\"", "有 \${problems.size} 个问题未导入",
            "”保存失败",
        )) {
            assertFalse("编辑页诊断仍有中文硬编码：$literal", source.contains(literal))
        }
    }

    @Test
    fun iconThemeDiagnosticsAreStructured() {
        val theme = read("skin/icon/HimeIconTheme.kt")
        for (literal in listOf(
            "\"主题名为空\"", "\"主题名过长\"", "\"版本号非法\"", "\"桌面图标未知：",
            "\"图标映射过多\"", "\"未知图标槽位：", "\"图标值为空：", "\"图标值过长：",
            "\"键图标不在注册表：", "\"工具栏图标未知：", "\"系统图标值过长：",
        )) {
            assertFalse("图标主题校验仍有中文硬编码：$literal", theme.contains(literal))
        }
        val codec = read("skin/icon/IconThemeQrCodec.kt")
        for (literal in listOf(
            "\"二维码内容为空\"", "\"这是主题码，不是图标主题码\"", "\"不是图标主题码\"",
            "\"不支持的图标主题分享格式：", "\"图标主题内容无法解析：",
        )) {
            assertFalse("图标主题码仍有中文硬编码：$literal", codec.contains(literal))
        }
        assertTrue("图标主题诊断须带模板", codec.contains("IconThemeDiagException(R.string."))
    }

    @Test
    fun crossDeviceDiagnosticsAreStructured() {
        val source = read("skin/compat/CrossDeviceJson.kt")
        for (literal in listOf(
            "\"侧栏 ", "\"input.schemaID 为空，已忽略\"",
            "\"高度百分比是 Hime 自有字段，wire 文档不带\"",
            "\"横屏补丁声明是 Hime 自有字段，wire 文档不带\"",
            "无 wire 等价物，已回落为 label 文本",
        )) {
            assertFalse("跨端诊断仍有中文硬编码：$literal", source.contains(literal))
        }
        assertTrue("跨端诊断须走模板", source.contains("skin_issue_"))
    }

    @Test
    fun wallpaperDiagnosticsAreStructured() {
        val palette = read("skin/appearance/WallpaperPalette.kt")
        for (literal in listOf(
            "\"壁纸取色需要 Android 12 及以上\"",
            "\"系统未返回壁纸颜色：请先设置一张壁纸，或换一张静态壁纸再试\"",
            "\"系统壁纸色调读不到（设备未提供 Material You 色调资源）\"",
            "\"壁纸配色对比度不足：", "\" 缺角色\"", "\" 在 ", "\" 上对比度 ",
        )) {
            assertFalse("壁纸诊断仍有中文硬编码：$literal", palette.contains(literal))
        }
        val editor = read("ui/screen/AppearanceEditorScreen.kt")
        assertFalse("外观页不得重复写壁纸诊断文案", editor.contains("\"壁纸取色需要 Android 12 及以上\""))
        assertFalse("外观页不得重复写壁纸诊断文案", editor.contains("\"系统未返回壁纸颜色\""))
        assertFalse("外观页不得重复写壁纸诊断文案", editor.contains("\"系统壁纸色调读不到\""))
        assertFalse("外观页不得重复写壁纸诊断文案", editor.contains("\"壁纸配色对比度不足\""))
    }

    @Test
    fun themeEditorPreviewDiagnosticsAreStructured() {
        val source = read("skin/editor/ThemeEditorPreview.kt")
        assertFalse("预览诊断仍有中文硬编码", source.contains("键已被挤压"))
        assertFalse("预览诊断仍有中文硬编码", source.contains("预览绘制失败："))
    }

    @Test
    fun pendingSkinDiagnosticsAreStructured() {
        // 待核部分已核展示路径：BDS／外观 JSON／主题模型／导入器的问题
        // 经 SkinImporter.ImportResult.issues → MergedSections 展示；
        // SkinSnapshot.validate() 返回值在唯一调用处被丢弃，不展示，不做。
        val bds = read("skin/compat/BdsSkinParser.kt")
        for (literal in listOf(
            "\"Info.txt 缺失，名字回落为皮肤 id\"", "键盘尺寸无效",
            "\"图片引用不合法：", "\"已跳过无效切图：", "\"提取图片数超限，已截断\"",
            "\"缺少资源：", "\"图片无效：", "\"图片文件过大：", "\"图片单边超限：",
            "\"图片尺寸过大：", "\"提取图片总量超限，已截断\"", "\"图片名不合法：",
            "\"资产落盘失败：", "\"跨页切换键一期不支持：", "\"未映射的功能键：",
            "\"此皮肤暂不支持：缺少中文键盘布局\"", "\"无可用的竖屏布局变体\"",
            "布局有效按键不足",
        )) {
            assertFalse("BDS 诊断仍有中文硬编码：$literal", bds.contains(literal))
        }
        val reader = read("skin/compat/AppearanceJsonReader.kt")
        for (literal in listOf(
            "\"未知字段已丢弃", "\"双语 literal 的 asciiValue 一期不消费\"",
            "\"合并键 codes 一期不消费", "\"候选栏定义缺失，一期按默认候选栏\"",
            "\"图片背景一期只记引用，不解内嵌图数据\"", "缺少 value",
            "\"未知翻页目标：", "一期不支持，已落空操作", "\"未知动作种：",
        )) {
            assertFalse("外观 JSON 诊断仍有中文硬编码：$literal", reader.contains(literal))
        }
        val builder = read("skin/compat/ThemeModelBuilder.kt")
        for (literal in listOf(
            "\"合并键 << 不支持，已跳过\"", "\"未消费的顶层字段：",
            "个颜色别名未解析到十六进制值", "\"跨键盘切换键一期不支持：",
            "\"未映射的主题功能键：", "\"未映射的组合键：", "\"仅导入 ",
            "个键盘一期跳过",
        )) {
            assertFalse("主题模型诊断仍有中文硬编码：$literal", builder.contains(literal))
        }
        val importer = read("skin/store/SkinImporter.kt")
        for (literal in listOf(
            "\"文件为空\"", "\"文件过大（超过 256 MiB）\"",
            "\"无法识别的皮肤文件格式：", "\"暂存文件写入失败\"",
            "\"YAML 主题解析失败\"", "\"外观/布局 JSON 解码失败\"",
            "\"自有布局 JSON 解码失败\"", "\"外观已登记，尚无同 id 布局配对；导入同 id 布局后合并生效\"",
        )) {
            assertFalse("导入器诊断仍有中文硬编码：$literal", importer.contains(literal))
        }
        assertTrue("SkinIssue 须带模板", read("skin/model/SkinGeometry.kt").contains("@StringRes val template"))
    }

    // ---- 第七遍 G3-P2-4：统计页格式化文案硬编码（红） ----
    @Test
    fun inputStatsFormatHasNoHardcodedChineseLiterals() {
        val source = read("ui/screen/InputStatsFormat.kt")
        for (literal in listOf(
            "\"今日\"", "\"本周\"", "\"本月\"", "\"今年\"",
            "字／分钟", "\"已满级\"",
            "\"炼气期\"", "\"筑基期\"", "\"金丹期\"", "\"元婴期\"", "\"化神期\"",
            "\"Hime 输入统计\"", "\"段位：", "· 累计 ", "\"提交 ", "字 · 按键 ",
            "\"平均速度：\"", "\"最快速度：\"", "\"准确率（推断值）：\"",
            "\"分段：\"", "\"词长分布：", "单字 ", "双字词 ", "多字词 ",
            "\"误触率：\"", "\"键盘热力：\"", "暂无数据",
        )) {
            assertFalse("统计格式化仍有中文硬编码：$literal", source.contains(literal))
        }
    }

    // ---- 第七遍 G3-P2-5：零散硬编码片段（红） ----
    @Test
    fun scatteredFragmentsComeFromResources() {
        val packs = read("ui/screen/TranslationPacksScreen.kt")
        assertFalse("翻译包仍拼中文片段", packs.contains("约 \$routeSizeMb MB"))
        assertFalse("翻译包仍拼中文片段", packs.contains("经英语中转，需 2 个包"))
        assertTrue("翻译包须走格式串", packs.contains("R.string.translation_packs_route_size"))
        val voiceAi = read("ui/screen/VoiceAiSettingsScreen.kt")
        assertFalse("语音 AI 页仍拼中文片段", voiceAi.contains("（当前："))
        assertTrue("语音 AI 页须走格式串", voiceAi.contains("R.string.voice_ai_send_current"))
        val keyboard = read("ui/screen/KeyboardSettingsScreen.kt")
        assertFalse("键盘页仍拼中文片段", keyboard.contains("字/步"))
        assertTrue("键盘页须走格式串", keyboard.contains("R.string.gesture_slide_step_unit"))
        val lookup = read("ui/settings/DictionaryLookup.kt")
        assertFalse("查词仍直存中文来源名", lookup.contains("\"内置词库\""))
        assertFalse("查词仍直存中文来源名", lookup.contains("导入词库「"))
        val iconTheme = read("ui/screen/IconThemeEditorScreen.kt")
        assertFalse("图标主题仍直存中文默认名", iconTheme.contains("\"未命名 \$i\""))
        assertTrue("图标主题默认名须走格式串", iconTheme.contains("R.string.icon_theme_unnamed"))
    }

    // ---- 第七遍 G3-P3-4：未使用 import 36 处→实为 40 处（红：基线仍有死 import） ----
    @Test
    fun unusedImportsAreRemoved() {
        // 清单逐项核对：simple name 在 import 行外零出现（getValue/setValue 除外）。
        val cases = listOf(
            "skin/compat/CrossDeviceJson.kt" to "import kotlinx.serialization.json.JsonNull",
            "skin/compat/CustomLayoutReader.kt" to "import kotlinx.serialization.json.jsonArray",
            "skin/compat/CustomLayoutReader.kt" to "import kotlinx.serialization.json.jsonObject",
            "skin/compat/CustomLayoutReader.kt" to "import kotlinx.serialization.json.jsonPrimitive",
            "skin/compat/LayoutYamlCodec.kt" to "import kotlinx.serialization.json.jsonObject",
            "skin/pack/IconThemeRegistry.kt" to "import kotlinx.serialization.json.jsonPrimitive",
            "skin/pack/ThemePack.kt" to "import kotlinx.serialization.json.jsonPrimitive",
            "ui/BackupActivity.kt" to "import com.jobeen.hime.data.manager.KeyboardManager",
            "ui/SetupActivity.kt" to "import androidx.compose.runtime.remember",
            "ui/SetupActivity.kt" to "import com.jobeen.hime.data.manager.KeyboardManager",
            "ui/UserDictActivity.kt" to "import com.jobeen.hime.data.manager.KeyboardManager",
            "ui/screen/AboutScreen.kt" to "import androidx.compose.foundation.layout.width",
            "ui/screen/AiSettingsScreen.kt" to "import com.jobeen.hime.data.database.AIInstruction",
            "ui/screen/AppearanceScreen.kt" to "import androidx.compose.material3.Card",
            "ui/screen/AppearanceScreen.kt" to "import androidx.compose.ui.graphics.Color",
            "ui/screen/AppearanceScreen.kt" to "import android.content.Context",
            "ui/screen/AppearanceScreen.kt" to "import androidx.compose.ui.unit.sp",
            "ui/screen/BackupScreen.kt" to "import com.jobeen.hime.ui.theme.LocalMonetCardColor",
            "ui/screen/CloudVoicePluginsScreen.kt" to "import androidx.compose.material.icons.Icons",
            "ui/screen/CloudVoicePluginsScreen.kt" to "import androidx.compose.material3.Icon",
            "ui/screen/CloudVoicePluginsScreen.kt" to "import androidx.compose.material3.IconButton",
            "ui/screen/IconPickerDialog.kt" to "import com.jobeen.hime.ui.theme.LauncherIcon",
            "ui/screen/LogScreen.kt" to "import androidx.compose.foundation.layout.Row",
            "ui/screen/MainScreen.kt" to "import androidx.compose.ui.geometry.Rect",
            "ui/screen/MainScreen.kt" to "import androidx.compose.ui.graphics.painter.Painter",
            "ui/screen/MainScreen.kt" to "import androidx.compose.foundation.border",
            "ui/screen/MainScreen.kt" to "import androidx.compose.ui.draw.drawBehind",
            "ui/screen/MergedSections.kt" to "import kotlinx.coroutines.Dispatchers",
            "ui/screen/MergedSections.kt" to "import kotlinx.coroutines.withContext",
            "ui/screen/ScreenComponent.kt" to "import androidx.compose.animation.animateColorAsState",
            "ui/screen/ScreenComponent.kt" to "import androidx.compose.animation.core.Spring",
            "ui/screen/ScreenComponent.kt" to "import androidx.compose.animation.core.spring",
            "ui/screen/ScreenComponent.kt" to "import androidx.compose.foundation.layout.Arrangement",
            "ui/screen/ScreenComponent.kt" to "import androidx.compose.foundation.layout.fillMaxSize",
            "ui/screen/ScreenComponent.kt" to "import androidx.compose.material3.SliderDefaults",
            "ui/screen/ScreenComponent.kt" to "import androidx.compose.material3.SwitchDefaults",
            "ui/screen/ScreenComponent.kt" to "import com.jobeen.hime.data.keyboard.theme.KeyboardTheme",
            "ui/screen/ToolbarScreen.kt" to "import androidx.compose.material.icons.filled.Edit",
            "ui/screen/VoiceSettingsScreen.kt" to "import com.jobeen.hime.base.speech.AsrModelArch",
            "ui/screen/UserDictScreen.kt" to "import androidx.compose.runtime.remember",
        )
        for ((rel, importLine) in cases) {
            val source = read(rel)
            assertFalse("$rel 仍有死 import：$importLine", source.contains(importLine))
        }
    }

    // ---- 第七遍 G3-P3-5：FAB 展开后全屏关闭层无语义（红） ----
    @Test
    fun fabDismissLayerHasSemantics() {
        val source = read("ui/screen/MainScreen.kt")
        assertTrue("关闭层须有无障碍描述", source.contains("R.string.main_fab_dismiss"))
    }

    private fun read(rel: String): String {
        val root = resolveProjectRoot()
        val file = File(root, "src/main/java/com/jobeen/hime/$rel")
        assertTrue("找不到 $rel（root=$root）", file.isFile)
        return file.readText()
    }

    private fun resolveProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/values/strings.xml").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到模块根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
