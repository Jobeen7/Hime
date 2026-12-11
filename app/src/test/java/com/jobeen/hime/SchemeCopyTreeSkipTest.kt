// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeBackups
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 守门测试（D 批 E-NEW-2）：备份走共用 copySchemeTree，跳过
 * `.backup-*` + `.staging` + `build`。导入半边已随 #340 删除
 * 未接线目录导入类而去掉（导入只跳过 `.backup-*` 的谓词差异口径
 * 随导入路一起消失）；备份半边保留，谓词须保持。
 */
class SchemeCopyTreeSkipTest {

    @Test
    fun backup_skipsStagingAndBuild() {
        val root = Files.createTempDirectory("copytree-skip").toFile()
        try {
            val src = File(root, "src").apply { mkdirs() }
            File(src, ".staging").mkdirs()
            File(src, ".staging/tmp.yaml").writeText("tmp")
            File(src, "build").mkdirs()
            File(src, "build/out.yaml").writeText("built")
            File(src, "a.yaml").writeText("a")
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
