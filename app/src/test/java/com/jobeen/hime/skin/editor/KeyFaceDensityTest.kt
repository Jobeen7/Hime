// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.editor

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m10：drawLabel 密度口径护栏——编辑器预览画主文字时，DIP→px
 * 须用传入的 density（与同一函数的 keyWidthDp 同口径）；用
 * Resources.getSystem().displayMetrics 时，系统密度与编辑器画布
 * 密度不一致，字号与键宽缩放脱节、预览与真机像素差。
 * Paint/Canvas 无法在 JVM 实例化，以源码扫描钉死（见仓库内
 * 同类护栏：LauncherIconPainterTest 等）。
 */
class KeyFaceDensityTest {

    @Test
    fun `drawLabel uses passed density not system display metrics`() {
        val root = resolveRepoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/skin/editor/KeyFace.kt",
        )
        assertTrue("找不到 KeyFace.kt（root=$root）", file.isFile)
        val text = file.readText()
        // 只查代码行：注释里提及旧口径作说明的不算（m10 的修复注释
        // 本身就写着这个调用名， blanket 禁掉会把注释也判错）。
        val codeLines = text.lines().filter { line ->
            val trimmed = line.trim()
            !trimmed.startsWith("//") && !trimmed.startsWith("*")
        }
        assertFalse(codeLines.any { it.contains("Resources.getSystem().displayMetrics") })
        assertTrue(text.contains("paint.textSize = fittedDp * density"))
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
