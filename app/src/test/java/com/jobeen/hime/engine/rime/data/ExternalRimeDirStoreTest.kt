// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine.rime.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ExternalRimeDirStoreTest {

    // ---- SAF 树 Uri → 本机路径 ----

    @Test fun resolvePrimary() {
        val dir = ExternalRimeDirStore.resolveTreeUriToFile(
            "content://com.android.externalstorage.documents/tree/primary%3Arime",
        )
        assertEquals(File("/storage/emulated/0/rime"), dir)
    }

    @Test fun resolvePrimaryNested() {
        val dir = ExternalRimeDirStore.resolveTreeUriToFile(
            "content://com.android.externalstorage.documents/tree/primary%3Arime%2Fuser",
        )
        assertEquals(File("/storage/emulated/0/rime/user"), dir)
    }

    @Test fun resolveSecondaryVolume() {
        val dir = ExternalRimeDirStore.resolveTreeUriToFile(
            "content://com.android.externalstorage.documents/tree/1234-ABCD%3Amusic",
        )
        assertEquals(File("/storage/1234-ABCD/music"), dir)
    }

    @Test fun resolveVolumeRoot() {
        val dir = ExternalRimeDirStore.resolveTreeUriToFile(
            "content://com.android.externalstorage.documents/tree/primary%3A",
        )
        assertEquals(File("/storage/emulated/0"), dir)
    }

    @Test fun resolveDocumentForm() {
        val dir = ExternalRimeDirStore.resolveTreeUriToFile(
            "content://com.android.externalstorage.documents/document/primary%3Arime%2Fuser",
        )
        assertEquals(File("/storage/emulated/0/rime/user"), dir)
    }

    @Test fun resolveRejectsOtherAuthority() {
        assertNull(
            ExternalRimeDirStore.resolveTreeUriToFile(
                "content://com.android.providers.downloads.documents/tree/primary%3Arime",
            ),
        )
    }

    @Test fun resolveRejectsTraversal() {
        assertNull(
            ExternalRimeDirStore.resolveTreeUriToFile(
                "content://com.android.externalstorage.documents/tree/primary%3A..%2Fetc",
            ),
        )
    }

    @Test fun resolveRejectsNoVolume() {
        assertNull(
            ExternalRimeDirStore.resolveTreeUriToFile(
                "content://com.android.externalstorage.documents/tree/rime",
            ),
        )
        assertNull(ExternalRimeDirStore.resolveTreeUriToFile(""))
    }

    @Test fun decodePercentKeepsPlus() {
        assertEquals("a+b:c/d", ExternalRimeDirStore.decodePercent("a+b%3Ac%2Fd"))
        assertEquals("中文", ExternalRimeDirStore.decodePercent("%E4%B8%AD%E6%96%87"))
    }

    // ---- 写入探针与校验 ----

    @Test fun probeWritableGoodDir() {
        val dir = Files.createTempDirectory("rime-probe").toFile()
        try {
            assertTrue(ExternalRimeDirStore.probeWritable(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun probeWritableRejectsFileAndMissing() {
        val file = File.createTempFile("rime-probe", ".tmp")
        try {
            assertFalse(ExternalRimeDirStore.probeWritable(file))
        } finally {
            file.delete()
        }
        assertFalse(ExternalRimeDirStore.probeWritable(File("/no/such/dir/xyz123")))
    }

    @Test fun validateRoot() {
        val dir = Files.createTempDirectory("rime-validate").toFile()
        try {
            assertTrue(ExternalRimeDirStore.validateRoot(dir) is ExternalRimeDirStore.Validation.Ok)
        } finally {
            dir.deleteRecursively()
        }
        val missing = ExternalRimeDirStore.validateRoot(File("/no/such/dir/xyz123"))
        assertEquals(
            ExternalRimeDirStore.InvalidReason.NOT_DIRECTORY,
            (missing as ExternalRimeDirStore.Validation.Invalid).reason,
        )
    }

    // ---- 事务切换纯核 ----

    private class FakeStore(var current: String? = null) {
        var writes = 0
        fun read(): String? = current
        fun write(next: String?) {
            writes++
            current = next
        }
    }

    private fun lockOk(): () -> CrossProcessUserDataLock.AcquireResult =
        { CrossProcessUserDataLock.AcquireResult.ACQUIRED }

    @Test fun switchHappyPath() {
        val dir = Files.createTempDirectory("rime-switch").toFile()
        try {
            val store = FakeStore("/tmp/old-root")
            var committed = false
            val result = ExternalRimeDirStore.switchRoot(
                dir = dir,
                readCurrent = { store.read() },
                writeNext = { store.write(it) },
                tryLock = lockOk(),
                releaseLock = {},
                onCommitted = { committed = true },
            )
            assertEquals(ExternalRimeDirStore.SwitchResult.Success, result)
            assertTrue(committed)
            assertEquals(dir.canonicalPath, store.current)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun switchInvalidDirNeverWrites() {
        val store = FakeStore("/tmp/old-root")
        val result = ExternalRimeDirStore.switchRoot(
            dir = File("/no/such/dir/xyz123"),
            readCurrent = { store.read() },
            writeNext = { store.write(it) },
            tryLock = lockOk(),
            releaseLock = {},
            onCommitted = { throw AssertionError("must not commit") },
        )
        assertTrue(result is ExternalRimeDirStore.SwitchResult.Invalid)
        assertEquals("/tmp/old-root", store.current)
        assertEquals(0, store.writes)
    }

    @Test fun switchBusyNeverWrites() {
        val dir = Files.createTempDirectory("rime-busy").toFile()
        try {
            val store = FakeStore("/tmp/old-root")
            val result = ExternalRimeDirStore.switchRoot(
                dir = dir,
                readCurrent = { store.read() },
                writeNext = { store.write(it) },
                tryLock = { CrossProcessUserDataLock.AcquireResult.BUSY },
                releaseLock = { throw AssertionError("must not release unheld lock") },
                onCommitted = { throw AssertionError("must not commit") },
            )
            assertEquals(ExternalRimeDirStore.SwitchResult.Busy, result)
            assertEquals("/tmp/old-root", store.current)
            assertEquals(0, store.writes)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun switchWriteFailureRollsBack() {
        val dir = Files.createTempDirectory("rime-rollback").toFile()
        try {
            val store = FakeStore("/tmp/old-root")
            var calls = 0
            val result = ExternalRimeDirStore.switchRoot(
                dir = dir,
                readCurrent = { store.read() },
                // 写新值时抛错：事务核须把旧值写回。
                writeNext = {
                    calls++
                    if (calls == 1) throw IllegalStateException("disk full")
                    store.write(it)
                },
                tryLock = lockOk(),
                releaseLock = {},
                onCommitted = { throw AssertionError("must not commit") },
            )
            assertEquals(ExternalRimeDirStore.SwitchResult.Failed(true), result)
            assertEquals("/tmp/old-root", store.current)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun switchVerifyFailureRollsBack() {
        val dir = Files.createTempDirectory("rime-verify").toFile()
        try {
            val store = FakeStore("/tmp/old-root")
            var committed = false
            // 读回总是指向不可用路径（写盘成功、读回损坏）：写后复验失败，须回滚。
            var readBack: String? = "/tmp/old-root"
            val result = ExternalRimeDirStore.switchRoot(
                dir = dir,
                readCurrent = { readBack },
                writeNext = {
                    store.write(it)
                    readBack = "/no/such/dir/xyz123"
                },
                tryLock = lockOk(),
                releaseLock = {},
                onCommitted = { committed = true },
            )
            assertEquals(ExternalRimeDirStore.SwitchResult.Failed(true), result)
            assertFalse(committed)
            assertEquals("/tmp/old-root", store.current)
        } finally {
            dir.deleteRecursively()
        }
    }

    // S27：回落记账每进程只记一次（首调 true、次调 false；复位后可再记）。
    @Test fun fallbackNoteOnce() {
        ExternalRimeDirStore.resetFallbackNoteForTest()
        assertTrue(ExternalRimeDirStore.noteFallbackOnce())
        assertFalse(ExternalRimeDirStore.noteFallbackOnce())
        ExternalRimeDirStore.resetFallbackNoteForTest()
        assertTrue(ExternalRimeDirStore.noteFallbackOnce())
        ExternalRimeDirStore.resetFallbackNoteForTest()
    }
}
