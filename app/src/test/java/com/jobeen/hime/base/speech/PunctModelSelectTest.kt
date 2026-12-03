// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 标点模型（E06）：资产选包（只认 int8 家族最新日期）／实时目标解析
 * （fail-closed）／在盘判定（主模型文件大小吻合）。
 */
class PunctModelSelectTest {

    private val pinnedAsset =
        "sherpa-onnx-punct-ct-transformer-zh-en-vocab272727-2024-04-12-int8.tar.bz2"
    private val newerAsset =
        "sherpa-onnx-punct-ct-transformer-zh-en-vocab272727-2025-01-15-int8.tar.bz2"
    private val fp32Asset =
        "sherpa-onnx-punct-ct-transformer-zh-en-vocab272727-2024-04-12.tar.bz2"

    @Test
    fun selectPicksNewestInt8() {
        assertEquals(
            newerAsset,
            selectPunctModelAsset(listOf(pinnedAsset, newerAsset, fp32Asset)),
        )
    }

    @Test
    fun selectIgnoresFp32AndOtherFamilies() {
        assertNull(selectPunctModelAsset(listOf(fp32Asset)))
        assertNull(
            selectPunctModelAsset(
                listOf("sherpa-onnx-online-punct-en-2024-08-06.tar.bz2"),
            ),
        )
        assertNull(selectPunctModelAsset(emptyList()))
    }

    @Test
    fun selectIgnoresBadDate() {
        assertNull(
            selectPunctModelAsset(
                listOf(
                    "sherpa-onnx-punct-ct-transformer-zh-en-vocab272727-2024-13-40-int8.tar.bz2",
                ),
            ),
        )
    }

    @Test
    fun liveAssetWithRegisteredDigest_returnsLiveTargetWithPunctTag() {
        val target = ModelDownloader.resolveLivePunctTarget(
            listOf(newerAsset to "a".repeat(64)),
        )
        assertEquals(newerAsset, target?.name)
        assertEquals("a".repeat(64), target?.sha256)
        assertTrue(target?.fromLiveApi == true)
        assertFalse(target?.shaFromPinned == true)
        assertTrue(target?.downloadUrl?.contains("/punctuation-models/") == true)
    }

    @Test
    fun liveAssetWithoutDigest_butPinnedForSameName_returnsLiveTargetFromPinned() {
        val target = ModelDownloader.resolveLivePunctTarget(
            listOf(pinnedAsset to null),
        )
        assertEquals(pinnedAsset, target?.name)
        // 钉死表里的标点摘要是上游 tar.bz2 的实测值（c0d5aa5f…）。
        assertEquals(
            "c0d5aa5f8eeb686032345e180bedf39319dc2e0556781c6264bcadba8328a6e1",
            target?.sha256,
        )
        assertTrue(target?.fromLiveApi == true)
        assertTrue(target?.shaFromPinned == true)
    }

    @Test
    fun liveAssetWithoutDigestAndNotPinned_returnsNull_noSilentFallback() {
        // 新资产无登记摘要、钉死表里也没有它：不能回落旧包
        assertNull(ModelDownloader.resolveLivePunctTarget(listOf(newerAsset to null)))
        assertNull(ModelDownloader.resolveLivePunctTarget(listOf(newerAsset to "")))
    }

    @Test
    fun noLiveAsset_returnsNull() {
        assertNull(ModelDownloader.resolveLivePunctTarget(emptyList()))
        assertNull(
            ModelDownloader.resolveLivePunctTarget(
                listOf("unrelated-asset.tar.bz2" to "b".repeat(64)),
            ),
        )
    }

    @Test
    fun isInstalled_requiresExactModelFileSize() {
        val dir = Files.createTempDirectory("punct-test-").toFile()
        try {
            assertFalse(PunctModel.isInstalled(dir))
            assertEquals("未安装 · 约 72 MB", PunctModel.summary(dir))
            // 稀疏文件：只占长度，不写 72MB 内容。
            RandomAccessFile(File(dir, PunctModel.PRIMARY_FILE), "rw").use {
                it.setLength(PunctModel.MODEL_BYTES - 1)
            }
            assertFalse(PunctModel.isInstalled(dir))
            RandomAccessFile(File(dir, PunctModel.PRIMARY_FILE), "rw").use {
                it.setLength(PunctModel.MODEL_BYTES)
            }
            assertTrue(PunctModel.isInstalled(dir))
            assertEquals("已安装 · 72 MB", PunctModel.summary(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun delete_removesInstalledModelDirAndReportsInstalledFalse() {
        val dir = Files.createTempDirectory("punct-test-").toFile()
        try {
            RandomAccessFile(File(dir, PunctModel.PRIMARY_FILE), "rw").use {
                it.setLength(PunctModel.MODEL_BYTES)
            }
            assertTrue(PunctModel.isInstalled(dir))
            assertTrue(PunctModel.delete(dir))
            assertFalse(dir.exists())
            assertFalse(PunctModel.isInstalled(dir))
            assertEquals("未安装 · 约 72 MB", PunctModel.summary(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun delete_missingDirReturnsTrue() {
        val dir = Files.createTempDirectory("punct-test-").toFile()
        dir.deleteRecursively()
        assertFalse(dir.exists())
        assertTrue(PunctModel.delete(dir))
    }
}
