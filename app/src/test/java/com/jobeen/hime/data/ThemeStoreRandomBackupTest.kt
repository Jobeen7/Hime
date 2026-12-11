// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.theme.ReadableTheme
import com.jobeen.hime.testsupport.tempDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I9 守门：随机主题应用前，当前配色须备份到单槽（落盘，下次随机覆盖，
 * 不进历史栈）；损坏／缺失的备份文件读作无备份（恢复行置灰）。
 */
class ThemeStoreRandomBackupTest {

    private fun sampleTheme() = KeyboardColors.ColorScheme(
        keyBackground = 0xFF112233.toInt(),
        keyPressed = 0xFF445566.toInt(),
        keyBorderStroke = 0x00000000,
        specialKeyBackground = 0xFF778899.toInt(),
        specialKeyPressed = 0xFFAABBCC.toInt(),
        specialKeyBorderStroke = 0x00000000,
        accentKeyBackground = 0xFFDDEEFF.toInt(),
        accentKeyPressed = 0xFF001122.toInt(),
        accentKeyBorderStroke = 0x00000000,
        keyText = 0xFF334455.toInt(),
        specialKeyText = 0xFF667788.toInt(),
        accentKeyText = 0xFF99AABB.toInt(),
        altText = 0xFFCCDDEE.toInt(),
        background = 0xFFEEFF00.toInt(),
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = 0xFF112233.toInt(),
            toolbarText = 0xFF334455.toInt(),
            toolbarActived = 0xFFDDEEFF.toInt(),
            toolbarIcon = 0xFF667788.toInt(),
            candidateBackground = 0xFF99AABB.toInt(),
            candidateText = 0xFF334455.toInt(),
            candidateIndex = 0xFF667788.toInt(),
            candidateDivider = 0xFF99AABB.toInt(),
            toolbarPressed = 0xFF334455.toInt(),
        ),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = 0xFF112233.toInt(),
            textColor = 0xFF334455.toInt(),
            secondaryTextColor = 0xFF667788.toInt(),
        ),
    ).let { scheme ->
        com.jobeen.hime.data.keyboard.theme.KeyboardTheme(
            id = "backup-source",
            name = "备份源主题",
            colors = scheme,
        )
    }

    @Test fun saveLoad_roundTripsThemeAndActivation() {
        val dir = tempDir()
        try {
            val backup = ThemeStore.RandomBackup(
                theme = ReadableTheme.from(sampleTheme()),
                skinId = "some-skin",
                packFamilyId = null,
            )
            assertTrue(ThemeStore.saveRandomBackup(dir, backup))
            assertEquals(backup, ThemeStore.loadRandomBackup(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun secondSave_overwritesSingleSlot() {
        val dir = tempDir()
        try {
            val first = ThemeStore.RandomBackup(theme = ReadableTheme.from(sampleTheme()))
            val second = ThemeStore.RandomBackup(
                theme = ReadableTheme.from(sampleTheme().copy(id = "second", name = "第二次")),
                packFamilyId = "pack:second",
            )
            assertTrue(ThemeStore.saveRandomBackup(dir, first))
            assertTrue(ThemeStore.saveRandomBackup(dir, second))
            assertEquals(second, ThemeStore.loadRandomBackup(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun missingFile_returnsNull() {
        val dir = tempDir()
        try {
            assertNull(ThemeStore.loadRandomBackup(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun corruptFile_returnsNull() {
        val dir = tempDir()
        try {
            dir.mkdirs()
            java.io.File(dir, "random-backup.json").writeText("{ corrupt !!")
            assertNull(ThemeStore.loadRandomBackup(dir))
        } finally {
            dir.deleteRecursively()
        }
    }
}
