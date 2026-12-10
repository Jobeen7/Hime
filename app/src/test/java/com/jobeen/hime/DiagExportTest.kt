// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.base.log.AppLogEntry
import com.jobeen.hime.base.log.DiagExport
import com.jobeen.hime.skin.perf.PerfMonitor
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 诊断日志导出纯逻辑：落盘根、文本格式、zip 往返、异常分支。
 * FileProvider 授权与分享框拉起需真机复核（不在此测）。
 */
class DiagExportTest {

    private fun tmpDir(): File =
        File(System.getProperty("java.io.tmpdir"), "diag-${System.nanoTime()}").also { it.mkdirs() }

    @Test
    fun diagZipFile_isUnderSharedRoot() {
        val cache = tmpDir()
        val zip = DiagExport.diagZipFile(cache, "20261025-023400")
        assertEquals(File(File(cache, "shared"), "hime-diag-20261025-023400.zip"), zip)
    }

    @Test
    fun buildDiagnosticText_headersAndPriorityLetters() {
        val txt = DiagExport.buildDiagnosticText(
            versionName = "1.1.14",
            packageName = "com.jobeen.hime.debug",
            androidRelease = "15",
            sdkInt = 35,
            manufacturer = "Samsung",
            model = "SM-S9280",
            now = "20261025-023400",
            entries = listOf(
                AppLogEntry("02:34:00.000", 4, "APP", "hello"),
                AppLogEntry("02:34:01.000", 6, "Rime", "boom"),
                AppLogEntry("02:34:02.000", 99, "X", "unknown"),
            ),
        )
        assertTrue(txt.contains("应用版本：1.1.14"))
        assertTrue(txt.contains("包名：com.jobeen.hime.debug"))
        // 缓冲行带 seq：seq time P/tag message（seq 断口即证丢弃）
        assertTrue(txt.contains("0 02:34:00.000 I/APP hello"))
        assertTrue(txt.contains("0 02:34:01.000 E/Rime boom"))
        assertTrue(txt.contains("0 02:34:02.000 ?/X unknown"))
        assertTrue(txt.contains("缓冲丢弃：溢出 0 条 / 去重 0 条"))
    }

    @Test
    fun buildDiagnosticText_emptyEntries_stillValid() {
        val txt = DiagExport.buildDiagnosticText(
            "1.1.14", "com.jobeen.hime.debug", "15", 35, "Samsung", "SM-S9280",
            "20261025-023400", emptyList(),
        )
        assertTrue(txt.contains("Hime 诊断日志"))
        assertTrue(txt.endsWith("----\n"))
    }

    @Test
    fun buildDiagnosticText_droppedLineReflectsCounts() {
        val txt = DiagExport.buildDiagnosticText(
            "0.0.1.10", "com.jobeen.hime.debug", "17", 36, "Samsung", "SM-S9280",
            "20261210-160000", emptyList(),
            overflowDropped = 12, dedupDropped = 3,
        )
        assertTrue(txt.contains("缓冲丢弃：溢出 12 条 / 去重 3 条"))
    }

    @Test
    fun buildDiagnosticText_sectionsAppendedAfterHeader() {
        val txt = DiagExport.buildDiagnosticText(
            "0.0.1.10", "com.jobeen.hime.debug", "17", 36, "Samsung", "SM-S9280",
            "20261210-160000",
            listOf(AppLogEntry("16:00:00.000", 4, "APP", "hello", seq = 5)),
            snapshotSection = "=== 状态快照 ===\n主题 id：x\n",
            crashSection = "=== 崩溃 ===\n无崩溃记录\n",
            assetSection = "=== 资产核对 ===\nversion.txt：无\n",
        )
        assertTrue(txt.indexOf("=== 状态快照 ===") < txt.indexOf("=== 崩溃 ==="))
        assertTrue(txt.indexOf("=== 崩溃 ===") < txt.indexOf("=== 资产核对 ==="))
        assertTrue(txt.indexOf("=== 资产核对 ===") < txt.indexOf("5 16:00:00.000 I/APP hello"))
    }

    @Test
    fun writeDiagZip_roundTripsAndCreatesParent() {
        val cache = tmpDir()
        val zip = DiagExport.diagZipFile(cache, "20261025-023400")
        DiagExport.writeDiagZip(zip, "line1\nline2\n")
        assertTrue(zip.isFile)
        ZipInputStream(zip.inputStream()).use { zis ->
            val entry = zis.nextEntry
            assertEquals(DiagExport.ZIP_ENTRY_NAME, entry?.name)
            val content = zis.readBytes().toString(Charsets.UTF_8)
            assertEquals("line1\nline2\n", content)
        }
    }

    @Test
    fun writeDiagZip_parentIsFile_throws() {
        val cache = tmpDir()
        val blocker = File(cache, "shared").also { it.createNewFile() }
        val zip = File(blocker, "hime-diag-x.zip")
        try {
            DiagExport.writeDiagZip(zip, "x")
            fail("expected exception")
        } catch (_: Exception) {
            // 异常分支存在即可：调用侧据此出 Toast 并写失败日志
        }
    }

    // ---- Jime 诊断模式移植：extraFiles（perf JSONL 以 performance/ 条目进 zip） ----

    @Test
    fun writeDiagZip_extraFiles_attachedUnderGivenNames() {
        val cache = tmpDir()
        val extra = File(cache, "perf-20261210.jsonl")
            .also { it.writeText("{\"event\":\"KEY_TO_COMMIT\",\"value\":150}\n") }
        val zip = DiagExport.diagZipFile(cache, "20261210-163000")
        DiagExport.writeDiagZip(
            zip, "line1\n",
            extraFiles = listOf("performance/${extra.name}" to extra),
        )
        val contents = mutableMapOf<String, String>()
        ZipInputStream(zip.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                contents[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                entry = zis.nextEntry
            }
        }
        assertEquals("line1\n", contents[DiagExport.ZIP_ENTRY_NAME])
        assertEquals(
            "{\"event\":\"KEY_TO_COMMIT\",\"value\":150}\n",
            contents["performance/perf-20261210.jsonl"],
        )
    }

    @Test
    fun writeDiagZip_extraFiles_missingFileSkipped() {
        val cache = tmpDir()
        val zip = DiagExport.diagZipFile(cache, "20261210-163000")
        DiagExport.writeDiagZip(
            zip, "line1\n",
            extraFiles = listOf("performance/nope.jsonl" to File(cache, "nope.jsonl")),
        )
        val names = mutableListOf<String>()
        ZipInputStream(zip.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                names.add(entry.name)
                entry = zis.nextEntry
            }
        }
        assertEquals(listOf(DiagExport.ZIP_ENTRY_NAME), names)
    }

    /** 空包判定：日志、崩溃、性能文件三者全空才算空；只剩其一也不算空。 */
    @Test
    fun isEmptyExport_onlyPerfFile_notEmpty() {
        val perf = File(tmpDir(), "perf-20261210.jsonl").also { it.createNewFile() }
        assertFalse(DiagExport.isEmptyExport(logEmpty = true, hasCrash = false, perfFiles = listOf(perf)))
        assertTrue(DiagExport.isEmptyExport(logEmpty = true, hasCrash = false, perfFiles = emptyList()))
        assertFalse(DiagExport.isEmptyExport(logEmpty = false, hasCrash = false, perfFiles = emptyList()))
        assertFalse(DiagExport.isEmptyExport(logEmpty = true, hasCrash = true, perfFiles = emptyList()))
    }

    /**
     * 端到端（测试级）：开关开后模拟按键→提交，KEY_TO_COMMIT 记一条并落盘
     * perf JSONL，再以 performance/ 条目进 zip（AboutScreen.exportDiag 同口径）。
     */
    @Test
    fun writeDiagZip_keyToCommitPerfFileAttachedAsPerformanceEntry() {
        PerfMonitor.resetForTest()
        var now = 1000L
        PerfMonitor.clockMs = { now }
        val root = tmpDir()
        try {
            PerfMonitor.configure(root)
            PerfMonitor.noteKeyPress()
            now = 1150L
            PerfMonitor.noteCommit()
            PerfMonitor.flush()
            assertEquals(1L, PerfMonitor.aggregates()[PerfMonitor.Event.KEY_TO_COMMIT]!!.count)
            val perfFiles = PerfMonitor.performanceFiles()
            assertEquals(1, perfFiles.size)
            val zip = DiagExport.diagZipFile(root, "20261210-163000")
            DiagExport.writeDiagZip(
                zip, "line1\n",
                extraFiles = perfFiles.map { "performance/${it.name}" to it },
            )
            val names = mutableListOf<String>()
            ZipInputStream(zip.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    names.add(entry.name)
                    entry = zis.nextEntry
                }
            }
            assertTrue(names.contains(DiagExport.ZIP_ENTRY_NAME))
            assertEquals(
                1,
                names.count { it.startsWith("performance/perf-") && it.endsWith(".jsonl") },
            )
        } finally {
            root.deleteRecursively()
        }
    }
}
