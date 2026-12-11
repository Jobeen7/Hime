// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.data.database.ClipboardRecord
import com.jobeen.hime.data.merge.MergeFeatureGate
import kotlinx.coroutines.runBlocking
import org.junit.After
import com.jobeen.hime.testsupport.runWithTempDir
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G5-P3-4：本地映射按 `localUri` 实测大小填 `sizeBytes`，推送侧
 * 体积判定与远端条目同一口径；读不到／非文件时为 0（沿用“未声明
 * 跳过体积判定”口径）。
 */
class ClipSyncCoordinatorTest {

    @After
    fun tearDown() {
        MergeFeatureGate.clearAll()
    }

    @Test
    fun syncNow_gateOff_returnsNotConfiguredWithoutTouchingContext() = runBlocking {
        // 门控关：真同步链在读配置/联网前即断（空壳 Context 不被调用即证明未进真链）。
        MergeFeatureGate.setEnabled(MergeFeatureGate.Feature.CLIPBOARD_SYNC, false)
        val dummy = object : android.content.ContextWrapper(null) {}
        assertEquals(
            ClipSyncCoordinator.SyncResult.NotConfigured,
            ClipSyncCoordinator.syncNow(dummy),
        )
    }

    @Test
    fun maybeAutoSync_gateOff_returnsWithoutTouchingContext() {
        MergeFeatureGate.setEnabled(MergeFeatureGate.Feature.CLIPBOARD_SYNC, false)
        val dummy = object : android.content.ContextWrapper(null) {}
        ClipSyncCoordinator.maybeAutoSync(dummy)
    }

    private fun record(kind: String, uri: String, text: String = "x.png") =
        ClipboardRecord(text = text, timestamp = 0L, kind = kind, localUri = uri)

    @Test
    fun toSyncItem_fileRecord_fillsSizeBytesFromLocalFile() {
        runWithTempDir("clipsync-coordinator-") { root ->
            val file = File(root, "a.png").apply { writeBytes(ByteArray(5) { it.toByte() }) }
            val item = with(ClipSyncCoordinator) { record("FILE", file.absolutePath).toSyncItem() }
            assertEquals(5L, item.sizeBytes)
        }
    }

    @Test
    fun toSyncItem_imageRecord_fillsSizeBytesFromLocalFile() {
        runWithTempDir("clipsync-coordinator-") { root ->
            val file = File(root, "b.png").apply { writeBytes(ByteArray(1024)) }
            val item = with(ClipSyncCoordinator) { record("IMAGE", file.absolutePath).toSyncItem() }
            assertEquals(1024L, item.sizeBytes)
        }
    }

    @Test
    fun toSyncItem_missingFile_sizeBytesZero() {
        val item = with(ClipSyncCoordinator) {
            record("FILE", "/nonexistent-dir/missing.png").toSyncItem()
        }
        assertEquals(0L, item.sizeBytes)
    }

    @Test
    fun toSyncItem_contentUri_sizeBytesZero() {
        val item = with(ClipSyncCoordinator) {
            record("FILE", "content://com.example.provider/files/a.png").toSyncItem()
        }
        assertEquals(0L, item.sizeBytes)
    }

    @Test
    fun toSyncItem_textRecord_sizeBytesZero() {
        // 文本／链接的体积由过滤器按 text 算，sizeBytes 恒为 0。
        val item = with(ClipSyncCoordinator) {
            ClipboardRecord(text = "hello", timestamp = 0L, kind = "TEXT").toSyncItem()
        }
        assertEquals(0L, item.sizeBytes)
    }

    // ── 拉取失败不盲推 / 不推进游标（行为接缝） ──

    @Test
    fun pushSyncClipboard_fetchFails_putNotCalled() = runBlocking {
        var putCalled = false
        val failed = runCatching {
            ClipSyncCoordinator.pushSyncClipboardText(
                latestText = "hello",
                fetchCurrent = { throw IOException("network") },
                putCurrent = { putCalled = true },
            )
        }.isFailure
        assertTrue(failed)
        assertTrue(!putCalled)
    }

    @Test
    fun pushSyncClipboard_remoteConfirmedEmpty_putsWithoutRevision() = runBlocking {
        var revision: String? = "sentinel"
        val pushed = ClipSyncCoordinator.pushSyncClipboardText(
            latestText = "hello",
            fetchCurrent = {
                ClipSyncTransport.SyncClipboardClient.FetchResult(null, null)
            },
            putCurrent = { revision = it },
        )
        assertEquals(1, pushed)
        assertNull(revision)
    }

    @Test
    fun pushSyncClipboard_remoteSameText_noPut() = runBlocking {
        var putCalled = false
        val pushed = ClipSyncCoordinator.pushSyncClipboardText(
            latestText = "hello",
            fetchCurrent = {
                ClipSyncTransport.SyncClipboardClient.FetchResult(
                    ClipSyncWire.SyncClipboardItem(text = "hello"),
                    "etag:abc",
                )
            },
            putCurrent = { putCalled = true },
        )
        assertEquals(0, pushed)
        assertTrue(!putCalled)
    }

    @Test
    fun pushOneClip_fetchFails_uploadNotCalled() = runBlocking {
        var uploadCalled = false
        val failed = runCatching {
            ClipSyncCoordinator.pushOneClipText(
                latestText = "hello",
                fetchCurrent = { throw IOException("auth") },
                uploadText = { uploadCalled = true },
            )
        }.isFailure
        assertTrue(failed)
        assertTrue(!uploadCalled)
    }

    @Test
    fun fetchHistoryPages_secondPageFails_throws() = runBlocking {
        val record = ClipSyncWire.SyncClipboardHistoryRecord(text = "a")
        val failed = runCatching {
            ClipSyncCoordinator.fetchHistoryPages(maxPages = 20) { page ->
                if (page == 1) listOf(record) else throw IOException("network")
            }
        }.isFailure
        // 整轮中止：已拉第一页不作为完整结果返回，游标无从推进。
        assertTrue(failed)
    }

    @Test
    fun fetchHistoryPages_firstPageUnsupported_returnsNull() = runBlocking {
        val pages = ClipSyncCoordinator.fetchHistoryPages(maxPages = 20) { null }
        assertNull(pages)
    }

    @Test
    fun fetchHistoryPages_emptyPageStops() = runBlocking {
        val record = ClipSyncWire.SyncClipboardHistoryRecord(text = "a")
        val pages = ClipSyncCoordinator.fetchHistoryPages(maxPages = 20) { page ->
            if (page == 1) listOf(record) else emptyList()
        }
        assertEquals(1, pages?.size)
    }
}
