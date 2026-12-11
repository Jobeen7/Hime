// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m13：requestKeyImage 注释护栏——旧注释称迟到结果“仅当仍属请求时
 * 代次时生效”，但代码里并无代次门控（transformGeneration 只门控
 * 按压动画）。注释已改写为如实描述（无门控、皮肤切换靠视图重建
 * 隔离），本测试钉死旧说法不再出现。
 */
class KeyViewImageRequestDocTest {

    @Test
    fun `requestKeyImage doc no longer claims a generation gate`() {
        val root = resolveRepoRoot()
        val keyView = File(
            root,
            "app/src/main/java/com/jobeen/hime/input/keyboard/key/KeyView.kt",
        )
        assertTrue("找不到 KeyView.kt（root=$root）", keyView.isFile)
        val text = keyView.readText()
        assertFalse(text.contains("仅当仍属请求时代次时生效"))
        assertFalse(text.contains("迟到结果直接丢弃"))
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
