// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 应用文件-方案文件打开链守卫（2026-12-12 装机报打不开）。
 *
 * 根因：旧实现以 ACTION_VIEW + DocumentsContract root URI 外跳系统
 * 文件应用，该组合不是标准文档打开方式，系统无处理方，点了只剩
 * “没有可打开方案文件的应用”。修法：应用内直达现成文件浏览
 * （RimeFileBrowserContent，根为用户数据目录），不再外跳。
 */
class FilesActivitySchemeFilesGuardTest {

    private fun filesActivitySource(): String {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val current = dir ?: return@repeat
            val f = File(
                current,
                "app/src/main/java/com/jobeen/hime/ui/FilesActivity.kt",
            )
            if (f.isFile) return f.readText()
            dir = current.parentFile
        }
        fail("找不到 FilesActivity.kt（user.dir=${System.getProperty("user.dir")}）")
        error("unreachable")
    }

    @Test
    fun schemeFilesOpensInAppBrowserNotExternalRootUri() {
        val src = filesActivitySource()
        assertTrue(
            "方案文件应应用内直达 RimeFileBrowserContent",
            "RimeFileBrowserContent" in src,
        )
        assertFalse(
            "不得再以 root URI 外跳系统文件应用",
            "buildRootUri" in src,
        )
        assertFalse(
            "不得再发 ACTION_VIEW 外跳",
            "ACTION_VIEW" in src,
        )
    }
}
