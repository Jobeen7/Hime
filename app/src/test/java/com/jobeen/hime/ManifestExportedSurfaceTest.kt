// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * EXT-P1-1（外部核验 P1-5＋P2-3 同根）：主 Manifest 对外暴露面护栏。
 *
 * 基线 c894ad4b（v0.0.1.5）实测：全文 988 行，exported=true 共 49 项——
 * MainActivity（hime:// 深链）1 个、activity-alias 43 个（LauncherAlias＋
 * 42 个图标变体，仅风青启用）、签名权限保护的 ExternalActionActivity／
 * ExternalSpeechService、系统权限保护的 ImeInputMethodService／
 * QuickSyncTileService／AppFilesDocumentsProvider 各 1 个。逐项对照见
 * docs/manifest-exported-surface.md：49 项全部真需对外暴露，无一需改
 * exported=false 或加权限；故本测试锁死该暴露面——新增导出组件、删改
 * 权限保护、改动图标别名启用态都会红。
 *
 * 计数口径：activity-alias 按元素计 43 个（86 是开闭标签行数之和）；
 * .ui.*Activity 元素 50→34（762e1ceb 对照：实删 17 个，新增仅
 * FilesActivity，且 FilesActivity 为 exported=false）。
 *
 * 解析只用纯文本正则（与 OfflineFlavorTest 同款，不依赖 Android 框架），
 * 路径兼容两种单测工作目录（模块目录／仓库根）。
 */
class ManifestExportedSurfaceTest {
    private fun mainManifest(): File {
        val direct = File("src/main/AndroidManifest.xml")
        if (direct.isFile) return direct
        return File("app/src/main/AndroidManifest.xml")
    }

    /**
     * 解析全部组件开始标签，返回 (kind|name) -> (exported|enabled)。
     * 属性值里不含 '>'，[^>]* 足够；intent-filter 等子元素不在开始标签内。
     */
    private fun startTags(text: String): List<Pair<String, String>> {
        val tagPattern = Regex("<(activity-alias|activity|service|provider|receiver)\\b[^>]*>")
        val namePattern = Regex("android:name=\"([^\"]+)\"")
        val exportedPattern = Regex("android:exported=\"([^\"]+)\"")
        val enabledPattern = Regex("android:enabled=\"([^\"]+)\"")
        return tagPattern.findAll(text).map { match ->
            val tag = match.value
            val kind = match.groupValues[1]
            val name = namePattern.find(tag)?.groupValues?.get(1).orEmpty()
            val exported = exportedPattern.find(tag)?.groupValues?.get(1).orEmpty()
            val enabled = enabledPattern.find(tag)?.groupValues?.get(1).orEmpty()
            "$kind|$name" to "$exported|$enabled"
        }.toList()
    }

    private fun exportedNames(text: String): Set<String> =
        startTags(text)
            .filter { it.second.substringBefore('|') == "true" }
            .map { it.first.substringAfter('|') }
            .toSet()

    private val iconAliasSuffixes = listOf(
        "wbg_teal", "wbg_blue", "wbg_ruby", "wbg_orange",
        "tile_black", "tile_blue", "tile_cyan", "tile_lightblue",
        "tile_orange", "tile_red", "tile_violet", "tile_white",
        "tile_yellow", "tile_mint",
    )

    private fun expectedExported(): Set<String> {
        val names = mutableSetOf(
            ".ui.MainActivity",
            ".ui.ExternalActionActivity",
            ".ui.LauncherAlias",
            ".ui.AppFilesDocumentsProvider",
            ".input.ImeInputMethodService",
            ".base.speech.external.ExternalSpeechService",
            ".data.clipboard.sync.QuickSyncTileService",
        )
        for (form in listOf("yue", "feng", "xiang")) {
            for (suffix in iconAliasSuffixes) {
                names += ".ui.IconAlias_${form}_$suffix"
            }
        }
        return names
    }

    @Test fun exportedCountIs49() {
        val text = mainManifest().readText()
        assertEquals(49, Regex("android:exported=\"true\"").findAll(text).count())
        assertEquals(49, exportedNames(text).size)
    }

    @Test fun exportedSetMatchesAllowlist() {
        val text = mainManifest().readText()
        assertEquals(expectedExported(), exportedNames(text))
    }

    @Test fun launcherAliasesNeedExportButOnlyDefaultEnabled() {
        val text = mainManifest().readText()
        val aliases = startTags(text).filter { it.first.startsWith("activity-alias|") }
        assertEquals(43, aliases.size)
        // 43 个别名全部带 MAIN/LAUNCHER intent-filter：桌面启动器是外部调用方，
        // exported=true 是启动器能解析的前提（Android 文档 activity-alias 条）。
        assertEquals(43, Regex("android.intent.category.LAUNCHER").findAll(text).count())
        val enabled = aliases.filter { it.second.substringAfter('|') == "true" }
        assertEquals(listOf("activity-alias|.ui.IconAlias_feng_tile_cyan"), enabled.map { it.first })
        val launcher = aliases.single { it.first == "activity-alias|.ui.LauncherAlias" }
        assertEquals("false", launcher.second.substringAfter('|'))
    }

    @Test fun customPermissionsAreSignature() {
        val text = mainManifest().readText()
        for (permission in listOf(
            "\${applicationId}.permission.EXTERNAL_ACTION",
            "\${applicationId}.permission.EXTERNAL_SPEECH",
        )) {
            val block = Regex(
                "<permission\\s+android:name=\"${Regex.escape(permission)}\"\\s+android:protectionLevel=\"signature\"\\s*/>",
            )
            assertTrue("$permission 须为 signature 保护", block.containsMatchIn(text))
        }
    }

    @Test fun exportedComponentsCarryTheirPermission() {
        val text = mainManifest().readText()
        val expectations = mapOf(
            ".ui.ExternalActionActivity" to "\${applicationId}.permission.EXTERNAL_ACTION",
            ".base.speech.external.ExternalSpeechService" to "\${applicationId}.permission.EXTERNAL_SPEECH",
            ".input.ImeInputMethodService" to "android.permission.BIND_INPUT_METHOD",
            ".data.clipboard.sync.QuickSyncTileService" to "android.permission.BIND_QUICK_SETTINGS_TILE",
            ".ui.AppFilesDocumentsProvider" to "android.permission.MANAGE_DOCUMENTS",
        )
        for ((name, permission) in expectations) {
            val tag = Regex("<(activity|service|provider)\\b[^>]*android:name=\"${Regex.escape(name)}\"[^>]*>")
                .find(text)?.value
            assertTrue("$name 缺失", tag != null)
            assertTrue("$name 须带权限 $permission", tag!!.contains("android:permission=\"$permission\""))
            assertTrue("$name 须 exported=true", tag.contains("android:exported=\"true\""))
        }
    }

    @Test fun mainActivityKeepsHimeDeepLink() {
        val text = mainManifest().readText()
        assertTrue(text.contains("android:scheme=\"hime\""))
        assertTrue(text.contains("android:host=\"com.jobeen.hime\""))
        assertTrue(text.contains("android.intent.action.VIEW"))
        assertTrue(text.contains("android.intent.category.BROWSABLE"))
    }

    @Test fun internalActivitiesStayNonExported() {
        val text = mainManifest().readText()
        val activities = startTags(text).filter { it.first.startsWith("activity|") }
        val internal = activities.filter { it.first.substringAfter('|') !in expectedExported() }
        assertTrue("内部 Activity 须全部 exported=false，违规：$internal", internal.all {
            it.second.substringBefore('|') == "false"
        })
        // P2-3 新增的唯一 Activity：FilesActivity 不对外暴露。
        val files = activities.single { it.first == "activity|.ui.FilesActivity" }
        assertEquals("false", files.second.substringBefore('|'))
    }

    @Test fun migratedActivitiesAreGone() {
        val text = mainManifest().readText()
        // 762e1ceb→c894ad4b 实删的 17 个 Activity：类已删、Manifest 已无声明。
        val removed = listOf(
            ".ui.AddonSettingsActivity",
            ".ui.ClipExtractRulesActivity",
            ".ui.ClipboardSyncSettingsActivity",
            ".ui.ContactsSettingsActivity",
            ".ui.ExternalRimeDirActivity",
            ".ui.IconThemeActivity",
            ".ui.IdsReverseActivity",
            ".ui.JsToolbarPluginsActivity",
            ".ui.KeyboardThemeActivity",
            ".ui.LanguageLearningActivity",
            ".ui.MergedActivity",
            ".ui.NeuralRerankSettingsActivity",
            ".ui.PoetryActivity",
            ".ui.SchemeUpdateActivity",
            ".ui.SmartPredictionSettingsActivity",
            ".ui.SymbolBarSettingsActivity",
            ".ui.ThemeEditorActivity",
        )
        for (name in removed) {
            assertFalse("已迁移删除的 $name 不应再出现在 Manifest", text.contains("android:name=\"$name\""))
        }
    }

    @Test fun noExportedReceiver() {
        val text = mainManifest().readText()
        val receivers = startTags(text).filter { it.first.startsWith("receiver|") }
        assertTrue("receiver 不得对外暴露：$receivers", receivers.none {
            it.second.substringBefore('|') == "true"
        })
    }
}
