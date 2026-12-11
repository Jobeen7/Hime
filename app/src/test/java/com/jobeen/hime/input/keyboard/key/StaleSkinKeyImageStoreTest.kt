// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m4：过期类名护栏——`SkinKeyImageStore` 早已更名为 `SkinImageStore`，
 * 注释里残留的旧名会误导后人按不存在的类去找代码。两处注释已改名，
 * 本测试在源码树里钉死零残留（改名再发生时同步改注释，否则这里红）。
 */
class StaleSkinKeyImageStoreTest {

    @Test
    fun `no stale SkinKeyImageStore references in main sources`() {
        val root = resolveRepoRoot()
        val main = File(root, "app/src/main/java")
        assertTrue("找不到 app/src/main/java（root=$root）", main.isDirectory)
        val hits = main.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("SkinKeyImageStore") }
            .map { it.relativeTo(root).path }
            .toList()
        assertTrue("仍有过期类名 SkinKeyImageStore：$hits", hits.isEmpty())
        // 护栏本身须覆盖到目标文件：两处注释文件必须存在。
        assertTrue(File(main, "com/jobeen/hime/input/keyboard/key/KeyView.kt").isFile)
        assertTrue(File(main, "com/jobeen/hime/input/keyboard/key/KeyDef.kt").isFile)
        assertFalse(
            File(main, "com/jobeen/hime/input/keyboard/key/KeyView.kt")
                .readText().contains("SkinKeyImageStore"),
        )
        assertFalse(
            File(main, "com/jobeen/hime/input/keyboard/key/KeyDef.kt")
                .readText().contains("SkinKeyImageStore"),
        )
    }

    private fun resolveRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到仓库根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
