// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.log

import com.jobeen.hime.base.CrashTrap
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 诊断包公共 builder（DiagPackage）纯逻辑：
 * 状态快照节、崩溃节（当前版本过滤）、资产核对节、
 * 缓冲行 seq 格式、丢弃计数行、全文分节顺序。
 */
class DiagPackageTest {

    private val fmtTime: (Long) -> String = { ms -> "T$ms" }

    private fun snapshot(
        themeId: String = "scenery_moon_sea",
        backgroundImageAsset: String? = "scenery/moon_sea.png",
        sceneryId: String? = "moon_sea",
    ) = DiagPackage.Snapshot(
        themeId = themeId,
        lightThemeId = "light",
        darkThemeId = "amoled",
        resolvedThemeId = themeId,
        colorMode = "system",
        activePackFamily = null,
        backgroundImageAsset = backgroundImageAsset,
        sceneryId = sceneryId,
        userBackgroundOverride = null,
        diagnosticMode = true,
        lastSchemaId = null,
        lastKeyboardName = null,
        lastKeyboardType = null,
    )

    @Test
    fun snapshotSection_containsAllFieldsAndUnknownFallback() {
        val s = DiagPackage.formatSnapshotSection(snapshot())
        assertTrue(s.contains("=== 状态快照 ==="))
        assertTrue(s.contains("导出时刻 prefs 值"))
        assertTrue(s.contains("主题 id：scenery_moon_sea"))
        assertTrue(s.contains("浅色主题 id：light"))
        assertTrue(s.contains("深色主题 id：amoled"))
        assertTrue(s.contains("解析后主题 id：scenery_moon_sea"))
        assertTrue(s.contains("颜色模式：system"))
        assertTrue(s.contains("生效包家族：未选包"))
        assertTrue(s.contains("解析后背景图资产：scenery/moon_sea.png"))
        assertTrue(s.contains("风景主题：moon_sea"))
        assertTrue(s.contains("用户背景覆盖：无"))
        assertTrue(s.contains("诊断模式：开启"))
        assertTrue(s.contains("最后已知方案：未知"))
        assertTrue(s.contains("最后已知键盘：未知"))
        assertTrue(s.contains("最后已知键盘类型：未知"))
    }

    @Test
    fun snapshotSection_knownLastValuesPrinted() {
        val s = DiagPackage.formatSnapshotSection(
            snapshot().copy(
                lastSchemaId = "wanxiang",
                lastKeyboardName = "T9",
                lastKeyboardType = "T9",
                activePackFamily = "fam-x",
                userBackgroundOverride = "user/bg.png",
                diagnosticMode = false,
            ),
        )
        assertTrue(s.contains("生效包家族：fam-x"))
        assertTrue(s.contains("用户背景覆盖：user/bg.png"))
        assertTrue(s.contains("诊断模式：关闭"))
        assertTrue(s.contains("最后已知方案：wanxiang"))
        assertTrue(s.contains("最后已知键盘：T9"))
        assertTrue(s.contains("最后已知键盘类型：T9"))
    }

    @Test
    fun deriveSceneryId_fromThemeIdPrefix() {
        assertEquals("moon_sea", DiagPackage.deriveSceneryId("scenery_moon_sea", null))
        assertEquals("koi_pond", DiagPackage.deriveSceneryId("plain", "scenery/koi_pond.png"))
        assertNull(DiagPackage.deriveSceneryId("plain", "other.png"))
        assertNull(DiagPackage.deriveSceneryId(null, null))
    }

    private fun rec(name: String, version: String?, time: Long) =
        CrashTrap.CrashRecord(name, version, time, "text-$name")

    @Test
    fun crashSection_currentOnlyCappedAtThreeNewestFirst() {
        val records = listOf(
            rec("c1", "0.0.1.10", 4000L),
            rec("c2", "0.0.1.10", 3000L),
            rec("c3", "0.0.1.10", 2000L),
            rec("c4", "0.0.1.10", 1000L),
            rec("old", "0.0.1.9", 5000L),
        )
        val sel = CrashTrap.selectCrashes(records, "0.0.1.10")
        val s = DiagPackage.formatCrashSection(sel, "0.0.1.10", fmtTime)
        assertTrue(s.contains("=== 崩溃 ==="))
        assertTrue(s.contains("当前版本 0.0.1.10 崩溃（3）："))
        assertTrue(s.contains("text-c1"))
        assertTrue(s.contains("text-c2"))
        assertTrue(s.contains("text-c3"))
        // 第 4 条当前版本崩溃超出 N=3，不附；旧版本正文不附
        assertTrue(!s.contains("text-c4"))
        assertTrue(!s.contains("text-old"))
        // 时间倒序：c1 在 c2 之前
        assertTrue(s.indexOf("text-c1") < s.indexOf("text-c2"))
    }

    @Test
    fun crashSection_noCurrentStatesLatestOther() {
        val sel = CrashTrap.selectCrashes(
            listOf(rec("old", "0.0.1.9", 5000L)),
            "0.0.1.10",
        )
        val s = DiagPackage.formatCrashSection(sel, "0.0.1.10", fmtTime)
        assertTrue(s.contains("当前版本无崩溃（最近崩溃为 0.0.1.9，T5000）"))
        assertTrue(!s.contains("text-old"))
    }

    @Test
    fun crashSection_noCrashesAtAll() {
        val sel = CrashTrap.selectCrashes(emptyList(), "0.0.1.10")
        val s = DiagPackage.formatCrashSection(sel, "0.0.1.10", fmtTime)
        assertTrue(s.contains("无崩溃记录"))
    }

    @Test
    fun crashSection_unknownVersionListedSeparately() {
        val sel = CrashTrap.selectCrashes(
            listOf(
                rec("cur", "0.0.1.10", 4000L),
                rec("unk", null, 3000L),
            ),
            "0.0.1.10",
        )
        val s = DiagPackage.formatCrashSection(sel, "0.0.1.10", fmtTime)
        assertTrue(s.contains("当前版本 0.0.1.10 崩溃（1）："))
        assertTrue(s.contains("版本未知崩溃（1）："))
        assertTrue(s.contains("text-unk"))
        assertTrue(s.indexOf("当前版本") < s.indexOf("版本未知"))
    }

    @Test
    fun crashIndex_groupsByVersion() {
        val records = listOf(
            rec("c1", "0.0.1.10", 4000L),
            rec("o1", "0.0.1.9", 5000L),
            rec("o2", "0.0.1.9", 4500L),
            rec("u1", null, 3000L),
        )
        val s = DiagPackage.formatCrashIndex(records, "0.0.1.10", fmtTime)
        assertTrue(s.contains("=== 崩溃版本分组 ==="))
        assertTrue(s.contains("当前版本 0.0.1.10：1 次"))
        assertTrue(s.contains("其他版本 0.0.1.9：2 次"))
        assertTrue(s.contains("版本未知：1 次"))
        assertTrue(s.contains("T5000 o1"))
    }

    @Test
    fun crashIndex_emptyRecords() {
        val s = DiagPackage.formatCrashIndex(emptyList(), "0.0.1.10", fmtTime)
        assertTrue(s.contains("无崩溃记录"))
    }

    @Test
    fun parseManifestSha256_extractsValue() {
        val text = "{\n  \"version\": 1,\n  \"zipSha256\": \"3a70d50ee3ca5c79dfbf6f3c3ae2adc3dee0af4566f49cf812dcc2b1181d1d48\",\n}"
        assertEquals(
            "3a70d50ee3ca5c79dfbf6f3c3ae2adc3dee0af4566f49cf812dcc2b1181d1d48",
            DiagPackage.parseManifestSha256(text),
        )
        assertNull(DiagPackage.parseManifestSha256(null))
        assertNull(DiagPackage.parseManifestSha256("{\"version\": 1}"))
    }

    private fun assetRoot(
        versionTxt: String?,
        sentinel: Boolean,
        schemaVersion: String?,
    ): File {
        val root = Files.createTempDirectory("diag-asset-test").toFile()
        if (versionTxt != null) File(root, "version.txt").writeText(versionTxt)
        if (sentinel) {
            File(root, "shared").mkdirs()
            File(root, "shared/default.yaml").writeText("x")
        }
        if (schemaVersion != null) {
            File(root, "shared").mkdirs()
            File(root, "shared/version.txt").writeText(schemaVersion)
        }
        return root
    }

    @Test
    fun assetSection_allPresent() {
        val root = assetRoot("123:abcdef0123456789", true, "18.1.0")
        val check = DiagPackage.collectAssetCheck(
            extRoot = root,
            readManifestText = { "{\"zipSha256\": \"3a70d50ee3ca5c79\"}" },
            probeScenery = { path ->
                if (path.endsWith("moon_sea.png")) 12345L else null
            },
            listScenery = { listOf("moon_sea.png", "extra.png") },
        )
        val s = DiagPackage.formatAssetSection(check)
        assertTrue(s.contains("=== 资产核对 ==="))
        assertTrue(s.contains("version.txt：有（versionCode=123，md5=abcdef01…）"))
        assertTrue(s.contains("shared/default.yaml 哨兵：存在"))
        assertTrue(s.contains("shared/version.txt 方案版本：v18.1.0"))
        assertTrue(s.contains("resource-manifest.json zipSha256：3a70d50e…"))
        assertTrue(s.contains("moon_sea：存在，12345 字节"))
        assertTrue(s.contains("black_gold：缺失"))
        assertTrue(s.contains("skin/scenery 实际清单（2 项）：moon_sea.png, extra.png"))
    }

    @Test
    fun assetSection_allAbsent() {
        val root = assetRoot(null, false, null)
        val check = DiagPackage.collectAssetCheck(
            extRoot = root,
            readManifestText = { null },
            probeScenery = { null },
            listScenery = { emptyList() },
        )
        val s = DiagPackage.formatAssetSection(check)
        assertTrue(s.contains("version.txt：无"))
        assertTrue(s.contains("shared/default.yaml 哨兵：缺失"))
        assertTrue(s.contains("shared/version.txt 方案版本：无"))
        assertTrue(s.contains("resource-manifest.json zipSha256：无"))
        assertTrue(s.contains("skin/scenery 实际清单（0 项）：空"))
    }

    @Test
    fun formatBufferLine_includesSeq() {
        assertEquals(
            "7 02:34:00.000 I/APP hello",
            DiagPackage.formatBufferLine(AppLogEntry("02:34:00.000", 4, "APP", "hello", seq = 7)),
        )
        assertEquals(
            "0 02:34:01.000 E/Rime boom",
            DiagPackage.formatBufferLine(AppLogEntry("02:34:01.000", 6, "Rime", "boom")),
        )
        assertEquals(
            "3 02:34:02.000 ?/X unknown",
            DiagPackage.formatBufferLine(AppLogEntry("02:34:02.000", 99, "X", "unknown", seq = 3)),
        )
    }

    @Test
    fun droppedLine_format() {
        assertEquals(
            "缓冲丢弃：溢出 2 条 / 去重 1 条",
            DiagPackage.droppedLine(overflowDropped = 2, dedupDropped = 1),
        )
    }

    @Test
    fun buildDiagnosticText_sectionsInOrderThenEntries() {
        val txt = DiagPackage.buildDiagnosticText(
            versionName = "0.0.1.10",
            packageName = "com.jobeen.hime.debug",
            androidRelease = "17",
            sdkInt = 36,
            manufacturer = "Samsung",
            model = "SM-S9280",
            now = "20261210-160000",
            entries = listOf(AppLogEntry("16:00:00.000", 4, "APP", "hello", seq = 5)),
            overflowDropped = 2,
            dedupDropped = 1,
            snapshotSection = DiagPackage.formatSnapshotSection(snapshot()),
            crashSection = "=== 崩溃 ===\n无崩溃记录\n",
            assetSection = "=== 资产核对 ===\nversion.txt：无\n",
        )
        assertTrue(txt.contains("缓冲丢弃：溢出 2 条 / 去重 1 条"))
        assertTrue(txt.contains("5 16:00:00.000 I/APP hello"))
        val snapIdx = txt.indexOf("=== 状态快照 ===")
        val crashIdx = txt.indexOf("=== 崩溃 ===")
        val assetIdx = txt.indexOf("=== 资产核对 ===")
        val entryIdx = txt.indexOf("5 16:00:00.000")
        assertTrue(snapIdx in 0 until crashIdx)
        assertTrue(crashIdx < assetIdx)
        assertTrue(assetIdx < entryIdx)
    }
}
