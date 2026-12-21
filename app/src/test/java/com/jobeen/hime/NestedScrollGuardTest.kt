// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 嵌套滚动守门（2026-12-12 诊断包闪退）：SettingsPageScaffold 内容区
 * 本身 verticalScroll，子页再 verticalScroll 且无高度上限即以无限高
 * 约束测量、直接闪退（方案工具实拍）。全仓 verticalScroll 文件逐个
 * 核过宿主（独立页根 / 对话框有界 / heightIn 上限 / 脚手架本体），
 * 名单外新增文件必须先核宿主再入名单，不许裸加。
 */
class NestedScrollGuardTest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "app/src/main").isDirectory) return current
            dir = current.parentFile
        }
        fail("找不到仓库根")
        error("unreachable")
    }

    @Test
    fun verticalScrollFiles_areAuditedHostsOnly() {
        val root = repoRoot()
        val main = File(root, "app/src/main/java")
        // 已核宿主：独立 Activity 页根自带滚动、对话框（有界窗口，
        // SettingsDialog 处 scrollable=false）、heightIn 上限、
        // 脚手架/弹窗本体、键盘面板弹窗（有界）。
        val audited = setOf(
            "AssistantConversationPanel.kt",
            "AssistantPanel.kt",
            "SetupActivity.kt",
            "AiEditPanel.kt",
            "AiThemeAssistantScreen.kt",
            "CloudVoicePluginsScreen.kt",
            "LayoutEditScreen.kt",
            "LicenseScreen.kt",
            "MainScreen.kt",
            "SchemaSettingsScreen.kt",
            "ScreenComponent.kt",
            "SettingsPage.kt",
            "ThemeEditorScreen.kt",
            "RimeFileBrowserScreen.kt",
            // E 组轮换池/Monet 映射对话框：滚动列均在 SettingsDialog
            // 内且 heightIn(max) 有界，非脚手架嵌套。
            "SkinRandomRotationSections.kt",
            // 词包选择在 scrollable=false 的 SettingsDialog 内，自有 480dp 上限。
            "PoetryScreen.kt",
        )
        val found = main.walkTopDown()
            .filter { it.extension == "kt" }
            .filter { file ->
                file.readLines().any { line ->
                    ".verticalScroll(" in line.substringBefore("//")
                }
            }
            .map { it.name }
            .toSet()
        val unaudited = found - audited
        assertTrue(
            "verticalScroll 出现在未核宿主的文件（嵌套滚动闪退风险）: $unaudited",
            unaudited.isEmpty(),
        )
    }

    @Test
    fun conversationPanel_scrollColumnIsHeightBounded() {
        // 对话面板会被塞进 SettingsPageScaffold 滚动内容区
        // （布局编辑助手页 / Rime 助手页）：消息列必须有高度上限，
        // 不能靠 weight 在无限高父容器里撑。
        val root = repoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/input/panel/AssistantConversationPanel.kt",
        )
        val text = file.readText()
        assertTrue(
            "AssistantConversationPanel 消息滚动列缺 heightIn 上限",
            "heightIn(max" in text,
        )
    }

    @Test
    fun poetryPackDialog_scrollColumnIsHeightBounded() {
        val allSource = File(
            repoRoot(),
            "app/src/main/java/com/jobeen/hime/ui/screen/PoetryScreen.kt",
        ).readText()
        val source = allSource.substringAfter("if (showPackDialog)")
        assertTrue("词包对话框不能再由宿主增加滚动", "scrollable = false" in source)
        assertTrue(
            "词包滚动列必须先限定高度再接 verticalScroll",
            Regex("heightIn\\(max = \\d+\\.dp\\)\\.verticalScroll\\(").containsMatchIn(source),
        )
        assertTrue("所有词包对话框关闭路径都必须刷新预览和启用数量", allSource.contains("val dismissPackDialog = {") &&
            allSource.contains("refresh++") &&
            Regex("onDismissRequest\\s*=\\s*dismissPackDialog").containsMatchIn(source) &&
            Regex("onClick\\s*=\\s*dismissPackDialog").containsMatchIn(source))
    }

    @Test
    fun keyboardWindow_frameProbeResetsOnVisibilityChange() {
        // 键盘窗口隐藏/切后台期间 Choreographer 停帧，恢复后首帧
        // 间隔含后台间隙：可见性变化必须重置帧锚点，
        // 否则 SLOW_FRAME 误报。
        val root = repoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/input/keyboard/window/KeyboardWindowView.kt",
        )
        val text = file.readText()
        assertTrue(
            "KeyboardWindowView 缺 onWindowVisibilityChanged 重置帧锚点",
            "onWindowVisibilityChanged" in text,
        )
    }
}
