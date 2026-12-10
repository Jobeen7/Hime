// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * E3 批删除守门测试（SchemeDirImport 整文件删除）：
 * 生产零调用（仅 SchemeToolDirImportTest 调用），无调用方设计——
 * 接线是新功能工作（须有明确调用方设计），按任务书定夺删除整文件
 * （含其 copyTree；D 批 E-NEW-2 已把共用 copySchemeTree 抽到
 * SchemeBackups.kt，本文件删后共用实现仍在备份路使用）。
 * 注意：D 批 #338 的 SchemeCopyTreeSkipTest 用 importAsPackage 验
 * 导入侧跳过谓词——两批合入时该测试的导入半边须随删除一并去掉
 * （见 PR 正文合入注意）；共用 copySchemeTree 本身保留。
 */
class AuditFixBatchE3DeletionsTest {

    private fun projectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main").isDirectory) return dir
            dir = dir.parentFile
        }
        error("找不到项目根（user.dir=${System.getProperty("user.dir")}）")
    }

    private fun ktFilesUnder(relative: String): List<File> {
        val root = File(projectRoot(), relative)
        return root.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList()
    }

    @Test
    fun schemeDirImport_zeroReferences() {
        val hits = mutableListOf<String>()
        for (relative in listOf("app/src/main", "app/src/test")) {
            for (file in ktFilesUnder(relative)) {
                if (file.name == "AuditFixBatchE3DeletionsTest.kt") continue
                val text = file.readText()
                if ("SchemeDirImport" in text || "importAsPackage" in text) {
                    hits += "$relative/${file.name}"
                }
            }
        }
        assertTrue("SchemeDirImport 仍有引用：$hits", hits.isEmpty())
    }

    @Test
    fun schemeDirImport_filesGone() {
        val root = projectRoot()
        assertFalse(File(root, "app/src/main/java/com/jobeen/hime/data/scheme/SchemeDirImport.kt").exists())
        assertFalse(File(root, "app/src/test/java/com/jobeen/hime/SchemeToolDirImportTest.kt").exists())
    }

    @Test
    fun sharedCopySchemeTree_survivesInSchemeBackups() {
        // 删的是未接线调用方，不是共用实现：备份路仍用它。
        // 名称双态：staging 基底叫 copyTree；D 批 #338（E-NEW-2）抽为
        // 共用的 copySchemeTree——两名任一在即通过，合入顺序无关。
        val text = File(
            projectRoot(),
            "app/src/main/java/com/jobeen/hime/data/scheme/SchemeBackups.kt",
        ).readText()
        assertTrue(text.contains("copyTree") || text.contains("copySchemeTree"))
    }
}
