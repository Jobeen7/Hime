// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 系统备份排除守卫：merge_prefs 整表（含各功能门控与端点）不进
 * 系统备份/换机迁移，双保险。纯文本断言，路径兼容两种单测工作目录。
 */
class Review7G1SecTest {

    private fun read(relative: String): String {
        for (candidate in listOf(File(relative), File("app/$relative"), File("../$relative"))) {
            if (candidate.isFile) return candidate.readText()
        }
        throw AssertionError("missing file: $relative")
    }

    @Test
    fun backupRules_excludeMergePrefs() {
        val backupRules = read("app/src/main/res/xml/backup_rules.xml")
        assertTrue(backupRules.contains("<exclude domain=\"sharedpref\" path=\"merge_prefs.xml\" />"))
        val extractionRules = read("app/src/main/res/xml/data_extraction_rules.xml")
        // cloud-backup 与 device-transfer 两段都含。
        assertEquals(
            2,
            extractionRules.split("<exclude domain=\"sharedpref\" path=\"merge_prefs.xml\" />").size - 1,
        )
    }
}
