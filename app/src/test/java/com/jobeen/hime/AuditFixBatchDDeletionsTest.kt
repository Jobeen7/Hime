// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D 批删除项零调用断言（工作单 §10：删除项补零调用断言进 CI）。
 *
 * 删掉的符号若被后人恢复引用，本测试即红（与 BackupKdfCopyTest
 * 同款源码树扫描口径，从工程根起步）。覆盖本批四项删除：
 * - L2：HardwareKeyboardDisplayState（整类 + 测试）；
 * - SK-N1：DerivedColors（整文件 + 测试；两套预计算 JSON 主题保留）；
 * - D5-N1：SharedLearnedLexicon（整文件 + 测试）；
 * - E-NEW-7(a)：IdsPrefs.setDataUrl/setDataSha256 +
 *   get/setLastSyncMs/get/setLastResult 及对应 key。
 * 保留项不在此断言：getDataUrl/getDataSha256（IdsReverseScreen 在读）。
 */
class AuditFixBatchDDeletionsTest {

    private val deletedSymbols = listOf(
        "HardwareKeyboardDisplayState",
        "DerivedColors",
        "SharedLearnedLexicon",
        "shared_learned_lexicon",
        "setDataUrl",
        "setDataSha256",
        "getLastSyncMs",
        "setLastSyncMs",
        "getLastResult",
        "setLastResult",
        "KEY_LAST_SYNC_MS",
        "KEY_LAST_RESULT",
    )

    @Test
    fun deletedSymbols_haveZeroReferencesInKotlinSources() {
        val root = resolveProjectRoot()
        // 本文件自身含符号表（断言数据，不是引用），排除在外。
        val sources = File(root, "src/main").walkTopDown()
            .filter { it.isFile && it.extension == "kt" } +
            File(root, "src/test").walkTopDown()
                .filter { it.isFile && it.extension == "kt" && it.name != "AuditFixBatchDDeletionsTest.kt" }
        val hits = mutableListOf<String>()
        for (file in sources) {
            val text = file.readText()
            for (symbol in deletedSymbols) {
                if (text.contains(symbol)) {
                    hits += "${file.relativeTo(root)}: $symbol"
                }
            }
        }
        assertTrue(
            "deleted symbols must have zero references, found: ${hits.take(10)}",
            hits.isEmpty(),
        )
    }

    private fun resolveProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/values/strings.xml").isFile) return dir
            dir = dir.parentFile
        }
        throw IllegalStateException("project root not found")
    }
}
