// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 精简可删批守门测试（C 批，2026-12-10；Lee 18:07/18:08 令：循环终结靠
 * 守门测试，不靠下一轮核查）。
 *
 * 每项删除对应一条零调用断言：生产树与测试树内不得再出现被删符号。
 * 某项以后复活（重加函数、重加死资产、重加死依赖），本测试在 CI 里
 * 直接红，不必等下一轮全仓核查才发现。扫描范围是 app/src（main +
 * test）与构建文件；本文件自身含针名字串，扫描时排除本文件。
 *
 * 注意：B-D5（assistants/rime/source-manifest.json）不在此列——复核
 * 时发现 RimeAssistantKnowledge 在运行时读它，证据不成立、未删。
 * B-D1/B-D2（未登记主题/图标主题）归 A 批，待其落地后由 A 批补
 * “磁盘文件与清单一致”守门测试。
 */
class SimplifyDeadCodeGuardTest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "app/src/main").isDirectory) return current
            dir = current.parentFile
        }
        fail("找不到仓库根（user.dir=${System.getProperty("user.dir")}）")
        error("unreachable")
    }

    private fun sourceFiles(root: File, vararg subtrees: String): List<File> {
        val out = mutableListOf<File>()
        for (sub in subtrees) {
            File(root, sub).walkTopDown()
                .filter { it.isFile && (it.extension in setOf("kt", "xml", "kts", "toml", "json")) }
                .forEach { out.add(it) }
        }
        return out
    }

    /** 在给定文件集内断言针名零命中；命中即报文件:行。 */
    private fun assertZero(needle: String, files: List<File>, self: File) {
        val hits = mutableListOf<String>()
        for (f in files) {
            if (f.canonicalPath == self.canonicalPath) continue
            f.readLines().forEachIndexed { idx, line ->
                if (needle in line) hits.add("${f.path}:${idx + 1}")
            }
        }
        assertTrue("死符号复活：$needle 仍有 ${hits.size} 处引用：${hits.take(5)}", hits.isEmpty())
    }

    private fun guardSelf(root: File): File {
        val self = File(root, "app/src/test/java/com/jobeen/hime/SimplifyDeadCodeGuardTest.kt")
        assertTrue("守门测试自身文件缺失", self.isFile)
        return self
    }

    @Test
    fun deletedSymbols_haveZeroReferences() {
        val root = repoRoot()
        val self = guardSelf(root)
        val code = sourceFiles(root, "app/src/main", "app/src/test")
        // 引擎
        assertZero("SchemeIdMap.resolve", code, self)
        assertZero("EngineDeployState.setRunning", code, self)
        // 键盘与输入 D1–D8（MIN_WIDTH_DP/MIN_WIDTH_PERCENT 与 halfWidth 是活口，不 gate）
        assertZero("FloatingSurface.elevationDp", code, self)
        assertZero("FloatingSurface.zOrderValid", code, self)
        assertZero("FloatingSurface.clampWidthPercent", code, self)
        assertZero("FloatingSurface.widthPercentForLayout", code, self)
        assertZero("FloatingSurface.minWidthPercentFor", code, self)
        assertZero("FloatingSurface.resizedPercent", code, self)
        assertZero("FloatingSurface.floatingScaleX", code, self)
        assertZero("FloatingSurface.floatingScaleY", code, self)
        assertZero("FloatingSurface.Layer", code, self)
        assertZero("PREEDIT_ELEVATION_DP", code, self)
        assertZero("POPUP_ELEVATION_DP", code, self)
        assertZero("KeyboardWindowGeometry.decide", code, self)
        assertZero("KeyboardWindowGeometry.needsRelayoutDuringDrag", code, self)
        assertZero("KeyboardWindowGeometry.floatingFrame", code, self)
        assertZero("KeyboardWindowGeometry.draggedFrame", code, self)
        assertZero("KeyboardWindowGeometry.cornerScaled", code, self)
        assertZero("KeyboardWindowGeometry.clampRotationDegrees", code, self)
        assertZero("KeyboardWindowGeometry.shouldSplit", code, self)
        assertZero("KeyboardWindowGeometry.splitFrames", code, self)
        assertZero("KeyboardWindowGeometry.WindowMode", code, self)
        assertZero("KeyboardWindowGeometry.Margins", code, self)
        assertZero("FoldKeyboardGeometry.centeredSides", code, self)
        assertZero("FoldKeyboardGeometry.gapAfterSides", code, self)
        assertZero("ToolbarToggleState.isToggle", code, self)
        assertZero("KeyIds.isRegistered", code, self)
        assertZero("peekCursor", code, self)
        assertZero("isContentScheme", code, self)
        assertZero("hStripView", code, self)
        assertZero("rebuildHorizontalStrip", code, self)
        // 设置/UI NEW-1/2/3/5
        assertZero("DictionaryActivity", code, self)
        // scheme_tool_title 已复活，不 gate：#340 三页挂接后为活串
        //（目录行 + 方案工具页标题共三处引用，#335 的删除已撤回）。
        assertZero("skin_switch_check", code, self)
        assertZero("SWITCH_SCALE", code, self)
        // 语音/AI VA-D1–D11（resolvePreset/onRecognized/installedBytes
        // 另有同名活函数，只 gate 限定名；AsrModelManager 透传同理）
        assertZero("VoiceModelCatalog.resolvePreset", code, self)
        assertZero("VoiceModelCatalog.shaMatches", code, self)
        assertZero("VoiceModelCatalog.safetyHint", code, self)
        assertZero("AsrLocalModelCatalog", code, self)
        assertZero("parseSearchResults", code, self)
        assertZero("hasAppliedProposal", code, self)
        assertZero("isFoxletEngine", code, self)
        assertZero("checkSensibilityValue", code, self)
        assertZero("PunctModel.summary", code, self)
        assertZero("PunctModel.installedBytes", code, self)
        assertZero("AsrModelManager.clearSelection", code, self)
        assertZero("AsrModelManager.uninstall", code, self)
        assertZero("AsrModelManager.isReady", code, self)
        // 基础 B-D6/B-D7/B-D8
        assertZero("hasEnoughSpace", code, self)
        assertZero("DownloadGuards.availableBytes", code, self)
        assertZero("AppLanguage.PREFERENCE_KEY", code, self)
        assertZero("AppLanguage.localeForTag", code, self)
        assertZero("EmailSuffixes.remainder", code, self)
        assertZero("PunctuationUtil.getPair", code, self)
        assertZero("PinYinUtil.t9Grouping", code, self)
        assertZero("UpdateApkNaming.localCacheFileName", code, self)
        assertZero("NotificationChannels.canPostNotifications", code, self)
        assertZero("ACTION_LANGUAGE_CHANGED", code, self)
        // AiEditSession.onRecognized：同名活函数在别处，只查本文件
        val session = File(root, "app/src/main/java/com/jobeen/hime/data/ai/edit/AiEditSession.kt")
        assertFalse(
            "死符号复活：AiEditSession.onRecognized",
            session.readText().contains("fun onRecognized("),
        )
    }

    @Test
    fun inMemoryMenuStore_absentFromMain() {
        // D9：InMemoryKeyboardMenuStore 只允许在测试源码集存在，生产树不得引用。
        val root = repoRoot()
        val self = guardSelf(root)
        val main = sourceFiles(root, "app/src/main")
        assertZero("InMemoryKeyboardMenuStore", main, self)
        val testCopy = File(
            root,
            "app/src/test/java/com/jobeen/hime/input/panel/menu/InMemoryKeyboardMenuStore.kt",
        )
        assertTrue("测试集内的 InMemoryKeyboardMenuStore 缺失", testCopy.isFile)
    }

    @Test
    fun deletedFiles_stayDeleted() {
        val root = repoRoot()
        // 企鹅布局资产已复活，不在本列：E2 m-9 已在 LayoutPackStore 登记
        // pack-qie 并由 LayoutPackTest 覆盖，未登记死资产的删除前提不再成立。
        val gone = listOf(
            "app/src/main/assets/skin/bundled/icon_png",
            "app/src/main/res/drawable-nodpi/skin_switch_check.png",
            "app/src/main/java/com/jobeen/hime/ui/DictionaryActivity.kt",
            "app/src/main/java/com/jobeen/hime/base/speech/AsrLocalModelCatalog.kt",
            "app/src/test/java/com/jobeen/hime/base/marisa/MarisaTrieTest.kt",
            "app/src/test/java/com/jobeen/hime/input/panel/toolbar/ToolbarToggleStateTest.kt",
        )
        for (rel in gone) {
            assertFalse("死文件复活：$rel", File(root, rel).exists())
        }
    }

    @Test
    fun materialDependency_presentOnlyForHct() {
        // rebase 跟进：B-D9 删 material 依赖的前提是“无人用 material”，#333
        // 合入后不成立——PerfPanelSupport 用 material 的 Hct 算菜单 tint。
        // 依赖保留，但只允许这一处用：主源码内 com.google.android.material
        // 的引用只能是 PerfPanelSupport 的 Hct import，其余复活即红。
        val root = repoRoot()
        val build = File(root, "app/build.gradle.kts").readText()
        assertTrue("material 依赖丢失：PerfPanelSupport 的 Hct 需要它", "implementation(libs.material)" in build)
        val versions = File(root, "gradle/libs.versions.toml").readText()
        assertTrue("material 版本条目丢失", "com.google.android.material:material" in versions)
        val main = sourceFiles(root, "app/src/main")
        val self = guardSelf(root)
        val hits = mutableListOf<String>()
        for (f in main) {
            if (f.canonicalPath == self.canonicalPath) continue
            f.readLines().forEachIndexed { idx, line ->
                if ("com.google.android.material" in line) hits.add("${f.path}:${idx + 1}")
            }
        }
        // 液态玻璃入树后 DockLens 同用 Hct 算透镜（与 PerfPanelSupport
        // 同一用途、同一依赖，不新增依赖）；ThemeColor 死代码已删
        // （深审修复批），引用只剩这两处。
        val allowed = listOf("PerfPanelSupport", "DockLens")
        assertTrue(
            "material 只能由 Hct 用途文件引用：$hits",
            hits.all { h -> allowed.any { it in h } } && hits.size == 2,
        )
    }

    @Test
    fun constraintlayoutVersion_staysPinned() {
        // B-D9 跟进：删 material 后一批 androidx 构件回落到旧版未校验版本，
        // CI 依赖校验失败。钉住基底已解析且已校验的版本（见 build.gradle.kts
        // 内 constraints 块注释）；删任一 pin 即复现该失败。
        val root = repoRoot()
        val build = File(root, "app/build.gradle.kts").readText()
        val pins = listOf(
            "androidx.constraintlayout:constraintlayout:2.2.1",
            "androidx.appcompat:appcompat:1.7.0",
            "androidx.appcompat:appcompat-resources:1.7.0",
            "androidx.customview:customview:1.2.0",
            "androidx.drawerlayout:drawerlayout:1.1.1",
            "androidx.dynamicanimation:dynamicanimation:1.1.0",
            "androidx.emoji2:emoji2:1.4.0",
            "androidx.emoji2:emoji2-views-helper:1.4.0",
            "androidx.fragment:fragment:1.5.4",
        )
        for (pin in pins) {
            assertTrue("版本约束丢失：$pin", pin in build)
        }
    }

    @Test
    fun appcompatDirectDependency_staysPresent() {
        // B-D9 跟进：主源码直接 import androidx.appcompat（ImeToastView 继承
        // AppCompatTextView、LauncherIconPainter 用 AppCompatResources），以前靠
        // material 传递带入编译类路径；删直引即复现 compileFullDebugKotlin
        // 48 个 Unresolved reference。直引不得删。
        val root = repoRoot()
        val build = File(root, "app/build.gradle.kts").readText()
        assertTrue("appcompat 直引丢失", "libs.androidx.appcompat" in build)
        val versions = File(root, "gradle/libs.versions.toml").readText()
        assertTrue("appcompat 目录条目丢失", "androidx.appcompat" in versions)
    }

    @Test
    fun verificationMetadata_coversAppcompatTransitives() {
        // B-D9 跟进：删 material 后 CI 在冷缓存上校验失败——appcompat 1.7.0
        // 要求的旧版 androidx 模块的 .module 校验和从未进元数据（基底 CI
        // 靠暖缓存蒙过去了）。以下 9 条是 Gradle --write-verification-metadata
        // 从官方 Google Maven 产物生成的条目；删任一条，冷缓存 CI 即复现失败。
        val root = repoRoot()
        val metadata = File(root, "gradle/verification-metadata.xml").readText()
        val components = listOf(
            "<component group=\"androidx.activity\" name=\"activity\" version=\"1.7.0\">",
            "<component group=\"androidx.annotation\" name=\"annotation\" version=\"1.3.0\">",
            "<component group=\"androidx.core\" name=\"core\" version=\"1.13.0\">",
            "<component group=\"androidx.lifecycle\" name=\"lifecycle-livedata-core\" version=\"2.5.1\">",
            "<component group=\"androidx.lifecycle\" name=\"lifecycle-process\" version=\"2.4.1\">",
            "<component group=\"androidx.lifecycle\" name=\"lifecycle-runtime\" version=\"2.6.1\">",
            "<component group=\"androidx.lifecycle\" name=\"lifecycle-viewmodel\" version=\"2.6.1\">",
            "<component group=\"androidx.lifecycle\" name=\"lifecycle-viewmodel-savedstate\" version=\"2.5.1\">",
            "<component group=\"androidx.profileinstaller\" name=\"profileinstaller\" version=\"1.3.1\">",
        )
        for (component in components) {
            assertTrue("校验元数据条目丢失：$component", component in metadata)
        }
    }

    @Test
    fun deletedManagerMembers_haveZeroAliasCalls() {
        // VA-D11 跟进：限定名针（AsrModelManager.isReady 等）拦不住别名调用，
        // F11VoiceListTest 曾以 manager.isReady(...) 漏网，CI 编译才红。
        // 测试里 manager 即 AsrModelManager，别名调用同样 gate。
        val root = repoRoot()
        val self = guardSelf(root)
        val code = sourceFiles(root, "app/src/main", "app/src/test")
        assertZero("manager.isReady(", code, self)
        assertZero("manager.clearSelection(", code, self)
        assertZero("manager.uninstall(", code, self)
    }
}
