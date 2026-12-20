// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SET-DUP-2 + SET-DUP-6 回归（去重修复批）：
 * RIME 页的“方案重置”行与“部署／同步”行已删——重置只留关于页签
 * （aa03d05 后 AboutScreen 行也删，单入口在 AboutTabContent），
 * 部署／同步只留主页 FAB。源码扫描口径，沿 BuiltinThemeScreenStringsTest
 * 既有做法：删掉的入口在代码与串值里均无残留，保留的入口仍在。
 */
class RimeScreenDedupTest {

    @Test fun rimeResetRowRemovedFromRimeScreen() {
        val source = read("src/main/java/com/jobeen/hime/ui/screen/RimeScreen.kt")
        assertFalse("RIME 页仍有“方案重置”行", source.contains("R.string.rime_reset)"))
        assertFalse("RIME 页 doReset 已无调用方，须删", source.contains("fun doReset()"))
        assertFalse("RIME 页重置确认框已无调用方，须删", source.contains("ResetConfirmDialogs("))
        assertFalse("RIME 页重置态已无调用方，须删", source.contains("resetStep"))
        assertFalse("RIME 页重置态已无调用方，须删", source.contains("resetting"))
    }

    @Test fun rimeDeploySyncRowsRemovedFromRimeScreen() {
        val source = read("src/main/java/com/jobeen/hime/ui/screen/RimeScreen.kt")
        assertFalse("RIME 页仍有“部署”行", source.contains("R.string.rime_deploy)"))
        assertFalse("RIME 页仍有“部署中”副标题", source.contains("R.string.rime_deploy_running)"))
        assertFalse("RIME 页仍有“同步”行", source.contains("R.string.rime_sync)"))
        assertFalse("RIME 页仍有“同步中”副标题", source.contains("R.string.rime_sync_running)"))
        assertFalse("RimeScreen 的 onDeploy 参数已无行内调用方，须删", source.contains("onDeploy"))
        assertFalse("RimeScreen 的 onSync 参数已无行内调用方，须删", source.contains("onSync"))
        assertFalse("RimeScreen 的 deployRunning 参数已无行内调用方，须删", source.contains("deployRunning"))
        assertFalse("RimeScreen 的 syncRunning 参数已无行内调用方，须删", source.contains("syncRunning"))
    }

    @Test fun removedStringsDeletedFromBothLocales() {
        for (locale in listOf("src/main/res/values/strings.xml", "src/main/res/values-en/strings.xml")) {
            val strings = read(locale)
            assertFalse("$locale 仍有 rime_reset", strings.contains("name=\"rime_reset\""))
            assertFalse("$locale 仍有 rime_deploy", strings.contains("name=\"rime_deploy\""))
            assertFalse("$locale 仍有 rime_deploy_running", strings.contains("name=\"rime_deploy_running\""))
            assertFalse("$locale 仍有 rime_sync", strings.contains("name=\"rime_sync\""))
            assertFalse("$locale 仍有 rime_sync_running", strings.contains("name=\"rime_sync_running\""))
        }
    }

    @Test fun aboutResetRetained() {
        // aa03d05 入口去重：重置单入口移到关于页签 AboutTabContent，
        // AboutScreen 的重置行已删（旧断言仍找 AboutScreen 行＝过时）。
        val tab = read("src/main/java/com/jobeen/hime/ui/screen/AboutTabContent.kt")
        assertTrue("关于页签重置行须保留", tab.contains("R.string.about_reset)"))
        assertTrue("关于页签重置动作须保留", tab.contains("AppReset.resetToInitialState"))
        assertTrue("关于页签重置确认框须保留", tab.contains("ResetConfirmDialogs("))
        val about = read("src/main/java/com/jobeen/hime/ui/screen/AboutScreen.kt")
        assertFalse("AboutScreen 重置行已去重删除，不得回来", about.contains("R.string.about_reset)"))
        val components = read("src/main/java/com/jobeen/hime/ui/screen/ScreenComponent.kt")
        assertTrue("共用确认框 ResetConfirmDialogs 须保留（关于页签仍用）", components.contains("fun ResetConfirmDialogs("))
    }

    @Test fun fabDeploySyncRetainedOnMainScreen() {
        val main = read("src/main/java/com/jobeen/hime/ui/MainActivity.kt")
        assertTrue("主页 FAB 部署入口须保留", main.contains("FabActions.deploy("))
        assertTrue("主页 FAB 同步入口须保留", main.contains("FabActions.sync("))
    }

    @Test fun rimeScreenRetainedRowsStillThere() {
        val source = read("src/main/java/com/jobeen/hime/ui/screen/RimeScreen.kt")
        assertTrue("RIME 页助手行须保留", source.contains("R.string.rime_assistant_title)"))
        assertTrue("RIME 页通知开关须保留", source.contains("R.string.rime_notice)"))
        assertTrue("RIME 页同步文件夹行须保留", source.contains("R.string.rime_sync_folder)"))
    }

    @Test fun rimeScreenCallersDropDeadArguments() {
        for (caller in listOf(
            "src/main/java/com/jobeen/hime/ui/SchemaSettingsActivity.kt",
        )) {
            val source = read(caller)
            assertFalse("$caller 仍传已删的 onDeploy", source.contains("onDeploy"))
            assertFalse("$caller 仍传已删的 onSync", source.contains("onSync"))
            assertFalse("$caller 仍传已删的 deployRunning", source.contains("deployRunning"))
            assertFalse("$caller 仍传已删的 syncRunning", source.contains("syncRunning"))
        }
    }

    private fun read(relative: String): String {
        val root = resolveModuleRoot()
        val file = File(root, relative)
        assertTrue("$relative not found under $root", file.isFile)
        return file.readText()
    }

    private fun resolveModuleRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/ui/screen/RimeScreen.kt").isFile) return dir
            dir = dir.parentFile
        }
        throw IllegalStateException("module root not found")
    }
}
