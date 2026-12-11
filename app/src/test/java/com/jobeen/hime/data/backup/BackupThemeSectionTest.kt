// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.backup

import com.jobeen.hime.base.speech.cloud.JdkBase64Codec
import com.jobeen.hime.testsupport.runWithTempDir
import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G5-P3-2（第七遍）：皮肤段采集——单文件超限须在读之前跳过，
 * 不得把整个文件读进内存再判。
 */
class BackupThemeSectionTest {

    /** 稀疏文件：只占元数据，不写满 8 MiB 磁盘。 */
    private fun sparseFile(dir: File, name: String, size: Long): File {
        val f = File(dir, name)
        RandomAccessFile(f, "rw").use { it.setLength(size) }
        return f
    }

    @Test
    fun oversizedSingleFile_skippedWithoutReading() {
        // G5-P3-2：单文件已超皮肤段上限即整段跳过、不读文件。
        runWithTempDir { root ->
            val big = sparseFile(root, "big.skin", BackupListF14.MAX_THEMES_BYTES.toLong() + 1)
            val guard = BackupChangeGuard()
            val result = BackupManager.collectThemeSection(
                guard,
                "备份",
                listOf(BackupListF14.THEME_ROOT_THEMES + "/big.skin" to big),
            )
            assertNull(result.encoded)
            assertEquals(BackupListF14.SectionSkipReason.OVER_LIMIT, result.skips.firstOrNull()?.reason)
            // 关键断言：文件从未进入守卫读路径（tracked 为 0），即没有被整读。
            assertEquals(0, guard.trackedFileCount)
        }
    }

    @Test
    fun smallFile_stillCollected() {
        // 对照组：限内小文件照常采集。
        runWithTempDir { root ->
            val small = File(root, "a.json").apply { writeText("{}") }
            val guard = BackupChangeGuard()
            val result = BackupManager.collectThemeSection(
                guard,
                "备份",
                listOf(BackupListF14.THEME_ROOT_THEMES + "/a.json" to small),
                JdkBase64Codec,
            )
            assertNotNull(result.encoded)
            assertTrue(result.skips.isEmpty())
            assertEquals(1, guard.trackedFileCount)
            assertTrue(result.encoded!!.startsWith("themes/a.json|2|"))
        }
    }

    @Test
    fun iconThemesRoot_collected() {
        // M-I12：icon_themes 根下的图标主题文件进备份段。
        runWithTempDir { root ->
            val icon = File(root, "foo.json").apply { writeText("{}") }
            val guard = BackupChangeGuard()
            val result = BackupManager.collectThemeSection(
                guard,
                "备份",
                listOf(BackupListF14.THEME_ROOT_ICON_THEMES + "/foo.json" to icon),
                JdkBase64Codec,
            )
            assertNotNull(result.encoded)
            assertTrue(result.skips.isEmpty())
            assertTrue(result.encoded!!.startsWith("icon_themes/foo.json|2|"))
        }
    }

    @Test
    fun overLimitRoot_skippedOthersCollected() {
        // M-I12 分段：超限的根整根跳过（单文件超限仍不读），其余根照常采集；
        // 跳过明细带根名，不再整段丢弃。
        runWithTempDir { root ->
            val big = sparseFile(root, "big.skin", BackupListF14.MAX_THEMES_BYTES.toLong() + 1)
            val small = File(root, "a.json").apply { writeText("{}") }
            val guard = BackupChangeGuard()
            val result = BackupManager.collectThemeSection(
                guard,
                "备份",
                listOf(
                    BackupListF14.THEME_ROOT_THEMES + "/big.skin" to big,
                    BackupListF14.THEME_ROOT_SKIN_LIBRARY + "/a.json" to small,
                ),
                JdkBase64Codec,
            )
            assertNotNull(result.encoded)
            assertTrue(result.encoded!!.startsWith("skin_library/a.json|2|"))
            assertEquals(1, result.skips.size)
            assertEquals(BackupListF14.SectionSkipReason.OVER_LIMIT, result.skips[0].reason)
            assertEquals(BackupListF14.THEME_ROOT_THEMES, result.skips[0].section)
            // 超限文件从未进入守卫读路径；限内文件读了 1 次。
            assertEquals(1, guard.trackedFileCount)
        }
    }
}
