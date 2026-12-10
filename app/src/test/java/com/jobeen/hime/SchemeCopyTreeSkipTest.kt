// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeBackups
import com.jobeen.hime.data.scheme.SchemeDirImport
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 守门测试（D 批 E-NEW-2）：两路共用同一 copyTree 实现，但跳过谓词不同——
 * 备份跳过 `.backup-*` + `.staging` + `build`，导入只跳过 `.backup-*`。
 * 谓词差异是口径，不是重复，合并后必须保持。
 */
class SchemeCopyTreeSkipTest {

    @Test
    fun import_keepsStagingAndBuild_backupSkipsThem() {
        val root = Files.createTempDirectory("copytree-skip").toFile()
        try {
            val src = File(root, "src").apply { mkdirs() }
            File(src, ".staging").mkdirs()
            File(src, ".staging/tmp.yaml").writeText("tmp")
            File(src, "build").mkdirs()
            File(src, "build/out.yaml").writeText("built")
            File(src, "a.yaml").writeText("a")
            // 导入：.staging 与 build 保留。
            val target = File(root, "pkg")
            assertTrue(SchemeDirImport.importAsPackage(src, target))
            assertTrue(File(target, ".staging/tmp.yaml").exists())
            assertTrue(File(target, "build/out.yaml").exists())
            // 备份：.staging 与 build 跳过。
            val backup = SchemeBackups.createBackup(src)
            assertTrue(backup != null)
            assertFalse(File(backup!!, ".staging").exists())
            assertFalse(File(backup, "build").exists())
            assertTrue(File(backup, "a.yaml").exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
