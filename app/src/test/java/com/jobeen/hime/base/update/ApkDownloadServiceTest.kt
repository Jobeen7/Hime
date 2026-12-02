package com.jobeen.hime.base.update

import org.junit.Assert.assertEquals
import org.junit.Test

/** D07：进度百分比纯函数（总量未知不谎报、上下界夹紧）。 */
class ApkDownloadServiceTest {

    @Test
    fun progressPercent_normal() {
        assertEquals(0, ApkDownloadService.progressPercent(0, 100))
        assertEquals(50, ApkDownloadService.progressPercent(50, 100))
        assertEquals(100, ApkDownloadService.progressPercent(100, 100))
    }

    @Test
    fun progressPercent_unknownTotalReportsZero() {
        assertEquals(0, ApkDownloadService.progressPercent(50, 0))
        assertEquals(0, ApkDownloadService.progressPercent(50, -1))
    }

    @Test
    fun progressPercent_clamped() {
        assertEquals(100, ApkDownloadService.progressPercent(150, 100))
        assertEquals(0, ApkDownloadService.progressPercent(-10, 100))
    }
}
