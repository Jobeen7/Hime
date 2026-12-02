// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import com.jobeen.hime.data.manager.SchemeDownload
import org.junit.Assert.*
import org.junit.Test
class MultilangInstallTest {
    @Test fun statusOfOnlyJyutping() {
        assertEquals(MultilangInstall.SchemeStatus.INSTALLED, MultilangInstall.statusOf("jyutping", setOf("jyutping")))
        assertEquals(MultilangInstall.SchemeStatus.NOT_INSTALLED, MultilangInstall.statusOf("jyutping", setOf("wubi86")))
        assertEquals(MultilangInstall.SchemeStatus.NOT_INSTALLED, MultilangInstall.statusOf("jyutping", emptySet()))
        for (id in listOf("ja-jaroomaji", "ko-hangul", "wubi86", "zhuyin", "western", "nope", "")) {
            assertEquals("should be NOT_CONNECTED: $id", MultilangInstall.SchemeStatus.NOT_CONNECTED, MultilangInstall.statusOf(id, setOf(id)))
        }
    }
    @Test fun planDownloadOnlyJyutpingAndHttps() {
        val ready = MultilangInstall.planDownload("jyutping", "https://example.com/jyutping.zip")
        assertTrue(ready is MultilangInstall.DownloadPlan.Ready)
        assertEquals("https://example.com/jyutping.zip", (ready as MultilangInstall.DownloadPlan.Ready).url)
        assertTrue(MultilangInstall.planDownload("wubi86", "https://example.com/wubi86.zip") is MultilangInstall.DownloadPlan.NotConnected)
        assertTrue(MultilangInstall.planDownload("nope", "https://example.com/x.zip") is MultilangInstall.DownloadPlan.NotConnected)
        val http = MultilangInstall.planDownload("jyutping", "http://example.com/jyutping.zip")
        assertTrue(http is MultilangInstall.DownloadPlan.InvalidUrl)
        assertEquals(SchemeDownload.UrlInvalidReason.NOT_HTTPS, (http as MultilangInstall.DownloadPlan.InvalidUrl).reason)
        val empty = MultilangInstall.planDownload("jyutping", "  ")
        assertTrue(empty is MultilangInstall.DownloadPlan.InvalidUrl)
        assertEquals(SchemeDownload.UrlInvalidReason.EMPTY, (empty as MultilangInstall.DownloadPlan.InvalidUrl).reason)
    }
    @Test fun packageHasSchemeRootOnly() {
        assertTrue(MultilangInstall.packageHasScheme(listOf("jyutping.schema.yaml", "jyutping.dict.yaml"), "jyutping"))
        assertFalse(MultilangInstall.packageHasScheme(listOf("sub/jyutping.schema.yaml"), "jyutping"))
        assertFalse(MultilangInstall.packageHasScheme(listOf("wubi86.schema.yaml"), "jyutping"))
        assertFalse(MultilangInstall.packageHasScheme(listOf("jyutping.schema.yaml"), "wubi86"))
        assertFalse(MultilangInstall.packageHasScheme(emptyList(), "jyutping"))
    }
    @Test fun installTransactional() {
        val base = setOf("wubi86")
        val ok = MultilangInstall.install(base, "jyutping", packageVerified = true)
        assertTrue(ok is MultilangInstall.InstallOutcome.Installed)
        assertEquals(setOf("wubi86", "jyutping"), (ok as MultilangInstall.InstallOutcome.Installed).installed)
        assertTrue(MultilangInstall.install(base, "jyutping", packageVerified = false) is MultilangInstall.InstallOutcome.VerifyFailed)
        assertTrue(MultilangInstall.install(base, "wubi86", packageVerified = true) is MultilangInstall.InstallOutcome.NotConnected)
        assertTrue(MultilangInstall.install(base, "nope", packageVerified = true) is MultilangInstall.InstallOutcome.NotConnected)
        // 已装再装：原集合返回，不重复
        val again = MultilangInstall.install(setOf("jyutping"), "jyutping", packageVerified = true)
        assertEquals(setOf("jyutping"), (again as MultilangInstall.InstallOutcome.Installed).installed)
    }
    @Test fun switchTargetGatedOnInstalled() {
        assertEquals("jyutping", MultilangInstall.switchTarget(setOf("jyutping"), "jyutping"))
        assertNull(MultilangInstall.switchTarget(emptySet(), "jyutping"))
        assertNull(MultilangInstall.switchTarget(setOf("jyutping"), "wubi86"))
        assertNull(MultilangInstall.switchTarget(setOf("wubi86"), "wubi86"))
        assertNull(MultilangInstall.switchTarget(setOf("jyutping"), "nope"))
    }
}
