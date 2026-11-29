// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {

    private fun entries() = listOf(
        UnifiedBackup.Entry("a.txt", 3, "0000000a"),
        UnifiedBackup.Entry("b.txt", 4, "0000000b"),
    )

    @Test fun roundtrip() {
        val s = BackupIo.MemoryStore()
        assertTrue(BackupCodec.packEntries(entries(), s))
        val manifest = BackupCodec.unpackVerified(s)
        assertEquals(2, manifest?.entries?.size)
    }

    @Test fun rejectsUnsafePath() {
        val s = BackupIo.MemoryStore()
        assertFalse(BackupCodec.packEntries(listOf(UnifiedBackup.Entry("../x", 1, "0000000a")), s))
        assertFalse(BackupCodec.packEntries(listOf(UnifiedBackup.Entry("/x", 1, "0000000a")), s))
    }

    @Test fun rejectsBadChecksumAndDuplicates() {
        val s = BackupIo.MemoryStore()
        assertFalse(BackupCodec.packEntries(listOf(UnifiedBackup.Entry("a.txt", 1, "zzzzzzzz")), s))
        assertFalse(
            BackupCodec.packEntries(
                listOf(UnifiedBackup.Entry("a.txt", 1, "0000000a"), UnifiedBackup.Entry("a.txt", 2, "0000000b")),
                s,
            ),
        )
    }

    @Test fun digestMismatchReturnsNull() {
        val s = BackupIo.MemoryStore()
        assertTrue(BackupCodec.packEntries(entries(), s))
        s.write("manifest.txt", "tampered".toByteArray())
        assertNull(BackupCodec.unpackVerified(s))
    }

    @Test fun emptyStoreReturnsNull() {
        assertNull(BackupCodec.unpackVerified(BackupIo.MemoryStore()))
    }

    @Test fun restoreExcludesDeviceLocal() {
        val s = BackupIo.MemoryStore()
        val entries = listOf(
            UnifiedBackup.Entry("a.txt", 3, "0000000a"),
            UnifiedBackup.Entry("speech_model_prefs.xml", 4, "0000000b"),
            UnifiedBackup.Entry("user_dict_sync", 5, "0000000c"),
        )
        assertTrue(BackupCodec.packEntries(entries, s))
        val full = BackupCodec.unpackVerified(s)
        assertEquals(3, full?.entries?.size)
        val restore = BackupCodec.unpackForRestore(s)
        assertEquals(1, restore?.entries?.size)
        assertEquals("a.txt", restore?.entries?.get(0)?.path)
    }

    @Test fun deviceLocalPathMatch() {
        assertTrue(UnifiedBackup.isDeviceLocalPath("speech_model_prefs"))
        assertTrue(UnifiedBackup.isDeviceLocalPath("speech_model_prefs.xml"))
        assertTrue(UnifiedBackup.isDeviceLocalPath("sub/user_dict_sync.xml"))
        assertFalse(UnifiedBackup.isDeviceLocalPath("a.txt"))
    }
}
