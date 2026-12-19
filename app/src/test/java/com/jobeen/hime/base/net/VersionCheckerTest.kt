package com.jobeen.hime.base.net

import com.jobeen.hime.base.update.WanxiangUpdateManager
import com.jobeen.hime.data.manager.SchemePackageImport
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** B-L4：版本比较把非数字段当 0 的旧口径——预发布须小于正式版。 */
class VersionCheckerTest {

    @Test
    fun hasDownloadAnchors_requiresBothShaAndSize() {
        val sha = "a".repeat(64)
        assertTrue(VersionChecker.hasDownloadAnchors(sha, 100L))
        assertFalse(VersionChecker.hasDownloadAnchors("", 100L))
        assertFalse(VersionChecker.hasDownloadAnchors(sha, 0L))
        assertFalse(VersionChecker.hasDownloadAnchors("", 0L))
    }

    @Test
    fun prerelease_isLessThanRelease() {
        assertTrue(VersionChecker.compareVersions("1.1.18-beta", "1.1.18") < 0)
        assertTrue(VersionChecker.compareVersions("1.1.18", "1.1.18-beta") > 0)
        assertTrue(VersionChecker.compareVersions("1.1.18-rc1", "1.1.18-rc2") < 0)
        assertTrue(VersionChecker.compareVersions("1.1.18-rc1", "1.1.18") < 0)
    }

    @Test
    fun plainNumeric_unchangedSemantics() {
        assertEquals(0, VersionChecker.compareVersions("1.1.18", "1.1.18"))
        assertTrue(VersionChecker.compareVersions("1.1.19", "1.1.18") > 0)
        assertTrue(VersionChecker.compareVersions("1.1.18", "1.1.19") < 0)
        assertTrue(VersionChecker.compareVersions("1.1", "1.1.0") == 0)
        assertTrue(VersionChecker.compareVersions("1.10", "1.9") > 0)
    }

    @Test
    fun nonNumericSegment_notTreatedAsZero() {
        // 旧口径 "LTS" 整段当 0；新口径按前导数字＋后缀比，
        // 非数字版本仍小于数字版本，但不再与 0.0.0 判相等
        assertTrue(VersionChecker.compareVersions("LTS", "18.1.7") < 0)
        assertTrue(VersionChecker.compareVersions("1.1.18-alpha", "1.1.18-beta") < 0)
    }

    @Test
    fun callTimeout_isBounded() {
        // B-L10：HttpUtil client 须有总时长上限
        assertEquals(120_000L, HttpUtil.clientCallTimeoutMs)
    }

    /**
     * 守门测试（D 批 B-C2）：三份版本比较收敛到 VersionChecker 后，
     * 三个入口对同一张表必须判出同一符号；v/V 前缀一律脱掉再比。
     * 任一入口悄悄改口径即红。
     */
    @Test
    fun allThreeEntries_agreeOnSameTable() {
        val cases = listOf(
            Triple("v1.2.3", "1.2.3", 0),
            Triple("V18.0.15", "18.0.15", 0),
            Triple("v1.2.4", "1.2.3", 1),
            Triple("1.2.3", "v1.2.4", -1),
            Triple("1.1.18-beta", "1.1.18", -1),
            Triple("v18.1.12-rc1", "18.1.12", -1),
            Triple("1.1", "1.1.0", 0),
            Triple("1.10", "1.9", 1),
        )
        for ((left, right, expectedSign) in cases) {
            val a = VersionChecker.compareVersions(left, right)
            val b = WanxiangUpdateManager.compareVersions(left, right)
            val c = SchemePackageImport.compareVersions(left, right)
            assertEquals("VersionChecker($left,$right)", expectedSign, a.compareTo(0))
            assertEquals("Wanxiang($left,$right)", a, b)
            assertEquals("SchemePackageImport($left,$right)", a, c)
        }
    }

    // ── 检查更新：无已发布正式版（全草稿预览）时 /releases/latest
    // 返回 404，这不是网络失败，应报已是最新；真失败才报失败。 ──

    @Test
    fun check_noPublishedRelease404_isLatestNotFailed() = runBlocking {
        val result = VersionChecker.check("0.0.1.12") {
            throw HttpUtil.ApiException(404, "HTTP 404")
        }
        assertEquals(UpdateCheckResult.Latest, result)
    }

    @Test
    fun check_httpErrorOtherThan404_isFailed() = runBlocking {
        val result = VersionChecker.check("0.0.1.12") {
            throw HttpUtil.ApiException(403, "HTTP 403")
        }
        assertEquals(UpdateCheckResult.Failed, result)
    }

    @Test
    fun check_networkFailure_isFailed() = runBlocking {
        val result = VersionChecker.check("0.0.1.12") {
            throw IOException("timeout")
        }
        assertEquals(UpdateCheckResult.Failed, result)
    }

    @Test
    fun check_malformedBody_isFailed() = runBlocking {
        val result = VersionChecker.check("0.0.1.12") { "not json" }
        assertEquals(UpdateCheckResult.Failed, result)
    }

    @Test
    fun check_prereleaseOnly_isLatestNotFailed() = runBlocking {
        val result = VersionChecker.check("0.0.1.12") {
            """{"tag_name":"v0.0.2","prerelease":true,"html_url":"https://example.com/r","assets":[]}"""
        }
        assertEquals(UpdateCheckResult.Latest, result)
    }

    @Test
    fun check_newerPublishedRelease_isAvailableWithDownload() = runBlocking {
        val sha = "a".repeat(64)
        val result = VersionChecker.check("0.0.1.12") {
            """{"tag_name":"v0.0.2","prerelease":false,"html_url":"https://github.com/Jobeen7/Hime/releases/tag/v0.0.2","assets":[{"name":"app-full-release.apk","size":123,"browser_download_url":"https://example.com/app.apk","digest":"sha256:$sha"}]}"""
        }
        val available = result as UpdateCheckResult.Available
        assertEquals("0.0.2", available.version)
        assertEquals("https://example.com/app.apk", available.apkUrl)
        assertEquals("https://github.com/Jobeen7/Hime/releases/tag/v0.0.2", available.pageUrl)
        assertEquals(sha, available.apkSha256)
    }

    @Test
    fun check_sameOrOlderPublishedRelease_isLatest() = runBlocking {
        val body =
            """{"tag_name":"v0.0.1","prerelease":false,"html_url":"https://example.com/r","assets":[]}"""
        assertEquals(
            UpdateCheckResult.Latest,
            VersionChecker.check("0.0.1.12") { body },
        )
        assertEquals(
            UpdateCheckResult.Latest,
            VersionChecker.check("0.0.1") { body },
        )
    }

    @Test
    fun check_cancellationPropagates() = runBlocking {
        try {
            VersionChecker.check("0.0.1.12") { throw CancellationException("cancelled") }
            fail("CancellationException must propagate, not become Failed")
        } catch (expected: CancellationException) {
            // 预期：取消穿透，不吞成检查失败。
        }
    }
}
