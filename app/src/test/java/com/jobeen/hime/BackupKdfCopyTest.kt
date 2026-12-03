// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S23：备份页文案不印 KDF 迭代次数。数字只活在常量
 * （BackupGcm.DEFAULT_ITERATIONS，BackupManager 引用同一常量）
 * 与备份文件头里；中英文 backup_intro 均不得出现迭代次数写法。
 */
class BackupKdfCopyTest {

    @Test fun backupIntroHasNoIterationCount() {
        val root = resolveProjectRoot()
        val zh = File(root, "src/main/res/values/strings.xml").readText()
        val en = File(root, "src/main/res/values-en/strings.xml").readText()
        for ((label, text) in listOf("zh" to zh, "en" to en)) {
            val intro = Regex("""<string name="backup_intro">(.*?)</string>""")
                .find(text)?.groupValues?.get(1)
            assertTrue("backup_intro missing in $label", intro != null)
            val value = intro!!
            assertFalse("backup_intro ($label) must not print iteration count", value.contains("万次"))
            assertFalse("backup_intro ($label) must not print iteration count", value.contains("200,000"))
            assertFalse("backup_intro ($label) must not print iteration count", value.contains("600,000"))
            assertFalse("backup_intro ($label) must not print iteration count", value.contains("iterations"))
        }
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
