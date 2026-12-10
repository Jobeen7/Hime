package com.jobeen.hime

import com.jobeen.hime.data.backup.BackupListF14
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S24：备份完成报告纯模型——四项清单标志即是否在内，超限明细与
 * 用户词库逐库明细原样带入（展示行格式化在 BackupActivity，
 * 需 Android 资源，不进 JVM 测试）。
 */
class BackupSectionReportTest {

    private fun flags(
        clipSyncConfigPresent: Boolean = true,
        voicePresetsPresent: Boolean = true,
        inputStatsPresent: Boolean = true,
        themesDirsPresent: Boolean = true,
    ) = BackupListF14.BackupListFlags(
        clipSyncConfigPresent = clipSyncConfigPresent,
        voicePresetsPresent = voicePresetsPresent,
        themesDirsPresent = themesDirsPresent,
        inputStatsPresent = inputStatsPresent,
    )

    @Test
    fun flagsMapToIncluded() {
        val report = BackupListF14.buildSectionReport(
            flags = flags(
                clipSyncConfigPresent = true,
                voicePresetsPresent = false,
                inputStatsPresent = true,
                themesDirsPresent = false,
            ),
            inputStatsSkip = null,
            themesSkips = emptyList(),
            userDbIncludedCount = 2,
            userDbSkips = emptyList(),
            userDbEngineUnavailable = false,
        )
        assertTrue(report.clipSyncConfigIncluded)
        assertFalse(report.voicePresetsIncluded)
        assertTrue(report.inputStatsIncluded)
        assertFalse(report.themesIncluded)
        assertEquals(2, report.userDbIncludedCount)
        assertTrue(report.userDbSkips.isEmpty())
        assertFalse(report.userDbEngineUnavailable)
    }

    @Test
    fun skipsPassThrough() {
        val statsSkip = BackupListF14.SectionSkip(
            BackupListF14.SectionSkipReason.OVER_LIMIT,
            actualBytes = 1_500_000L,
            limitBytes = 1_048_576L,
        )
        val themesSkips = listOf(
            BackupListF14.SectionSkip(
                BackupListF14.SectionSkipReason.OVER_LIMIT,
                actualBytes = 9_000_000L,
                limitBytes = 8_388_608L,
                section = BackupListF14.THEME_ROOT_THEMES,
            ),
        )
        val userDbSkips = listOf(
            BackupListF14.UserDbSkip(
                "big",
                BackupListF14.SectionSkipReason.OVER_LIMIT,
                actualBytes = 13_000_000L,
                limitBytes = 12_582_912L,
            ),
            BackupListF14.UserDbSkip(
                "bad",
                BackupListF14.SectionSkipReason.EXPORT_FAILED,
            ),
        )
        val report = BackupListF14.buildSectionReport(
            flags = flags(),
            inputStatsSkip = statsSkip,
            themesSkips = themesSkips,
            userDbIncludedCount = 1,
            userDbSkips = userDbSkips,
            userDbEngineUnavailable = false,
        )
        assertEquals(statsSkip, report.inputStatsSkip)
        assertEquals(themesSkips, report.themesSkips)
        assertEquals(userDbSkips, report.userDbSkips)
    }

    @Test
    fun userDbSkipSummaryGroupsByReason() {
        val skips = listOf(
            BackupListF14.UserDbSkip("a", BackupListF14.SectionSkipReason.OVER_LIMIT),
            BackupListF14.UserDbSkip("b", BackupListF14.SectionSkipReason.OVER_LIMIT),
            BackupListF14.UserDbSkip("c", BackupListF14.SectionSkipReason.EXPORT_FAILED),
        )
        val summary = BackupListF14.userDbSkipSummary(skips)
        assertEquals(2, summary[BackupListF14.SectionSkipReason.OVER_LIMIT])
        assertEquals(1, summary[BackupListF14.SectionSkipReason.EXPORT_FAILED])
        assertTrue(BackupListF14.userDbSkipSummary(emptyList()).isEmpty())
    }

    @Test
    fun engineUnavailableFlagPassesThrough() {
        val report = BackupListF14.buildSectionReport(
            flags = flags(),
            inputStatsSkip = null,
            themesSkips = emptyList(),
            userDbIncludedCount = 0,
            userDbSkips = emptyList(),
            userDbEngineUnavailable = true,
        )
        assertTrue(report.userDbEngineUnavailable)
    }
}
