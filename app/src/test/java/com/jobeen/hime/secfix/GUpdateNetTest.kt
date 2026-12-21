package com.jobeen.hime.secfix

import com.jobeen.hime.base.net.UpdateCheckResult
import com.jobeen.hime.base.net.VersionChecker
import com.jobeen.hime.base.net.redactUrlUserInfo
import com.jobeen.hime.base.update.ResumableAsset
import com.jobeen.hime.base.update.ResumableDownload
import com.jobeen.hime.base.update.WanxiangUpdateManager
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.testsupport.FakePrefs
import com.jobeen.hime.testsupport.runWithTempDir
import com.jobeen.hime.testsupport.runWithTempDirSuspend
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** G 组：URL 脱敏、Release 页校验、续传来源绑定、换位意图验真。 */
class GUpdateNetTest {

    @Test
    fun redactUrlUserInfo_passwordWithAtAndQueryToken_removed() {
        assertEquals(
            "https://example.com/dav/path",
            redactUrlUserInfo("https://user:p@ss@example.com/dav/path?token=secret#frag"),
        )
        assertEquals(
            "https://example.com/dav",
            redactUrlUserInfo("https://example.com/dav?token=secret"),
        )
    }

    @Test
    fun versionChecker_untrustedPageUrl_blanked() = runBlocking {
        val evil = VersionChecker.check("0.0.1") {
            """{"tag_name":"v0.0.2","prerelease":false,""" +
                """"html_url":"intent://evil","assets":[]}"""
        }
        assertEquals("", (evil as UpdateCheckResult.Available).pageUrl)
        val good = VersionChecker.check("0.0.1") {
            """{"tag_name":"v0.0.2","prerelease":false,""" +
                """"html_url":"https://github.com/Jobeen7/Hime/releases/v0.0.2","assets":[]}"""
        }
        assertEquals(
            "https://github.com/Jobeen7/Hime/releases/v0.0.2",
            (good as UpdateCheckResult.Available).pageUrl,
        )
    }

    @Test
    fun stripCrossHostHeaders_onlyCrossHost() {
        val request = Request.Builder()
            .url("https://other.example/file")
            .header("X-Api-Key", "secret")
            .header("Range", "bytes=5-")
            .build()
        val stripped = ResumableDownload.stripCrossHostHeaders(
            request, "origin.example", listOf("X-Api-Key"),
        )
        assertNull(stripped.header("X-Api-Key"))
        assertEquals("bytes=5-", stripped.header("Range"))
        val sameHost = Request.Builder()
            .url("https://origin.example/file")
            .header("X-Api-Key", "secret")
            .build()
        assertEquals(
            "secret",
            ResumableDownload.stripCrossHostHeaders(
                sameHost, "origin.example", listOf("X-Api-Key"),
            ).header("X-Api-Key"),
        )
    }

    @Test
    fun resumableCheckpoint_boundToSource() = runBlocking {
        runWithTempDirSuspend { root ->
            val files = ResumableDownload.ResumableFiles(root, "a.resume")
            fun clientFor(body: String) = OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK")
                    .header("ETag", "\"v1\"")
                    .body(body.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }.build()
            ResumableDownload.run(
                clientFor("first-content"),
                "https://a.example/file",
                ResumableAsset("fixture.bin", 13L, null),
                files,
            ) {}
            assertEquals("first-content", files.part.readText())
            // 同一暂存改下另一来源：不得把旧内容当新下载结果返回。
            ResumableDownload.run(
                clientFor("other-content"),
                "https://b.example/file",
                ResumableAsset("fixture.bin", 13L, null),
                files,
            ) {}
            assertEquals("other-content", files.part.readText())
        }
    }

    private fun writeDicts(parent: File, dirName: String, entries: Map<String, String>) {
        val dir = File(parent, dirName).apply { mkdirs() }
        entries.forEach { (name, content) -> File(dir, name).writeText(content) }
    }

    private fun dictFp(parent: File, dirName: String): String =
        WanxiangUpdateManager.dictsContentFingerprintBlocking(File(parent, dirName))

    @Test
    fun reconcile_unverifiedGramPartial_notInstalled() {
        runWithTempDir { root ->
            val gramRoot = File(root, "gram").apply { mkdirs() }
            writeDicts(root, "dicts", mapOf("a.dict.yaml" to "new-a"))
            writeDicts(root, "dicts.trash", mapOf("a.dict.yaml" to "old-a"))
            File(gramRoot, "wanxiang-lts-zh-hans.gram").writeText("old-gram")
            File(gramRoot, "wanxiang-lts-zh-hans.gram.wx.part").writeText("evil-gram")
            val intent = WanxiangUpdateManager.SwapIntent(
                version = "v99",
                dictFp = dictFp(root, "dicts"),
                gramFp = DigestUtil.sha256Hex("new-gram".toByteArray()),
            )
            WanxiangUpdateManager.writeSwapIntent(root, intent)
            val prefs = FakePrefs()
            val result = WanxiangUpdateManager.reconcileSwapIntent(
                root, gramRoot, prefs,
                WanxiangUpdateManager.UpdateTarget.Dir(root.name),
            )
            assertEquals(WanxiangUpdateManager.SwapRecovery.DICTS_ROLLED_BACK, result)
            assertEquals(
                "old-gram",
                File(gramRoot, "wanxiang-lts-zh-hans.gram").readText(),
            )
            assertEquals("old-a", File(root, "dicts/a.dict.yaml").readText())
            assertTrue(prefs.values.isEmpty())
        }
    }

    @Test
    fun reconcile_unverifiedStaging_notInstalled() {
        runWithTempDir { root ->
            val gramRoot = File(root, "gram").apply { mkdirs() }
            writeDicts(root, "dicts", mapOf("a.dict.yaml" to "old-a"))
            writeDicts(root, "dicts.staging", mapOf("a.dict.yaml" to "evil-a"))
            File(gramRoot, "wanxiang-lts-zh-hans.gram").writeText("new-gram")
            val intent = WanxiangUpdateManager.SwapIntent(
                version = "v99",
                dictFp = "0".repeat(64),
                gramFp = DigestUtil.sha256Hex("new-gram".toByteArray()),
            )
            WanxiangUpdateManager.writeSwapIntent(root, intent)
            val prefs = FakePrefs()
            val result = WanxiangUpdateManager.reconcileSwapIntent(
                root, gramRoot, prefs,
                WanxiangUpdateManager.UpdateTarget.Dir(root.name),
            )
            assertEquals(WanxiangUpdateManager.SwapRecovery.UNREPAIRED, result)
            assertEquals("old-a", File(root, "dicts/a.dict.yaml").readText())
            assertTrue(prefs.values.isEmpty())
        }
    }

    @Test
    fun reconcile_forgedIntentWithKey_rejected_signedIntentCompletes() {
        runWithTempDir { root ->
            val gramRoot = File(root, "gram").apply { mkdirs() }
            writeDicts(root, "dicts", mapOf("a.dict.yaml" to "new-a"))
            File(gramRoot, "wanxiang-lts-zh-hans.gram").writeText("new-gram")
            val intent = WanxiangUpdateManager.SwapIntent(
                version = "v99",
                dictFp = dictFp(root, "dicts"),
                gramFp = DigestUtil.sha256Hex("new-gram".toByteArray()),
            )
            val prefs = FakePrefs()
            WanxiangUpdateManager.ensureSwapIntentKey(prefs)
            // 伪造意图：指纹对得上现内容但无签名，不得写高版本记录。
            WanxiangUpdateManager.writeSwapIntent(root, intent)
            val forged = WanxiangUpdateManager.reconcileSwapIntent(
                root, gramRoot, prefs,
                WanxiangUpdateManager.UpdateTarget.Dir(root.name),
            )
            assertEquals(WanxiangUpdateManager.SwapRecovery.UNREPAIRED, forged)
            assertFalse(prefs.values.keys.any { it.endsWith("schema_version") })
            // 本机签名的意图正常收尾。
            WanxiangUpdateManager.writeSwapIntent(root, intent, prefs)
            val signed = WanxiangUpdateManager.reconcileSwapIntent(
                root, gramRoot, prefs,
                WanxiangUpdateManager.UpdateTarget.Dir(root.name),
            )
            assertEquals(WanxiangUpdateManager.SwapRecovery.COMPLETED, signed)
        }
    }

    @Test
    fun readSwapIntent_oversized_rejected() {
        runWithTempDir { root ->
            File(root, WanxiangUpdateManager.UPDATE_INTENT_FILE)
                .writeText("version=v1\n" + "x".repeat(8192))
            assertNull(WanxiangUpdateManager.readSwapIntent(root))
        }
    }
}
