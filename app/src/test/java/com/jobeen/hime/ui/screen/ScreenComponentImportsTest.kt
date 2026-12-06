// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** G3-N-P3-3 回归：ScreenComponent.kt 不得留未使用的 painterResource import。 */
class ScreenComponentImportsTest {

    @Test
    fun noUnusedPainterResourceImport() {
        val source = readSource("src/main/java/com/jobeen/hime/ui/screen/ScreenComponent.kt")
        assertFalse(
            "ScreenComponent.kt 含未使用的 painterResource import",
            source.lines().any { it.trim() == "import androidx.compose.ui.res.painterResource" },
        )
    }

    private fun readSource(rel: String): String {
        val root = resolveProjectRoot()
        val file = File(root, rel)
        assertTrue("找不到 $rel（root=$root）", file.isFile)
        return file.readText()
    }

    private fun resolveProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/values/strings.xml").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到模块根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
