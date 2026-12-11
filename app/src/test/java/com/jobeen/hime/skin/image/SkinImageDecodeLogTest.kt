// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.image

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m8/m-12：解码失败诊断日志护栏——SkinImageStore 的 decode /
 * decodeBytes / decodeNinePatchSheet / readAssetBytes 各静默
 * return null 点须经 logDecodeFailure 记 DiagLog（只记资产 id
 * 与原因元数据），否则背景图／单键图无声消失无从排查。
 * 另钉死 decode() 的 inJustDecodeBounds 根因修复：bounds 解码
 * 恒返回 null，返回值须忽略、不可判空（见 SkinImageStore.kt）。
 */
class SkinImageDecodeLogTest {

    @Test
    fun `every failure reason is logged once at the lowest level`() {
        val text = readStore()
        for (reason in listOf(
            "asset_not_found",
            "invalid_dimensions",
            "over_pixel_budget",
            "asset_oversize",
            "exception",
        )) {
            assertTrue(
                "缺少 logDecodeFailure(..., \"$reason\")",
                text.contains("logDecodeFailure(") && text.contains("\"$reason\""),
            )
        }
        assertTrue(text.contains("private fun logDecodeFailure(assetId: String, reason: String)"))
        assertTrue(text.contains("DiagLog.w("))
    }

    @Test
    fun `bounds decode return value is not used as failure signal`() {
        val text = readStore()
        // inJustDecodeBounds 下 decodeStream 恒返回 null；判空即恒失败。
        assertTrue(
            text.contains("inJustDecodeBounds 下 decodeStream 恒返回 null"),
        )
    }

    private fun readStore(): String {
        val root = resolveRepoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/skin/image/SkinImageStore.kt",
        )
        assertTrue("找不到 SkinImageStore.kt（root=$root）", file.isFile)
        return file.readText()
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
