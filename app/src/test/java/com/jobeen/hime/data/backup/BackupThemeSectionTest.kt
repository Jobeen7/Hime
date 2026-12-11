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
        // G5-P3-2：单文件已超皮肤段上限即不读文件。
        // M-I12：超限的根整根跳过；全根跳过时段不存在（编码 null，
        // 还原口径：无段 = 不碰现皮肤），其余根照常采集。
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

    // M-I12（rebase #341 时改写，原 E1 F-23 逐文件取舍已弃）：
    // 超限的根整根跳过——登记表＋主题 JSON 与大资产同根时一并跳过，
    // 不留“登记表指向已丢资产”的半残根；跳过明细带根名。
    // 代价见 rebase 报告：F-23 的“保登记表”意图由根原子性取代。
    @Test
    fun overLimitRoot_skippedWhollyEvenWithSmallFiles() {
        runWithTempDir { root ->
            val registry = File(root, "skins.json").apply { writeText("{}") }
            val themeJson = File(root, "a.json").apply { writeText("{}") }
            // 大资产：稀疏文件，超限但不占磁盘；其余两文件合计仅 4 字节。
            val big = sparseFile(
                root, "bg.png",
                BackupListF14.MAX_THEMES_BYTES.toLong(),
            )
            val guard = BackupChangeGuard()
            val result = BackupManager.collectThemeSection(
                guard,
                "备份",
                listOf(
                    BackupListF14.THEME_ROOT_SKIN_LIBRARY + "/skins.json" to registry,
                    BackupListF14.THEME_ROOT_SKIN_LIBRARY + "/a.json" to themeJson,
                    BackupListF14.THEME_ROOT_SKIN_LIBRARY + "/bg.png" to big,
                ),
                JdkBase64Codec,
            )
            assertNull(result.encoded)
            assertEquals(1, result.skips.size)
            assertEquals(BackupListF14.SectionSkipReason.OVER_LIMIT, result.skips[0].reason)
            assertEquals(BackupListF14.THEME_ROOT_SKIN_LIBRARY, result.skips[0].section)
            // 整根跳过：三个文件全未进守卫读路径。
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
