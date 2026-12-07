// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.model

import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.symbol.SymbolItem
import com.jobeen.hime.skin.symbol.SymbolItemActionResolver
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 皮肤格式文档计数护栏（第五遍 G6-P2-A / G6-P3-E 防复发）。
 *
 * `docs/skin-format-v3.md` §3 白名单的标题、正文、三组计数必须与
 * `SkinActions.kt` 的 `WhitelistAction` 枚举一致（81/82/79 三处
 * 打架的事靠本测试拦下）；§2 顶层键表反引号 76 处、唯一键 75 个
 *（`floatingFallbackPosition` 在废弃注里重现一次）。文档改计数
 * 不改代码、或改枚举不改文档，都会在这里失败。复核口径：
 * 白名单按 `formatName` 集合比对（不只比总数），§2 按表内反引号数。
 * §3.1 的 `switch_layout` 合法目标与 §2 的 `layoutId` 取值须与
 * `LAYOUT_TARGETS`（出厂八布局）集合一致（第六遍 G6-P3-B 防复发；
 * 注意与 `KeyIds.kt` 的“六布局”区分：后者是 6 组可覆写键 ID，
 * 正确，不在本护栏内）。§8 的具名动作须逐个在
 * `SymbolItemActionResolver.resolve` 里有分支（第六遍 G6-P3-A
 * 防复发：文档列出而代码无分支的动作点按无反应）。
 */
class SkinFormatDocTest {

    @Test fun whitelistCountsMatchCode() {
        val doc = readDoc()
        val codeNames = WhitelistAction.entries.map { it.formatName }.toSet()
        assertEquals("白名单枚举数", 79, codeNames.size)

        val title = Regex("""动作白名单（(\d+) 个）""").find(doc)?.groupValues?.get(1)
        assertEquals("§3 标题计数", "79", title)
        val body = Regex("""共 \*\*(\d+) 个\*\*""").find(doc)?.groupValues?.get(1)
        assertEquals("§3 正文计数", "79", body)

        val section3 = doc.substringAfter("## 3.").substringBefore("## 4.")
        val groups = mapOf(
            "3.1" to 39,
            "3.2" to 34,
            "3.3" to 6,
        )
        val docNames = mutableSetOf<String>()
        for ((group, expected) in groups) {
            // 先跳过 "### 3.x …" 标题行本身（3.2 标题含反引号 `#`，不计入名单）。
            val part = section3.substringAfter("### $group").substringAfter("\n").substringBefore("###").substringBefore("\n\n- ")
            val names = Regex("`([^`]+)`").findAll(part).map { it.groupValues[1] }.toList()
            assertEquals("§$group 计数", expected, names.size)
            docNames += names
        }
        assertEquals("文档白名单与代码枚举差集", emptySet<String>(), codeNames - docNames)
        assertEquals("代码枚举与文档白名单差集", emptySet<String>(), docNames - codeNames)
    }

    @Test fun topLevelKeysCountMatchesTable() {
        val doc = readDoc()
        val section2 = doc.substringAfter("## 2.").substringBefore("## 3.")
        val rows = section2.lines().filter { it.startsWith("|") }.drop(2)
        val keys = rows.flatMap { Regex("`([^`]+)`").findAll(it).map { m -> m.groupValues[1] } }
        assertEquals("§2 表内反引号数", 76, keys.size)
        assertEquals("§2 唯一顶层键数", 75, keys.toSet().size)
        assertTrue("§2 标题须写 75 个", section2.trimStart().startsWith("顶层键（75 个）"))
    }

    @Test fun layoutTargetsMatchCode() {
        val doc = readDoc()
        val section31 = doc.substringAfter("### 3.1").substringBefore("### 3.2")
        val targetLine = section31.lines().firstOrNull {
            it.contains("switch_layout") && it.contains("合法目标")
        } ?: throw AssertionError("§3.1 找不到 switch_layout 合法目标行")
        assertTrue("§3.1 须写出厂八布局", targetLine.contains("出厂八布局"))
        val docTargets = Regex("`([^`]+)`").findAll(targetLine).map { it.groupValues[1] }
            .filter { it != "switch_layout" && it != "custom:<layoutId>" }.toSet()
        assertEquals("代码 LAYOUT_TARGETS 与文档目标差集", emptySet<String>(), WhitelistAction.LAYOUT_TARGETS - docTargets)
        assertEquals("文档目标与代码 LAYOUT_TARGETS 差集", emptySet<String>(), docTargets - WhitelistAction.LAYOUT_TARGETS)
        val layoutIdLine = doc.lines().firstOrNull { it.contains("layoutId` 取值见") }
            ?: throw AssertionError("§2 找不到 layoutId 取值行")
        assertTrue("§2 layoutId 行须写出厂八布局", layoutIdLine.contains("出厂八布局"))
    }

    @Test fun section8ActionsMatchResolver() {
        val doc = readDoc()
        val section8 = doc.substringAfter("## 8.").substringBefore("## 9.")
        assertTrue("§8 须写 35 个具名动作", section8.contains("共 35 个具名动作"))
        assertFalse("§8 不得再列无分支的 #toggleScriptView", section8.contains("#toggleScriptView"))
        val rows = section8.lines().filter { it.startsWith("| `") }
        val docActions = rows.flatMap { row ->
            val firstCell = row.split("|").getOrNull(1) ?: ""
            Regex("`([^`]+)`").findAll(firstCell).map { it.groupValues[1] }
        }.toSet()
        assertEquals("§8 具名动作数", 35, docActions.size)
        for (action in docActions) {
            val resolved = SymbolItemActionResolver.resolve(SymbolItem.LabelActionStyle("x", action))
            assertTrue("§8 动作 $action 在 resolve 里无分支（点按无反应）", resolved != KeyboardAction.NoOpAction)
        }
        // 已删的 #toggleScriptView 仍走未知 # 默认（删项是文档修正，不是行为改动）。
        val dead = SymbolItemActionResolver.resolve(SymbolItem.LabelActionStyle("x", "#toggleScriptView"))
        assertEquals("已删的 #toggleScriptView 须走未知 # 默认", KeyboardAction.NoOpAction, dead)
    }

    @Test fun noFictionalValidatorAuthority() {
        val doc = readDoc()
        assertFalse("文档不得再称 SkinValidator.kt 为权威来源", doc.contains("权威来源是 `app/src/main/java/com/jobeen/hime/skin/model/SkinValidator.kt`"))
        assertFalse("文档不得再引不存在的 SkinKeyModel.kt 枚举", doc.contains("`SkinKeyModel.kt` 的 `WhitelistAction`"))
        assertFalse("文档不得再写虚构拒绝串", doc.contains("format_version_unsupported"))
        assertFalse("文档不得再写虚构的 readTopLevel 机制", doc.contains("readTopLevel"))
    }

    private fun readDoc(): String {
        val root = resolveRepoRoot()
        val doc = File(root, "docs/skin-format-v3.md")
        assertTrue("找不到 docs/skin-format-v3.md（root=$root）", doc.isFile)
        return doc.readText()
    }

    private fun resolveRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "docs/skin-format-v3.md").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到仓库根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
