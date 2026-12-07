// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import com.jobeen.hime.base.speech.cloud.JdkBase64Codec
import com.jobeen.hime.data.backup.BackupManager
import com.jobeen.hime.data.merge.KdfUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F14 加密清单单测：BackupManager.encryptBytes 口令加密接进 backup_unified 的
 * pack/unpack 路径——篡改、口令错误、清单摘要不符时诚实返回
 * null/false，不写脏数据；还原专用版去掉设备本地条目。
 * PBKDF2 一律用最小迭代数（10_000）以免单测变慢。
 */
class BackupEncryptedPackTest {

    private val password = "f14-test-password".toCharArray()
    private val iterations = KdfUtil.MIN_ITERATIONS

    private fun entries() = listOf(
        UnifiedBackup.Entry("a.txt", 3, "0000000a"),
        UnifiedBackup.Entry("b.txt", 4, "0000000b"),
    )

    @After
    fun tearDown() {
        MergeFeatureGate.clearAll()
    }

    private fun enableBackup() {
        MergeFeatureGate.setEnabled(MergeFeatureGate.Feature.BACKUP, true)
    }

    @Test
    fun encryptedRoundTrip() {
        enableBackup()
        val s = BackupIo.MemoryStore()
        assertTrue(MergeWiring.backupPackEncrypted(entries(), s, password, iterations, JdkBase64Codec))
        // 密文只以单个 backup.enc 落盘，不留明文清单。
        assertEquals(listOf("backup.enc"), s.list())
        val manifest = MergeWiring.backupUnpackEncrypted(s, password, JdkBase64Codec)
        assertEquals(2, manifest?.entries?.size)
        assertEquals("a.txt", manifest?.entries?.get(0)?.path)
    }

    @Test
    fun wrongPasswordReturnsNull() {
        enableBackup()
        val s = BackupIo.MemoryStore()
        assertTrue(MergeWiring.backupPackEncrypted(entries(), s, password, iterations, JdkBase64Codec))
        assertNull(MergeWiring.backupUnpackEncrypted(s, "wrong-password".toCharArray(), JdkBase64Codec))
    }

    @Test
    fun tamperedBlobReturnsNull() {
        enableBackup()
        val s = BackupIo.MemoryStore()
        assertTrue(MergeWiring.backupPackEncrypted(entries(), s, password, iterations, JdkBase64Codec))
        val blob = s.read("backup.enc")!!
        val tampered = blob.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 0x01).toByte()
        assertTrue(s.write("backup.enc", tampered))
        assertNull(MergeWiring.backupUnpackEncrypted(s, password, JdkBase64Codec))
    }

    @Test
    fun tamperedHeaderReturnsNull() {
        enableBackup()
        val s = BackupIo.MemoryStore()
        assertTrue(MergeWiring.backupPackEncrypted(entries(), s, password, iterations, JdkBase64Codec))
        val blob = s.read("backup.enc")!!
        val tampered = blob.copyOf()
        tampered[0] = (tampered[0].toInt() xor 0x01).toByte()
        assertTrue(s.write("backup.enc", tampered))
        assertNull(MergeWiring.backupUnpackEncrypted(s, password, JdkBase64Codec))
    }

    @Test
    fun tamperedManifestContentReturnsNull() {
        enableBackup()
        // GCM 解密通过、但清单条目本身非法（校验和不是 hex8）：
        // 解密后的内存摘要恒与明文相符，第二层是清单结构校验，
        // 非法条目应返回 null。
        val badManifest = "a.txt|3|zzzzzzzz".toByteArray(Charsets.UTF_8)
        val blob = BackupManager.encryptBytes(badManifest, password, iterations, JdkBase64Codec)!!
        val s = BackupIo.MemoryStore()
        assertTrue(s.write("backup.enc", blob))
        assertNull(MergeWiring.backupUnpackEncrypted(s, password, JdkBase64Codec))
    }

    @Test
    fun restoreFiltersDeviceLocal() {
        enableBackup()
        val s = BackupIo.MemoryStore()
        val all = listOf(
            UnifiedBackup.Entry("a.txt", 3, "0000000a"),
            UnifiedBackup.Entry("speech_model_prefs.xml", 4, "0000000b"),
            UnifiedBackup.Entry("user_dict_sync", 5, "0000000c"),
        )
        assertTrue(MergeWiring.backupPackEncrypted(all, s, password, iterations, JdkBase64Codec))
        val full = MergeWiring.backupUnpackEncrypted(s, password, JdkBase64Codec)
        assertEquals(3, full?.entries?.size)
        val restore = MergeWiring.backupUnpackEncryptedForRestore(s, password, JdkBase64Codec)
        assertEquals(1, restore?.entries?.size)
        assertEquals("a.txt", restore?.entries?.get(0)?.path)
    }

    @Test
    fun gatedOffReturnsDefaults() {
        val s = BackupIo.MemoryStore()
        assertFalse(MergeWiring.backupPackEncrypted(entries(), s, password, iterations, JdkBase64Codec))
        assertNull(MergeWiring.backupUnpackEncrypted(s, password, JdkBase64Codec))
        assertNull(MergeWiring.backupUnpackEncryptedForRestore(s, password, JdkBase64Codec))
    }

    @Test
    fun emptyEntriesRejected() {
        enableBackup()
        val s = BackupIo.MemoryStore()
        assertFalse(MergeWiring.backupPackEncrypted(emptyList(), s, password, iterations, JdkBase64Codec))
        assertEquals(emptyList<String>(), s.list())
    }

    @Test
    fun missingBlobReturnsNull() {
        enableBackup()
        assertNull(MergeWiring.backupUnpackEncrypted(BackupIo.MemoryStore(), password, JdkBase64Codec))
    }
}
