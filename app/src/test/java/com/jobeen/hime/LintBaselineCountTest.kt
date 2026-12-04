// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lint 基线计数护栏（S34 防复发）。
 *
 * `app/build.gradle.kts` 里“[N] 个 LocalContextGetResourceValueCall 存量冻结”
 * 的 N 必须等于 `app/lint-baseline.xml` 的实际条目数。107 写成 38 的事
 * （基线瘦身后注释未同步）靠本测试拦下：改基线不改注释、或改注释不改
 * 基线，都会在这里失败。条目数为 0 是合法终态（全部迁走后基线为空壳）。
 */
class LintBaselineCountTest {

    @Test fun baselineCommentMatchesEntryCount() {
        val root = resolveModuleRoot()
        val baseline = File(root, "app/lint-baseline.xml")
        assertTrue("找不到 app/lint-baseline.xml（root=$root）", baseline.isFile)
        val entryCount = Regex("""<issue id="""").findAll(baseline.readText()).count()
        // 条目数为 0 是合法终态（全部迁走后基线为空壳），不视为损坏；
        // 只校验文件仍是完好的 <issues> 空壳，计数不同步仍由下面的 assertEquals 拦下。
        assertTrue("基线文件损坏：找不到 <issues 根元素", baseline.readText().contains("<issues"))

        val build = File(root, "app/build.gradle.kts")
        assertTrue("找不到 app/build.gradle.kts（root=$root）", build.isFile)
        val match = Regex("""(\d+) 个 LocalContextGetResourceValueCall""")
            .find(build.readText())
        assertTrue("build.gradle.kts 里找不到“[N] 个 LocalContextGetResourceValueCall”注释", match != null)
        val commented = match!!.groupValues[1].toInt()
        assertEquals(
            "基线注释数字 ($commented) 与实际条目数 ($entryCount) 不一致：改基线须同步改注释",
            entryCount, commented,
        )
    }

    private fun resolveModuleRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/lint-baseline.xml").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到模块根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
