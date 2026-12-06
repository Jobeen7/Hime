// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class BackupIoTest {
    private fun manifest() = UnifiedBackup.build(listOf(UnifiedBackup.Entry("a.txt", 3, "0000000a"), UnifiedBackup.Entry("b.txt", 4, "0000000b")))!!
    @Test fun roundtrip() { val s = BackupIo.MemoryStore(); assertTrue(BackupIo.pack(manifest(), s)); assertEquals(2, BackupIo.unpack(s)?.entries?.size) }
    @Test fun digestMismatch() { val s = BackupIo.MemoryStore(); BackupIo.pack(manifest(), s); s.write("manifest.txt", "x".toByteArray()); assertNull(BackupIo.unpack(s)) }
    @Test fun digestIsSha256() {
        // P3-2：清单摘要改 SHA-256（与已修 P3-16 修订令牌同口径），不再是 32 位 FNV-1a。
        val s = BackupIo.MemoryStore(); BackupIo.pack(manifest(), s)
        val digest = s.read("manifest.digest")!!.toString(Charsets.UTF_8)
        assertEquals(64, digest.length)
        assertTrue(digest.matches(Regex("[0-9a-f]{64}")))
        assertEquals(
            com.jobeen.hime.base.util.DigestUtil.sha256Hex(s.read("manifest.txt")!!),
            digest,
        )
    }
}
