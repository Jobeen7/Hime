// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
class BackupRealTest {
    @Test fun fileStoreRoundtrip() {
        val dir = Files.createTempDirectory("backup-real").toFile()
        try {
            val store = BackupReal.FileBackupStore(dir)
            val bytes = "hello".toByteArray(Charsets.UTF_8)
            assertTrue(store.write("a.bin", bytes))
            assertArrayEquals(bytes, store.read("a.bin"))
            assertEquals(listOf("a.bin"), store.list())
            assertFalse(store.write("../escape", bytes))
        } finally { dir.deleteRecursively() }
    }
}
