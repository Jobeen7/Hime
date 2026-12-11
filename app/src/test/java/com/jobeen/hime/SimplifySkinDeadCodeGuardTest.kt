// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 精简可删批守门测试（C 批皮肤部分，2026-12-10；Lee 18:07/18:08 令：循环终结靠
 * 守门测试，不靠下一轮核查；开工单第 9 节）。
 *
 * 每项删除对应一条零调用断言：生产树与测试树内不得再出现被删符号。
 * 某项以后复活（重加函数、重加死字段），本测试在 CI 里直接红，不必等
 * 下一轮全仓核查才发现。扫描范围是 app/src（main + test）；本文件
 * 自身含针名字串，扫描时排除本文件。
 *
 * 先红后绿：本文件先于删除提交落地（基底上 19 条断言全红——每针在
 * 基底至少有一处命中）；删完后全绿。
 *
 * 不在本列：SK-D13（PerfMonitor.sampleMemory，归 D 批 SK-N5 接线）、
 * SK-D18（ThemeEditorState.resetToBaseline，归 B 批 M-U4 接线）。
 */
class SimplifySkinDeadCodeGuardTest {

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
        val self = File(root, "app/src/test/java/com/jobeen/hime/SimplifySkinDeadCodeGuardTest.kt")
        assertTrue("守门测试自身文件缺失", self.isFile)
        return self
    }

    @Test
    fun deletedSkinSymbols_haveZeroReferences() {
        val root = repoRoot()
        val self = guardSelf(root)
        val code = sourceFiles(root, "app/src/main", "app/src/test")
        // SK-D1 / SK-D2：SkinOverlayStore 死 API（恢复默认走 AppearanceStore.setActiveId(null)）
        assertZero("deleteOverlay", code, self)
        assertZero("overlayRevision", code, self)
        // SK-D3：CustomLayoutStore 写侧死函数（读侧 loadBackground 是活的，不动）
        assertZero("saveBackground", code, self)
        // SK-D4：DraftSkinRenderContext.colorCount（预览顶栏无调用点）
        assertZero("colorCount", code, self)
        // SK-D5：ThemeDraft.patchedLayout（活路是 SkinSnapshotStore.patchedKeyDefs）
        assertZero("patchedLayout", code, self)
        // SK-D6：HimeIconTheme.supportsTextInput
        assertZero("supportsTextInput", code, self)
        // SK-D7：SkinColorMode.toThemeMode（同一映射已由 AppAppearance.themeModeFor 直接写）
        assertZero("toThemeMode", code, self)
        // SK-D8：KeyboardTypes.TOOL（声明行本身即针；LAYOUT_SWITCH/RETURN_PATH/
        // FLOAT_PANEL 三个常量是活口，LayoutTypeRouting 在用，不 gate）
        assertZero("val TOOL: Set<String>", code, self)
        // SK-D9：LayoutPackStore.popupPreset 及只写不读的 loadedPopupPreset / LoadReport.popupKeys
        // （load() 内解析与 popup_missing_or_bad 缺失诊断保留，不 gate）
        assertZero("popupPreset", code, self)
        assertZero("loadedPopupPreset", code, self)
        // 裸名 popupKeys 不 gate：SymbolKeyboard 私有字段同名且是活路
        // （符号板弹窗提交），只守 LoadReport 的死字段不复活。
        assertZero("LoadReport.popupKeys", code, self)
        // SK-D10 / SK-D11：ThemePackStore 两个一行透传/零调用访问器
        assertZero("activeFamilyId", code, self)
        assertZero("familyForSkinId", code, self)
        // SK-D12 已复活，不 gate：E2 m-02 主题包/图标主题加载态以
        // ThemePackStore.isIconLoaded() 判断图标主题是否已加载，零调用前提
        // 不再成立；保留访问器与调用方，删除会使加载态无法区分未加载/空清单。
        // SK-D14：KeyActionMapping.T9_SYMBOLS_COLLECTION_DEFAULT（STABLE_ID 是活口，不 gate）
        assertZero("T9_SYMBOLS_COLLECTION_DEFAULT", code, self)
        // SK-D15：SkinSnapshotStore.snapshotForTest（测试实际用 setForTest）
        assertZero("snapshotForTest", code, self)
        // SK-D16 已复活，不 gate：B 批 M-R8 重加 SkinSnapshotFactory.invalidateAll，
        // M-I13 还原写盘后调它清全部快照缓存（BackupManager.applyPayload 皮肤段，
        // 接线守门 RestoreInvalidationWiringTest）；逐个 invalidate() 覆盖不了
        // 还原写盘的任意多主题，故全清是活口。复活决定见 #339 合入 reconciliations。
        // SK-D17：SkinColorResolver.resolveOr（一行 resolve(key) ?: fallback）
        assertZero("resolveOr", code, self)
        // SK-D19：SceneryBackgrounds.applyToStyle + ApplyResult（生产走预设 id 直接取 assetId；
        // SchemeToolApplier.ApplyResult 是另一个类，只 gate 限定名）
        assertZero("applyToStyle", code, self)
        assertZero("SceneryBackgrounds.ApplyResult", code, self)
    }
}
