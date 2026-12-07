// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * EXT-P2-2 回归：AI 设置页首次使用一次性确认（只弹一次）。
 * 先例是第四轮 P1-3 在线翻译一次性提示（AssistantPrefs 里的
 * translate_online_notice_shown 旗标＋只读一次＋点“知道了”记旗标）；
 * 本项在 AI 设置页同款做法：AiPrefs 旗标、首次进页弹确认框、
 * 确认／关闭都记旗标、此后不再弹。Compose 接线本身不在 JVM 单测
 * 范围，以源码扫描断言（与 RotationDraftStateTest 同款）。
 */
class ExtP2FirstUseConfirmTest {

    @Test
    fun aiPrefsExposesFirstUseConfirmFlag() {
        val source = readMain("data/ai/AiPrefs.kt")
        assertTrue("须有已确认读取口", source.contains("isAiFirstUseConfirmShown"))
        assertTrue("须有已确认写入口", source.contains("setAiFirstUseConfirmShown"))
        assertTrue("旗标须存 ai_prefs", source.contains("aiFirstUseConfirmShown"))
    }

    @Test
    fun aiSettingsScreenShowsConfirmOnlyOnFirstUse() {
        val source = readMain("ui/screen/AiSettingsScreen.kt")
        // 初次可见态取自持久旗标的反值（非写死 true），否则每次进页都弹。
        assertTrue(
            "首次确认只在旗标未置时弹",
            source.contains("!AiPrefs.isAiFirstUseConfirmShown(context)"),
        )
        // 确认与关闭共用同一收口：记旗标＋关框；只弹一次就靠它。
        assertTrue("关闭路径须记旗标", source.contains("dismissFirstUseConfirm()"))
        val dismissCalls = "dismissFirstUseConfirm\\(\\)".toRegex().findAll(source).count()
        assertTrue("确认与关闭两路都须走收口（定义＋2 处调用）", dismissCalls >= 3)
        assertTrue("确认框标题须走资源串", source.contains("R.string.ai_first_use_confirm_title"))
        assertTrue("确认框正文须走资源串", source.contains("R.string.ai_first_use_confirm_text"))
        assertTrue("确认按钮须走资源串", source.contains("R.string.ai_first_use_confirm_ok"))
    }

    @Test
    fun firstUseConfirmStringsExistInZhAndEn() {
        for (key in listOf(
            "ai_first_use_confirm_title",
            "ai_first_use_confirm_text",
            "ai_first_use_confirm_ok",
        )) {
            assertTrue("缺中文文案：$key", stringsXml().contains("name=\"$key\""))
            assertTrue("缺英文翻译：$key", stringsEnXml().contains("name=\"$key\""))
        }
    }

    private fun readMain(rel: String): String {
        val root = resolveProjectRoot()
        val file = File(root, "src/main/java/com/jobeen/hime/$rel")
        assertTrue("找不到 $rel（root=$root）", file.isFile)
        return file.readText()
    }

    private fun stringsXml(): String = readRes("src/main/res/values/strings.xml")

    private fun stringsEnXml(): String = readRes("src/main/res/values-en/strings.xml")

    private fun readRes(rel: String): String {
        val root = resolveProjectRoot()
        val file = File(root, rel)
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
