package com.jobeen.hime.base.update

import android.content.SharedPreferences
import java.io.IOException
import com.jobeen.hime.base.util.DigestUtil
import java.io.File
import java.nio.file.Files
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-L4（版本比较）／B-L5（内置版本兜底）／B-M6（临时包清理）／
 * B-M3（中断恢复按根修复）／G5（换位意图记录与启动调和）。
 */
class WanxiangUpdateManagerTest {

    // ---- 内存版 SharedPreferences（JUnit-only、无 Robolectric/Mockito；
    // 与 UpdateHostsTest 同模式，单测内自备一份） ----

    private class FakePrefs : SharedPreferences {
        val values = mutableMapOf<String, Any?>()
        override fun getAll(): Map<String, *> = values.toMap()
        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
            @Suppress("UNCHECKED_CAST") (values[key] as? Set<String> ?: defValues)
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long =
            values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float =
            values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = key in values
        override fun edit(): SharedPreferences.Editor = FakeEditor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = Unit

        private inner class FakeEditor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var cleared = false
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: Set<String>?) = apply { pending[k] = v }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { cleared = true; pending.clear() }
            override fun commit(): Boolean {
                if (cleared) values.clear()
                for ((k, v) in pending) {
                    if (v == null) values.remove(k) else values[k] = v
                }
                return true
            }
            override fun apply() {
                commit()
            }
        }
    }

    private fun runWithTempDir(block: (File) -> Unit) {
        val root = Files.createTempDirectory("wum-test-").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun runWithTwoTempDirs(block: (root: File, gramRoot: File) -> Unit) {
        val root = Files.createTempDirectory("wum-root-").toFile()
        val gramRoot = Files.createTempDirectory("wum-gram-").toFile()
        try {
            block(root, gramRoot)
        } finally {
            root.deleteRecursively()
            gramRoot.deleteRecursively()
        }
    }

    // ---- G5 单测脚手架：词库目录与模型文件 ----

    private fun writeDicts(parent: File, dirName: String, entries: Map<String, String>) {
        val dir = File(parent, dirName).apply { mkdirs() }
        entries.forEach { (name, content) -> File(dir, name).writeText(content) }
    }

    private fun dictFp(parent: File, dirName: String = "dicts"): String =
        WanxiangUpdateManager.dictsContentFingerprintBlocking(File(parent, dirName))

    private fun writeGram(gramRoot: File, content: String, partial: Boolean = false): File {
        val name = "wanxiang-lts-zh-hans.gram" + if (partial) ".wx.part" else ""
        return File(gramRoot, name).apply { writeText(content) }
    }

    private fun gramFp(file: File): String = DigestUtil.sha256Hex(file)

    private fun fingerprintOfDicts(entries: Map<String, String>): String {
        val tmp = Files.createTempDirectory("wum-fp-").toFile()
        try {
            writeDicts(tmp, "dicts", entries)
            return dictFp(tmp)
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun fingerprintOfGram(content: String): String {
        val tmp = Files.createTempDirectory("wum-fp-").toFile()
        try {
            return gramFp(writeGram(tmp, content))
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun newIntent(): WanxiangUpdateManager.SwapIntent =
        WanxiangUpdateManager.SwapIntent(
            version = "v18.1.15",
            dictFp = fingerprintOfDicts(NEW_DICTS),
            gramFp = fingerprintOfGram(NEW_GRAM),
            gramPublishedAt = NEW_PUB,
        )

    private companion object {
        val OLD_DICTS = mapOf("a.dict.yaml" to "old-a")
        val NEW_DICTS = mapOf("a.dict.yaml" to "new-a", "b.dict.yaml" to "new-b")
        const val OLD_GRAM = "old-gram-content"
        const val NEW_GRAM = "new-gram-content"
        const val NEW_PUB = "2026-02-01T00:00:00Z"
    }

    // ---- B-L4 ----

    @Test
    fun compareVersions_prereleaseIsLessThanRelease() {
        assertTrue(WanxiangUpdateManager.compareVersions("v18.1.12-rc1", "v18.1.12") < 0)
        assertTrue(WanxiangUpdateManager.compareVersions("v18.1.12", "v18.1.12-rc1") > 0)
        assertTrue(WanxiangUpdateManager.compareVersions("v18.1.12-rc1", "v18.1.12-rc2") < 0)
        assertTrue(WanxiangUpdateManager.compareVersions("1.1.18-beta", "1.1.18") < 0)
    }

    @Test
    fun compareVersions_plainNumericUnchanged() {
        assertEquals(0, WanxiangUpdateManager.compareVersions("v18.1.7", "18.1.7"))
        assertTrue(WanxiangUpdateManager.compareVersions("18.1.7", "18.1.6") > 0)
        assertTrue(WanxiangUpdateManager.compareVersions("1.0", "1.0.1") < 0)
        assertTrue(WanxiangUpdateManager.compareVersions("LTS", "18.1.7") < 0)
    }

    // ---- B-L5 ----

    @Test
    fun builtinVersion_matchesBundledResource() {
        // resource.zip 内 shared/version.txt 为 18.1.14
        // （D-L3：内置已升 .14，常量曾滞后一版停在 v18.1.12）
        assertEquals("v18.1.14", WanxiangUpdateManager.BUILTIN_SCHEMA_VERSION)
    }

    // ---- B-M6 ----

    @Test
    fun deleteTempPackageFiles_removesOnlyNamedVariant() {
        runWithTempDir { workDir ->
            for (name in listOf("rime-wanxiang-lite.zip", "rime-wanxiang-base.zip", "rime-wanxiang-pure.zip")) {
                File(workDir, name).writeText("zip")
                File(workDir, "$name.part").writeText("part")
            }
            File(workDir, "keep.txt").writeText("keep")
            WanxiangUpdateManager.deleteTempPackageFiles(workDir, "rime-wanxiang-base.zip")
            assertFalse(File(workDir, "rime-wanxiang-base.zip").exists())
            assertFalse(File(workDir, "rime-wanxiang-base.zip.part").exists())
            assertTrue(File(workDir, "rime-wanxiang-lite.zip").exists())
            assertTrue(File(workDir, "rime-wanxiang-lite.zip.part").exists())
            assertTrue(File(workDir, "rime-wanxiang-pure.zip").exists())
            assertTrue(File(workDir, "rime-wanxiang-pure.zip.part").exists())
            assertTrue(File(workDir, "keep.txt").exists())
        }
    }

    // ---- B-M3（按根修复；目录枚举本身在 recoverInterruptedUpdateInternal 内） ----

    @Test
    fun recoverDictsRoot_missingDictsRestoresTrash() {
        runWithTempDir { root ->
            val trash = File(root, "dicts.trash").apply { mkdirs() }
            File(trash, "wanxiang.dict.yaml").writeText("dict")
            WanxiangUpdateManager.recoverDictsRoot(root)
            assertTrue(File(root, "dicts/wanxiang.dict.yaml").isFile)
            assertFalse(File(root, "dicts.trash").exists())
        }
    }

    @Test
    fun recoverDictsRoot_dictsPresentDeletesTrash() {
        runWithTempDir { root ->
            File(root, "dicts").apply { mkdirs() }
            File(root, "dicts/current.dict.yaml").writeText("current")
            File(root, "dicts.trash").apply { mkdirs() }
            File(root, "dicts.trash/old.dict.yaml").writeText("old")
            WanxiangUpdateManager.recoverDictsRoot(root)
            assertTrue(File(root, "dicts/current.dict.yaml").isFile)
            assertFalse(File(root, "dicts.trash").exists())
        }
    }

    @Test
    fun recoverDictsRoot_clearsStagingAndIsNoopWhenClean() {
        runWithTempDir { root ->
            File(root, "dicts").apply { mkdirs() }
            File(root, "dicts.staging").apply { mkdirs() }
            File(root, "dicts.staging/x.dict.yaml").writeText("x")
            WanxiangUpdateManager.recoverDictsRoot(root)
            assertFalse(File(root, "dicts.staging").exists())
            assertTrue(File(root, "dicts").isDirectory)
            // 再跑一次：干净状态无操作、不抛错
            WanxiangUpdateManager.recoverDictsRoot(root)
            assertTrue(File(root, "dicts").isDirectory)
        }
    }

    // ---- G5（换位意图记录与启动调和） ----

    @Test
    fun swapIntent_roundTripAndMalformed() {
        runWithTempDir { root ->
            val intent = WanxiangUpdateManager.SwapIntent(
                "v18.1.15", "dictfp", "gramfp", "2026-02-01T00:00:00Z",
            )
            WanxiangUpdateManager.writeSwapIntent(root, intent)
            assertEquals(intent, WanxiangUpdateManager.readSwapIntent(root))
            assertFalse(File(root, "wanxiang-update.intent.tmp").exists())
            File(root, "wanxiang-update.intent").writeText("no-equals-lines\n")
            assertNull(WanxiangUpdateManager.readSwapIntent(root))
        }
    }

    @Test
    fun reconcile_noIntent_isNoop() {
        runWithTwoTempDirs { root, gramRoot ->
            assertEquals(
                WanxiangUpdateManager.SwapRecovery.NO_INTENT,
                WanxiangUpdateManager.reconcileSwapIntent(
                    root, gramRoot, null,
                    WanxiangUpdateManager.UpdateTarget.Dir(root.name),
                ),
            )
        }
    }

    @Test
    fun reconcile_bothSidesNew_completesAndWritesRecords() {
        runWithTwoTempDirs { root, gramRoot ->
            writeDicts(root, "dicts", NEW_DICTS)
            writeDicts(root, "dicts.trash", OLD_DICTS)
            writeGram(gramRoot, NEW_GRAM)
            WanxiangUpdateManager.writeSwapIntent(root, newIntent())
            val prefs = FakePrefs()
            assertEquals(
                WanxiangUpdateManager.SwapRecovery.COMPLETED,
                WanxiangUpdateManager.reconcileSwapIntent(
                    root, gramRoot, prefs,
                    WanxiangUpdateManager.UpdateTarget.Dir(root.name),
                ),
            )
            assertFalse(File(root, "dicts.trash").exists())
            assertFalse(File(root, "wanxiang-update.intent").exists())
            assertEquals("new-a", File(root, "dicts/a.dict.yaml").readText())
            assertEquals(NEW_GRAM, File(gramRoot, "wanxiang-lts-zh-hans.gram").readText())
            // root 是临时目录 → 目标按 Dir(root.name) 分键
            val scope = "dir:${root.name}:"
            assertEquals("v18.1.15", prefs.values["${scope}schema_version"])
            assertEquals(fingerprintOfDicts(NEW_DICTS), prefs.values["${scope}dict_remote_fp"])
            assertEquals("v18.1.15", prefs.values["${scope}dict_remote_fp_ver"])
            assertEquals(NEW_PUB, prefs.values["gram_published_at"])
            assertEquals(fingerprintOfGram(NEW_GRAM), prefs.values["gram_remote_fp"])
            assertEquals(NEW_PUB, prefs.values["gram_remote_fp_pub"])
        }
    }

    @Test
    fun reconcile_bothSidesNew_sharedTarget_writesBareKeys() {
        runWithTempDir { root ->
            // 共享目标：词库与模型同根，记录用裸键
            writeDicts(root, "dicts", NEW_DICTS)
            writeDicts(root, "dicts.trash", OLD_DICTS)
            writeGram(root, NEW_GRAM)
            WanxiangUpdateManager.writeSwapIntent(root, newIntent())
            val prefs = FakePrefs()
            assertEquals(
                WanxiangUpdateManager.SwapRecovery.COMPLETED,
                WanxiangUpdateManager.reconcileSwapIntent(
                    root, root, prefs, WanxiangUpdateManager.UpdateTarget.Shared,
                ),
            )
            assertEquals("v18.1.15", prefs.values["schema_version"])
            assertEquals(fingerprintOfDicts(NEW_DICTS), prefs.values["dict_remote_fp"])
            assertEquals(NEW_PUB, prefs.values["gram_published_at"])
            assertFalse(File(root, "dicts.trash").exists())
            assertFalse(File(root, "wanxiang-update.intent").exists())
        }
    }

    @Test
    fun reconcile_onlyDictsNew_withPartial_completesGram() {
        runWithTwoTempDirs { root, gramRoot ->
            writeDicts(root, "dicts", NEW_DICTS)
            writeDicts(root, "dicts.trash", OLD_DICTS)
            writeGram(gramRoot, OLD_GRAM)
            writeGram(gramRoot, NEW_GRAM, partial = true)
            WanxiangUpdateManager.writeSwapIntent(root, newIntent())
            assertEquals(
                WanxiangUpdateManager.SwapRecovery.GRAM_COMPLETED,
                WanxiangUpdateManager.reconcileSwapIntent(
                    root, gramRoot, FakePrefs(),
                    WanxiangUpdateManager.UpdateTarget.Dir(root.name),
                ),
            )
            assertEquals(NEW_GRAM, File(gramRoot, "wanxiang-lts-zh-hans.gram").readText())
            assertFalse(File(gramRoot, "wanxiang-lts-zh-hans.gram.wx.part").exists())
            assertFalse(File(root, "dicts.trash").exists())
            assertFalse(File(root, "wanxiang-update.intent").exists())
        }
    }

    @Test
    fun reconcile_onlyDictsNew_withoutPartial_rollsBackDicts() {
        runWithTwoTempDirs { root, gramRoot ->
            writeDicts(root, "dicts", NEW_DICTS)
            writeDicts(root, "dicts.trash", OLD_DICTS)
            writeGram(gramRoot, OLD_GRAM)
            WanxiangUpdateManager.writeSwapIntent(root, newIntent())
            val prefs = FakePrefs()
            assertEquals(
                WanxiangUpdateManager.SwapRecovery.DICTS_ROLLED_BACK,
                WanxiangUpdateManager.reconcileSwapIntent(
                    root, gramRoot, prefs,
                    WanxiangUpdateManager.UpdateTarget.Dir(root.name),
                ),
            )
            assertEquals("old-a", File(root, "dicts/a.dict.yaml").readText())
            assertFalse(File(root, "dicts/b.dict.yaml").exists())
            assertFalse(File(root, "dicts.trash").exists())
            assertEquals(OLD_GRAM, File(gramRoot, "wanxiang-lts-zh-hans.gram").readText())
            assertFalse(File(root, "wanxiang-update.intent").exists())
            // 回滚不写新记录：旧记录仍描述旧文件，自洽
            assertTrue(prefs.values.isEmpty())
        }
    }

    @Test
    fun reconcile_neitherNew_abortsAndRestoresTrash() {
        runWithTwoTempDirs { root, gramRoot ->
            // 杀在两次 rename 之间：dicts 缺位、旧词库在 trash、staging 残留
            writeDicts(root, "dicts.trash", OLD_DICTS)
            writeDicts(root, "dicts.staging", NEW_DICTS)
            writeGram(gramRoot, OLD_GRAM)
            WanxiangUpdateManager.writeSwapIntent(root, newIntent())
            assertEquals(
                WanxiangUpdateManager.SwapRecovery.ABORTED,
                WanxiangUpdateManager.reconcileSwapIntent(
                    root, gramRoot, FakePrefs(),
                    WanxiangUpdateManager.UpdateTarget.Dir(root.name),
                ),
            )
            assertEquals("old-a", File(root, "dicts/a.dict.yaml").readText())
            assertFalse(File(root, "dicts.trash").exists())
            assertFalse(File(root, "dicts.staging").exists())
            assertFalse(File(root, "wanxiang-update.intent").exists())
        }
    }

    @Test
    fun reconcile_onlyGramNew_withStaging_completesDicts() {
        runWithTwoTempDirs { root, gramRoot ->
            writeDicts(root, "dicts", OLD_DICTS)
            writeDicts(root, "dicts.staging", NEW_DICTS)
            writeGram(gramRoot, NEW_GRAM)
            WanxiangUpdateManager.writeSwapIntent(root, newIntent())
            assertEquals(
                WanxiangUpdateManager.SwapRecovery.DICTS_COMPLETED,
                WanxiangUpdateManager.reconcileSwapIntent(
                    root, gramRoot, FakePrefs(),
                    WanxiangUpdateManager.UpdateTarget.Dir(root.name),
                ),
            )
            assertEquals("new-a", File(root, "dicts/a.dict.yaml").readText())
            assertEquals("new-b", File(root, "dicts/b.dict.yaml").readText())
            assertFalse(File(root, "dicts.staging").exists())
            assertFalse(File(root, "dicts.trash").exists())
            assertFalse(File(root, "wanxiang-update.intent").exists())
        }
    }

    @Test
    fun reconcile_onlyGramNew_withoutStaging_unrepaired() {
        runWithTwoTempDirs { root, gramRoot ->
            writeDicts(root, "dicts", OLD_DICTS)
            writeGram(gramRoot, NEW_GRAM)
            WanxiangUpdateManager.writeSwapIntent(root, newIntent())
            assertEquals(
                WanxiangUpdateManager.SwapRecovery.UNREPAIRED,
                WanxiangUpdateManager.reconcileSwapIntent(
                    root, gramRoot, FakePrefs(),
                    WanxiangUpdateManager.UpdateTarget.Dir(root.name),
                ),
            )
            // 混合态原样保留，意图已删：记录仍是旧版，下次检查重提更新自愈
            assertEquals("old-a", File(root, "dicts/a.dict.yaml").readText())
            assertEquals(NEW_GRAM, File(gramRoot, "wanxiang-lts-zh-hans.gram").readText())
            assertFalse(File(root, "wanxiang-update.intent").exists())
        }
    }

    // ---- P3-6：fetchRelease 1 MiB 有界读接线 ----

    private fun fakeReleaseClient(body: String): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

    @Test
    fun fetchRelease_over1MiB_throwsBodyTooLarge() {
        // P3-6：超 1 MiB 的 Release 体即检查失败（不整读、不解析）。
        // 注意：本接线用的是 ClipSyncTransport.bodyStringAtMost（copyBounded），
        // 超限抛普通 IOException("Attachment exceeds limit: …")，不是
        // BoundedRead.BodyTooLargeException——断言类型＋文案双钉。
        val big = "x".repeat(WanxiangUpdateManager.MAX_RELEASE_BYTES.toInt() + 1)
        val ex = assertThrows(IOException::class.java) {
            WanxiangUpdateManager.fetchRelease(
                fakeReleaseClient(big),
                "owner/repo/releases/latest",
            )
        }
        assertTrue(ex.message?.contains("exceeds limit") == true)
    }

    @Test
    fun fetchRelease_smallValidBody_parses() {
        // 对照组：限内合法 Release 体正常解析（只断言不抛，返回值类型为私有）。
        val body = """{"tag_name":"v1","published_at":"2026-01-01T00:00:00Z","assets":[]}"""
        WanxiangUpdateManager.fetchRelease(
            fakeReleaseClient(body),
            "owner/repo/releases/latest",
        )
    }

    @Test
    fun recoverDictsRoot_skipsWhenIntentPresent() {
        runWithTempDir { root ->
            File(root, "dicts").apply { mkdirs() }
            File(root, "dicts/current.dict.yaml").writeText("current")
            File(root, "dicts.trash").apply { mkdirs() }
            File(root, "dicts.trash/old.dict.yaml").writeText("old")
            WanxiangUpdateManager.writeSwapIntent(
                root, WanxiangUpdateManager.SwapIntent("v18.1.15", "x", "y"),
            )
            // 意图在时不动 trash：回滚用的旧词库归调和管
            WanxiangUpdateManager.recoverDictsRoot(root)
            assertTrue(File(root, "dicts.trash/old.dict.yaml").isFile)
            File(root, "wanxiang-update.intent").delete()
            WanxiangUpdateManager.recoverDictsRoot(root)
            assertFalse(File(root, "dicts.trash").exists())
        }
    }
}
