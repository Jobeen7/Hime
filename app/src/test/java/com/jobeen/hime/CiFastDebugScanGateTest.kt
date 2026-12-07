// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 快道资源名扫描守卫（G7-G6-P3-A）：ci-fast-debug.yml 重打 resource.zip，
 * 必须与 ci.yml / release.yml 同款，在重打后跑解包扫描步；只验哈希会放过
 * “上游改动＋同步改 EXPECTED 哈希”的脏包（合入主线前 ci.yml 会拦，但
 * dev/feat 分支的 debug APK 成品仍可被下载）。本测试只断言工作流文本：
 * 扫描步在位，且在 Rebuild 步之后、Verify hash 步之前。
 */
class CiFastDebugScanGateTest {

    private fun workflowFile(name: String): File {
        val relative = ".github/workflows/$name"
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(current, relative)
            if (candidate.isFile) return candidate
            dir = current.parentFile
        }
        fail("找不到 $relative（user.dir=${System.getProperty("user.dir")}）")
        error("unreachable")
    }

    @Test
    fun fastDebugScansResourceZipAfterRebuild() {
        val text = workflowFile("ci-fast-debug.yml").readText()
        val rebuild = text.indexOf("Rebuild resource.zip")
        val scan = text.indexOf("Scan resource.zip for third-party names")
        val verify = text.indexOf("Verify resource.zip hash")
        assertTrue("ci-fast-debug.yml 缺 Rebuild 步", rebuild >= 0)
        assertTrue("ci-fast-debug.yml 缺资源名扫描步（G7-G6-P3-A）", scan >= 0)
        assertTrue("ci-fast-debug.yml 缺 Verify hash 步", verify >= 0)
        assertTrue("扫描步须在 Rebuild 步之后", scan > rebuild)
        assertTrue("扫描步须在 Verify hash 步之前（与 ci.yml 同序）", scan < verify)
        assertTrue(
            "扫描步须跑同款脚本",
            text.substring(scan).contains("python3 tools/scan-resource-names.py"),
        )
    }
}
