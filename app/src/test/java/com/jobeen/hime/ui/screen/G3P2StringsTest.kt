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
