// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第七遍 G1 修复守卫（G7-P1-1＋G7-P1-2＋G7-P3-2 的文件面断言）：
 * 纯文本正则，不依赖 Android 框架（与 ManifestExportedSurfaceTest 同口径），
 * 路径兼容两种单测工作目录（模块目录／仓库根）。
 */
class Review7G1SecTest {

    private fun repoFile(relative: String): File {
        for (candidate in listOf(File(relative), File("app/$relative"), File("../$relative"))) {
            if (candidate.isFile) return candidate
        }
        throw AssertionError("missing file: $relative")
    }

    private fun read(relative: String): String = repoFile(relative).readText()

    private val newKeys = listOf(
        "merged_external_token",
        "merged_external_token_hint",
        "merged_external_token_hint_empty",
        "merged_external_plaintext_warning",
        "merged_external_plaintext_confirm_title",
        "merged_external_plaintext_confirm_msg",
        "merged_external_plaintext_confirm_ok",
        "merged_endpoint_keystore_unavailable",
    )

    @Test
    fun backupRules_excludeMergePrefs() {
        // G7-P1-1：两份系统备份规则都排除 merge_prefs.xml（双保险）。
        val backupRules = read("app/src/main/res/xml/backup_rules.xml")
        assertTrue(backupRules.contains("<exclude domain=\"sharedpref\" path=\"merge_prefs.xml\" />"))
        val extractionRules = read("app/src/main/res/xml/data_extraction_rules.xml")
        // cloud-backup 与 device-transfer 两段都含。
        assertEquals(
            2,
            extractionRules.split("<exclude domain=\"sharedpref\" path=\"merge_prefs.xml\" />").size - 1,
        )
    }

    @Test
    fun backupManager_excludesExternalEndpointKeyOnCollectAndRestore() {
        // G7-P1-1：自有 .jbk 采集侧与还原侧都剔 merge_external_endpoint 键。
        val text = read("app/src/main/java/com/jobeen/hime/data/backup/BackupManager.kt")
        val condition = "key == MergePrefs.KEY_EXTERNAL_ENDPOINT"
        assertEquals(2, text.split(condition).size - 1)
        assertTrue(text.contains("name == MergeWiring.PREFS_NAME"))
    }

    @Test
    fun mergeWiring_snapshot_excludesExternalEndpointKey() {
        // G7-P1-1：合并偏好快照（本地文件）同样不写、不还原端点键。
        val text = read("app/src/main/java/com/jobeen/hime/data/merge/MergeWiring.kt")
        assertTrue(text.contains("KEY_EXTERNAL_ENDPOINT"))
        assertTrue(text.contains("filterKeys { it != MergePrefs.KEY_EXTERNAL_ENDPOINT }"))
    }

    @Test
    fun privacy_disclosesExternalEngine_asFifthCategory() {
        // G7-P1-2：PRIVACY.md“四类”→“五类”，联网对象含外部引擎明文行。
        val text = read("PRIVACY.md")
        assertTrue(text.contains("例外只有五类"))
        assertTrue(text.contains("外部引擎"))
        assertTrue(text.contains("明文"))
        assertTrue(text.contains("无 TLS"))
        assertFalse(text.contains("例外只有四类"))
    }

    @Test
    fun strings_noLongerClaimCodecEchoOnly() {
        // G7-P1-2：外部引擎失实文案（“仅编解码回显”“未接入输入路径”）已改。
        // 只断言外部引擎相关键：merged_script_sub 的“未接入输入路径”是脚本
        // 执行器的真实状态（另一功能），不在本项范围内。
        val externalKeys = listOf(
            "merged_external_sub",
            "merged_external_note",
            "merged_external_input_hint",
            "merged_external_endpoint_hint",
            "merged_endpoint_note",
        )
        val zh = read("app/src/main/res/values/strings.xml")
        val en = read("app/src/main/res/values-en/strings.xml")
        for (key in externalKeys) {
            val zhValue = stringValue(zh, key)
            val enValue = stringValue(en, key)
            assertFalse("$key zh", zhValue.contains("未接入输入路径"))
            assertFalse("$key zh", zhValue.contains("仅编解码回显"))
            assertFalse("$key en", enValue.contains("not wired into the input path"))
            assertFalse("$key en", enValue.contains("codec echo only"))
        }
    }

    private fun stringValue(xml: String, key: String): String {
        val match = Regex("<string name=\"$key\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .find(xml) ?: throw AssertionError("missing string $key")
        return match.groupValues[1]
    }

    @Test
    fun strings_newExternalKeys_existInBothLanguages() {
        // G7-P1-2＋G7-P3-1：7 个新键 zh/en 成对存在。
        val zh = read("app/src/main/res/values/strings.xml")
        val en = read("app/src/main/res/values-en/strings.xml")
        for (key in newKeys) {
            assertTrue("zh missing $key", zh.contains("<string name=\"$key\">"))
            assertTrue("en missing $key", en.contains("<string name=\"$key\">"))
        }
    }

    @Test
    fun engineSocket_loopbackOnly_guardInPlace() {
        // G7-P3-2：TcpConnector 与 Client 入口先验仅回环。
        val text = read("app/src/main/java/com/jobeen/hime/data/merge/EngineSocket.kt")
        assertTrue(text.contains("fun isLoopbackHost"))
        assertTrue(text.contains("engine_connect_non_loopback"))
    }
}
