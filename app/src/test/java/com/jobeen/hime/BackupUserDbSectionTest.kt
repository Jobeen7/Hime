// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import com.jobeen.hime.base.speech.cloud.JdkBase64Codec
import com.jobeen.hime.data.backup.BackupListF14
import com.jobeen.hime.data.backup.BackupManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B6(a)：用户词库段逐库 `.userdb.txt` 文本快照编解码（纯函数，
 * JVM 可跑）。引擎会话采集／导入本身不在 JVM 测（见 BackupManager
 * 的 KDoc）；此处只钉编解码与上限口径。
 */
class BackupUserDbSectionTest {

    private fun snap(name: String, text: String) =
        BackupListF14.UserDbSnapshot(name, text)

    @Test
    fun roundTrip() {
        val snaps = listOf(
            snap("pinyin", "你好\tni hao\t10\n世界\tshi jie\t5\n"),
            snap("wubi", "a\t1\n"),
        )
        val encoded = BackupListF14.encodeUserDbSnapshots(snaps, JdkBase64Codec)!!
        assertEquals(snaps, BackupListF14.decodeUserDbSnapshots(encoded, JdkBase64Codec))
    }

    @Test
    fun emptySectionRoundTrip() {
        assertEquals("", BackupListF14.encodeUserDbSnapshots(emptyList(), JdkBase64Codec))
        assertEquals(
            emptyList<BackupListF14.UserDbSnapshot>(),
            BackupListF14.decodeUserDbSnapshots("", JdkBase64Codec),
        )
    }

    @Test
    fun duplicateNameRejected() {
        val dup = listOf(snap("pinyin", "a\t1\n"), snap("pinyin", "b\t1\n"))
        assertNull(BackupListF14.encodeUserDbSnapshots(dup, JdkBase64Codec))
        val encoded = BackupListF14.encodeUserDbSnapshots(listOf(snap("pinyin", "a\t1\n")), JdkBase64Codec)!!
        val tampered = "$encoded\n$encoded"
        assertNull(BackupListF14.decodeUserDbSnapshots(tampered, JdkBase64Codec))
    }

    @Test
    fun unsafeNameRejected() {
        for (bad in listOf("../x", "a/b", "a|b", "a\nb", "", ".", "..")) {
            assertNull(
                "name $bad must be rejected",
                BackupListF14.encodeUserDbSnapshots(listOf(snap(bad, "a\t1\n")), JdkBase64Codec),
            )
            assertTrue(
                "name $bad must be unsafe",
                !BackupListF14.isSafeUserDbDictName(bad),
            )
        }
    }

    @Test
    fun overPerDictLimitRejected() {
        val big = "x".repeat(BackupListF14.MAX_USERDB_DICT_BYTES + 1)
        assertNull(BackupListF14.encodeUserDbSnapshots(listOf(snap("pinyin", big)), JdkBase64Codec))
        // 恰好等于上限可收。
        val exact = "x".repeat(BackupListF14.MAX_USERDB_DICT_BYTES)
        assertTrue(BackupListF14.encodeUserDbSnapshots(listOf(snap("pinyin", exact)), JdkBase64Codec) != null)
    }

    @Test
    fun overTotalLimitRejected() {
        val chunk = "x".repeat(BackupListF14.MAX_USERDB_DICT_BYTES)
        val three = listOf(snap("a", chunk), snap("b", chunk), snap("c", chunk))
        assertNull(BackupListF14.encodeUserDbSnapshots(three, JdkBase64Codec))
    }

    @Test
    fun corruptChecksumRejected() {
        val encoded = BackupListF14.encodeUserDbSnapshots(listOf(snap("pinyin", "a\t1\n")), JdkBase64Codec)!!
        val parts = encoded.split("|")
        val tampered = listOf(parts[0], parts[1], "00000000", parts[3]).joinToString("|")
        assertNull(BackupListF14.decodeUserDbSnapshots(tampered, JdkBase64Codec))
    }

    @Test
    fun corruptBase64Rejected() {
        val encoded = BackupListF14.encodeUserDbSnapshots(listOf(snap("pinyin", "a\t1\n")), JdkBase64Codec)!!
        val parts = encoded.split("|")
        val tampered = listOf(parts[0], parts[1], parts[2], "!!!").joinToString("|")
        assertNull(BackupListF14.decodeUserDbSnapshots(tampered, JdkBase64Codec))
    }

    @Test
    fun manifestHasUserDbDictCount() {
        assertTrue(BackupManifest.MANIFEST_KEYS.contains("userdbDictCount"))
        val counts = com.jobeen.hime.data.backup.manifestCounts(
            prefsFiles = 1, prefsEntries = 2, clipboardCount = 3,
            clipboardGroupsCount = 4, phrasesCount = 5, prefersCount = 6,
            sortingsCount = 7, inputStatsPresent = true,
        )
        assertEquals(0, counts["userdbDictCount"])
        val withDicts = com.jobeen.hime.data.backup.manifestCounts(
            prefsFiles = 1, prefsEntries = 2, clipboardCount = 3,
            clipboardGroupsCount = 4, phrasesCount = 5, prefersCount = 6,
            sortingsCount = 7, inputStatsPresent = true, userdbDictCount = 2,
        )
        assertEquals(2, withDicts["userdbDictCount"])
        val manifest = BackupManifest(2, withDicts)
        assertTrue(manifest.validate(withDicts).isEmpty())
        assertEquals(1, manifest.validate(withDicts + ("userdbDictCount" to 1)).size)
    }
}
