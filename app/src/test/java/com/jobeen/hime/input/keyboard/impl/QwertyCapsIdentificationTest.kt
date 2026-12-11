// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.impl

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m11：大写键识别护栏——QwertyKeyboard 曾按 drawable src
 * （ic_keyboard_capslock_none）认大写键，皮肤换图标后失效；
 * 现按槽位 viewId（button_caps，只由 capsLockKey 用）认。
 * 键盘实例化依赖 Android，以源码扫描钉死（仓库内同类护栏口径）。
 */
class QwertyCapsIdentificationTest {

    @Test
    fun `caps key is identified by slot viewId not drawable src`() {
        val root = resolveRepoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/input/keyboard/impl/QwertyKeyboard.kt",
        )
        assertTrue("找不到 QwertyKeyboard.kt（root=$root）", file.isFile)
        val text = file.readText()
        assertTrue(text.contains("child.def.viewId == KeyView.button_caps"))
        assertFalse(text.contains(".src == R.drawable.ic_keyboard_capslock_none"))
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
