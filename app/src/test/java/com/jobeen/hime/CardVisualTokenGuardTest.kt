// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 卡片视觉令牌守门（2026-12-12 全仓核查）：设置页与助手面板的卡面色、
 * 文字色、字号统一走 prism 令牌（prismColors / prismType），不再
 * 各页自带 M3 表面色、次级文字色与硬编码字号——深浅双模式下
 * 同一角色只有一个来源，卡面不再断层、文字不再一页一个灰。
 */
class CardVisualTokenGuardTest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "app/src/main").isDirectory) return current
            dir = current.parentFile
        }
        fail("找不到仓库根")
        error("unreachable")
    }

    @Test
    fun screenAndPanel_usePrismTokensOnly() {
        val root = repoRoot()
        val dirs = listOf(
            File(root, "app/src/main/java/com/jobeen/hime/ui/screen"),
            File(root, "app/src/main/java/com/jobeen/hime/input/panel"),
        )
        val banned = listOf(
            "colorScheme.onSurfaceVariant",
            "colorScheme.surfaceVariant",
            "colorScheme.surfaceContainer",
        )
        val fontSize = Regex("""fontSize = [0-9]""")
        val hits = mutableListOf<String>()
        for (dir in dirs) {
            dir.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
                file.readLines().forEachIndexed { index, line ->
                    val code = line.substringBefore("//")
                    if (banned.any { it in code } || fontSize.containsMatchIn(code)) {
                        hits += "${file.name}:${index + 1}"
                    }
                }
            }
        }
        assertTrue("仍有未收编的卡面/文字/字号硬编码: $hits", hits.isEmpty())
    }
}
