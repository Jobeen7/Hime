// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.store

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I1 守门：YAML/JSON（与同口径的 BDS）导入写盘失败时，不得登记
 * “幽灵条目”（id 已登记、无源文件）。修法：`installSourceFile`
 * 返回 false 时返回 `ImportResult(null, null, [install_failed issue])`，
 * 不上登记、不返回 skinId。
 */
class SkinImporterInstallFailureTest {

    // M-I1 夹具须是合法可导入内容（否则解析在写盘前即拒收，测不到写盘
    // 失败）：YAML 用仓内有效的 user_theme_ref.yaml，JSON 用有效的
    // appearance-paper.json（两者均为既有测试资源，可正常解码）。
    private val yaml: ByteArray
        get() = javaClass.classLoader!!.getResourceAsStream("user_theme_ref.yaml")!!.readBytes()

    @Test fun yamlInstallFailure_returnsNullIdAndInstallFailedIssue_noGhostEntry() {
        val root = fileAsRoot()
        val result = SkinImporter.import(root, yaml, "theme.yaml")
        assertNull(result.skinId)
        assertNull(result.snapshot)
        assertTrue(
            "写盘失败应报 install_failed issue：${result.issues.map { it.code }}",
            result.issues.any { it.code == "install_failed" },
        )
        assertTrue(
            "写盘失败不得留登记条目",
            SkinCatalog.load(root).entries.isEmpty(),
        )
    }

    @Test fun jsonInstallFailure_returnsNullIdAndInstallFailedIssue_noGhostEntry() {
        val root = fileAsRoot()
        val json = javaClass.classLoader!!.getResourceAsStream("appearance-paper.json")!!.readBytes()
        val result = SkinImporter.import(root, json, "appearance.json")
        assertNull(result.skinId)
        assertTrue(
            "写盘失败应报 install_failed issue：${result.issues.map { it.code }}",
            result.issues.any { it.code == "install_failed" },
        )
    }

    /**
     * 以文件充当 root：其下无法建目录，写盘必然失败，且与运行用户／
     * 只读挂载无关（只读目录法在 root 用户下会误绿）。
     */
    private fun fileAsRoot(): File {
        val file = File.createTempFile("mi1-root", ".tmp")
        file.deleteOnExit()
        return file
    }
}
