// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.keyboard.theme

import com.jobeen.hime.testsupport.tempDir
import java.io.File
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 归档背景恢复口径与导出对齐：皮肤库相对路径资产可恢复；
 * 已有不同字节文件不覆盖；不安全 id/非法图片/内容寻址不符拒收。
 */
class ThemeArchiveRestoreBackgroundTest {

    private val onePxPng: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
    )

    @Test fun skinLibraryRelativeAsset_restoresToSamePath() {
        val root = tempDir()
        try {
            val asset = ThemeArchive.BackgroundAsset(
                "skins/pack-x/assets/bg.png", onePxPng,
            )
            assertTrue(ThemeArchive.restoreBackgroundAsset(root, asset))
            val restored = File(root, "assets/skins/pack-x/assets/bg.png")
            assertTrue(restored.isFile)
            assertArrayEquals(onePxPng, restored.readBytes())
            // 同字节重复恢复幂等。
            assertTrue(ThemeArchive.restoreBackgroundAsset(root, asset))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun existingDifferentBytes_notOverwritten() {
        val root = tempDir()
        try {
            val target = File(root, "assets/skins/pack-x/assets/bg.png")
            target.parentFile?.mkdirs()
            target.writeText("installed-skin-image")
            val asset = ThemeArchive.BackgroundAsset(
                "skins/pack-x/assets/bg.png", onePxPng,
            )
            assertFalse(ThemeArchive.restoreBackgroundAsset(root, asset))
            assertEquals("installed-skin-image", target.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun unsafeOrInvalidOrMismatched_rejected() {
        val root = tempDir()
        try {
            assertFalse(
                ThemeArchive.restoreBackgroundAsset(
                    root,
                    ThemeArchive.BackgroundAsset("../escape.png", onePxPng),
                ),
            )
            assertFalse(
                ThemeArchive.restoreBackgroundAsset(
                    root,
                    ThemeArchive.BackgroundAsset(
                        "skins/pack-x/assets/bg.png", "not an image".toByteArray(),
                    ),
                ),
            )
            // 内容寻址 id 与字节哈希不符（伪造指向他人文件）。
            assertFalse(
                ThemeArchive.restoreBackgroundAsset(
                    root,
                    ThemeArchive.BackgroundAsset(
                        "user_background/background_000000000000.png", onePxPng,
                    ),
                ),
            )
            assertFalse(File(root, "escape.png").exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
