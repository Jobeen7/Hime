// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/** GlossaryStore（内置包安装 + 状态探查）单测：纯文件逻辑，不碰 Android。 */
class GlossaryStoreTest {

    private val sample = listOf(
        "hello" to listOf(GlossaryPack.Sense("你好", 0, 0, 0)),
        "world" to listOf(GlossaryPack.Sense("世界", 1, 0, 0)),
    )

    private fun tempDir(): File =
        File.createTempFile("glossary-store-", "").also {
            it.delete()
            it.mkdirs()
        }.apply { deleteOnExit() }

    @Test
    fun installBundled_copiesAssetAndMarks() {
        val dir = GlossaryStore.dataDir(tempDir())
        val bytes = TestGlossaryPack.build(sample)
        val err = GlossaryStore.installBundled({ ByteArrayInputStream(bytes) }, dir)
        assertNull(err)
        assertTrue(GlossaryStore.liveFile(dir).isFile)
        assertTrue(File(dir, ".bundled-en").isFile)
        // 装完即为 Ready，条目数与包一致。
        val status = GlossaryStore.status(dir.parentFile)
        assertTrue(status is GlossaryStore.Status.Ready)
        assertEquals(2, (status as GlossaryStore.Status.Ready).entries)
    }

    @Test
    fun installBundled_secondCallIsNoop() {
        val dir = GlossaryStore.dataDir(tempDir())
        val bytes = TestGlossaryPack.build(sample)
        assertNull(GlossaryStore.installBundled({ ByteArrayInputStream(bytes) }, dir))
        // 第二次用坏资产也不应覆盖已装好的包。
        val broken = "garbage".toByteArray()
        assertNull(GlossaryStore.installBundled({ ByteArrayInputStream(broken) }, dir))
        assertTrue(GlossaryStore.liveFile(dir).isFile)
    }

    @Test
    fun installBundled_userDeletedLiveFile_isNotResurrected() {
        val dir = GlossaryStore.dataDir(tempDir())
        val bytes = TestGlossaryPack.build(sample)
        assertNull(GlossaryStore.installBundled({ ByteArrayInputStream(bytes) }, dir))
        assertTrue(GlossaryStore.liveFile(dir).delete())
        // 标记还在：用户主动删包，不偷偷补回来。
        assertNull(GlossaryStore.installBundled({ ByteArrayInputStream(bytes) }, dir))
        assertFalse(GlossaryStore.liveFile(dir).exists())
    }

    @Test
    fun installBundled_brokenAsset_returnsErrorAndLeavesNothing() {
        val dir = GlossaryStore.dataDir(tempDir())
        val broken = "not a bge file at all, way too short".toByteArray()
        val err = GlossaryStore.installBundled({ ByteArrayInputStream(broken) }, dir)
        assertTrue(err != null && err.isNotEmpty())
        assertFalse(GlossaryStore.liveFile(dir).exists())
        assertFalse(File(dir, ".bundled-en").exists())
    }

    @Test
    fun installBundled_missingAsset_returnsError() {
        val dir = GlossaryStore.dataDir(tempDir())
        val err = GlossaryStore.installBundled({ null }, dir)
        assertEquals("内置词库缺失", err)
        assertFalse(GlossaryStore.liveFile(dir).exists())
    }

    @Test
    fun installBundled_nonEnglishPack_rejected() {
        val dir = GlossaryStore.dataDir(tempDir())
        val jaBytes = TestGlossaryPack.build(sample, lang = 0x00006A61)
        val err = GlossaryStore.installBundled({ ByteArrayInputStream(jaBytes) }, dir)
        assertTrue(err != null && err.isNotEmpty())
        assertFalse(GlossaryStore.liveFile(dir).exists())
    }

    @Test
    fun installBundled_existingLiveFile_keptAndMarked() {
        val dir = GlossaryStore.dataDir(tempDir())
        GlossaryStore.liveFile(dir).writeBytes(TestGlossaryPack.build(sample))
        assertNull(GlossaryStore.installBundled({ null }, dir))
        assertTrue(File(dir, ".bundled-en").isFile)
    }

    @Test
    fun status_notInstalledWhenNoFile() {
        val filesDir = tempDir()
        assertTrue(GlossaryStore.status(filesDir) is GlossaryStore.Status.NotInstalled)
    }

    @Test
    fun status_corruptWhenBadFile() {
        val dir = GlossaryStore.dataDir(tempDir())
        GlossaryStore.liveFile(dir).writeBytes("garbage, not a bge pack".toByteArray())
        val status = GlossaryStore.status(dir.parentFile)
        assertTrue(status is GlossaryStore.Status.Corrupt)
    }

    @Test
    fun status_corruptWhenNonEnglishPack() {
        val dir = GlossaryStore.dataDir(tempDir())
        GlossaryStore.liveFile(dir).writeBytes(TestGlossaryPack.build(sample, lang = 0x00006A61))
        val status = GlossaryStore.status(dir.parentFile)
        assertTrue(status is GlossaryStore.Status.Corrupt)
    }
}
