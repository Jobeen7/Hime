// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F14 备份清单对齐单测（纯函数）：四项标志按载荷实际内容算、
 * 剪贴板同步口令键剔除、皮肤段编解码与篡改拒绝。
 */
class BackupListF14Test {

    // ---------------- 四项清单标志 ----------------

    @Test
    fun flagsAllAbsent() {
        val f = BackupListF14.flagsFor(emptySet(), hasInputStats = false, hasThemesSection = false)
        assertFalse(f.clipSyncConfigPresent)
        assertFalse(f.voicePresetsPresent)
        assertFalse(f.themesDirsPresent)
        assertFalse(f.inputStatsPresent)
    }

    @Test
    fun flagsClipSyncOnlyWhenTablePresent() {
        val without = BackupListF14.flagsFor(
            setOf("keyboard", "user_dict_sync"), hasInputStats = false, hasThemesSection = false,
        )
        assertFalse(without.clipSyncConfigPresent)
        val with = BackupListF14.flagsFor(
            setOf("keyboard", "clipboard_sync"), hasInputStats = false, hasThemesSection = false,
        )
        assertTrue(with.clipSyncConfigPresent)
    }

    @Test
    fun flagsVoicePresetSelectedModelCounts() {
        val f = BackupListF14.flagsFor(
            setOf("asr_model"), hasInputStats = false, hasThemesSection = false,
        )
        assertTrue(f.voicePresetsPresent)
    }

    @Test
    fun flagsVoicePresetClientConfigCounts() {
        val f = BackupListF14.flagsFor(
            setOf("speech_client"), hasInputStats = false, hasThemesSection = false,
        )
        assertTrue(f.voicePresetsPresent)
    }

    @Test
    fun flagsVoiceDownloadRecordsDoNotCount() {
        // speech_model_prefs 是下载记录（设备本地状态），不是语音预设。
        val f = BackupListF14.flagsFor(
            setOf("speech_model_prefs"), hasInputStats = false, hasThemesSection = false,
        )
        assertFalse(f.voicePresetsPresent)
    }

    @Test
    fun flagsThemesOnlyWhenSectionPresent() {
        val without = BackupListF14.flagsFor(
            emptySet(), hasInputStats = false, hasThemesSection = false,
        )
        assertFalse(without.themesDirsPresent)
        val with = BackupListF14.flagsFor(
            emptySet(), hasInputStats = false, hasThemesSection = true,
        )
        assertTrue(with.themesDirsPresent)
    }

    @Test
    fun flagsInputStats() {
        val f = BackupListF14.flagsFor(
            emptySet(), hasInputStats = true, hasThemesSection = false,
        )
        assertTrue(f.inputStatsPresent)
    }

    // ---------------- 口令键剔除 ----------------

    @Test
    fun stripSecretKeysOnlyForClipSync() {
        val keys = setOf("server_address", "username", "password")
        val stripped = BackupListF14.stripSecretKeys("clipboard_sync", keys, setOf("password"))
        assertEquals(setOf("server_address", "username"), stripped)
        val kept = BackupListF14.stripSecretKeys("other_prefs", keys, setOf("password"))
        assertEquals(keys, kept)
    }

    // ---------------- 皮肤段编解码 ----------------

    private fun sampleFiles() = listOf(
        BackupListF14.ThemeFile("themes/themes.json", """{"name":"t"}""".toByteArray(Charsets.UTF_8)),
        BackupListF14.ThemeFile("skin_library/index.json", "{}".toByteArray(Charsets.UTF_8)),
        BackupListF14.ThemeFile("skin_library/skins/a.zip", ByteArray(256) { it.toByte() }),
        BackupListF14.ThemeFile("skin_library/assets/empty.bin", ByteArray(0)),
    )

    @Test
    fun themesRoundTrip() {
        val files = sampleFiles()
        val encoded = BackupListF14.encodeThemeFiles(files)!!
        val decoded = BackupListF14.decodeThemeFiles(encoded)!!
        assertEquals(files.size, decoded.size)
        for ((want, got) in files.zip(decoded)) {
            assertEquals(want.relPath, got.relPath)
            assertTrue(want.bytes.contentEquals(got.bytes))
        }
    }

    @Test
    fun themesEmptyListRoundTrip() {
        val encoded = BackupListF14.encodeThemeFiles(emptyList())!!
        assertEquals("", encoded)
        assertEquals(emptyList<BackupListF14.ThemeFile>(), BackupListF14.decodeThemeFiles(encoded))
    }

    @Test
    fun themesTamperedContentReturnsNull() {
        val encoded = BackupListF14.encodeThemeFiles(sampleFiles())!!
        // 改 base64 段里一个字符（仍为合法 base64 字符）：内容变，
        // fnv1a 校验和对不上，整段判损坏。
        val lines = encoded.split("\n").toMutableList()
        val parts = lines[0].split("|").toMutableList()
        val b64 = parts[3]
        val replacement = if (b64[0] == 'A') 'B' else 'A'
        parts[3] = replacement + b64.substring(1)
        lines[0] = parts.joinToString("|")
        assertNull(BackupListF14.decodeThemeFiles(lines.joinToString("\n")))
    }

    @Test
    fun themesTamperedChecksumReturnsNull() {
        val encoded = BackupListF14.encodeThemeFiles(sampleFiles())!!
        val lines = encoded.split("\n").toMutableList()
        val parts = lines[0].split("|").toMutableList()
        parts[2] = "00000000"
        lines[0] = parts.joinToString("|")
        assertNull(BackupListF14.decodeThemeFiles(lines.joinToString("\n")))
    }

    @Test
    fun themesTamperedBase64ReturnsNull() {
        val encoded = BackupListF14.encodeThemeFiles(sampleFiles())!!
        val lines = encoded.split("\n").toMutableList()
        val parts = lines[0].split("|").toMutableList()
        parts[3] = "!!!not-base64!!!"
        lines[0] = parts.joinToString("|")
        assertNull(BackupListF14.decodeThemeFiles(lines.joinToString("\n")))
    }

    @Test
    fun themesBadLineReturnsNull() {
        assertNull(BackupListF14.decodeThemeFiles("themes/a.json|3|deadbeef"))
        assertNull(BackupListF14.decodeThemeFiles("themes/a.json|not-a-number|deadbeef|eA=="))
        assertNull(BackupListF14.decodeThemeFiles("themes/a.json|1|deadbeef|eA==|extra"))
        assertNull(BackupListF14.decodeThemeFiles("\n"))
    }

    @Test
    fun themesUnsafePathRejected() {
        assertNull(
            BackupListF14.encodeThemeFiles(
                listOf(BackupListF14.ThemeFile("../evil.json", byteArrayOf(1))),
            ),
        )
        assertNull(
            BackupListF14.encodeThemeFiles(
                listOf(BackupListF14.ThemeFile("/abs.json", byteArrayOf(1))),
            ),
        )
        assertNull(
            BackupListF14.encodeThemeFiles(
                listOf(BackupListF14.ThemeFile("other/x.json", byteArrayOf(1))),
            ),
        )
        assertNull(
            BackupListF14.encodeThemeFiles(
                listOf(BackupListF14.ThemeFile("themes/../evil.json", byteArrayOf(1))),
            ),
        )
        assertNull(
            BackupListF14.encodeThemeFiles(
                listOf(BackupListF14.ThemeFile("themes/", byteArrayOf(1))),
            ),
        )
        assertFalse(BackupListF14.isSafeThemePath("themes//x.json"))
        assertFalse(BackupListF14.isSafeThemePath("themes\\x.json"))
    }

    @Test
    fun themesDuplicatePathRejected() {
        val encoded = BackupListF14.encodeThemeFiles(
            listOf(
                BackupListF14.ThemeFile("themes/a.json", byteArrayOf(1)),
                BackupListF14.ThemeFile("themes/a.json", byteArrayOf(2)),
            ),
        )
        assertNull(encoded)
        val single = BackupListF14.encodeThemeFiles(
            listOf(BackupListF14.ThemeFile("themes/a.json", byteArrayOf(1))),
        )!!
        assertNull(BackupListF14.decodeThemeFiles("$single\n$single"))
    }

    @Test
    fun themesOversizeRejected() {
        val big = BackupListF14.ThemeFile(
            "skin_library/big.bin",
            ByteArray(BackupListF14.MAX_THEMES_BYTES + 1),
        )
        assertNull(BackupListF14.encodeThemeFiles(listOf(big)))
        // 解码侧同样拒：手工拼一段超限内容（两文件合计超限）。
        val half = ByteArray(BackupListF14.MAX_THEMES_BYTES / 2 + 1)
        val a = BackupListF14.ThemeFile("themes/a.bin", half)
        val b = BackupListF14.ThemeFile("themes/b.bin", half)
        assertNull(BackupListF14.encodeThemeFiles(listOf(a, b)))
    }

    @Test
    fun themesSafePathsAccepted() {
        assertTrue(BackupListF14.isSafeThemePath("themes/themes.json"))
        assertTrue(BackupListF14.isSafeThemePath("skin_library/skins/deep/a.zip"))
        assertFalse(BackupListF14.isSafeThemePath("skin_library"))
        assertFalse(BackupListF14.isSafeThemePath(""))
    }

    // ---------------- 回滚孤儿判定 ----------------

    @Test
    fun orphanThemePaths() {
        val current = setOf("themes/a.json", "skin_library/b.json", "themes/c.json")
        val snapshot = setOf("themes/a.json", "skin_library/b.json")
        assertEquals(setOf("themes/c.json"), BackupListF14.orphanThemePaths(current, snapshot))
        assertEquals(emptySet<String>(), BackupListF14.orphanThemePaths(snapshot, snapshot))
    }

    // ---------------- base64 ----------------

    @Test
    fun b64RoundTripAllBytes() {
        val all = ByteArray(256) { it.toByte() }
        val encoded = BackupListF14.b64Encode(all)
        assertTrue(BackupListF14.b64Decode(encoded)!!.contentEquals(all))
        assertEquals("", BackupListF14.b64Encode(ByteArray(0)))
        assertTrue(BackupListF14.b64Decode("")!!.isEmpty())
        assertNull(BackupListF14.b64Decode("abc"))
        assertNull(BackupListF14.b64Decode("****"))
    }
}
