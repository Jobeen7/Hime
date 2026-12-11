package com.jobeen.hime.skin.diag

import com.jobeen.hime.base.CrashTrap
import com.jobeen.hime.base.JOURNAL_FILE_NAME
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 导出 zip（详设十三.5）：只含诊断日志与崩溃文件，其他文件不混入。 */
class DiagExporterTest {

    @Test
    fun zipContainsOnlyLogsAndCrashes() {
        val root = Files.createTempDirectory("diag-export-test").toFile()
        val logsDir = File(root, "logs").apply { mkdirs() }
        val crashDir = File(root, "crash").apply { mkdirs() }
        val outDir = File(root, "out")

        File(logsDir, "diag-20261023-100000-000.log").writeText("line a\n")
        File(logsDir, "diag-20261023-110000-000.log").writeText("line b\n")
        File(logsDir, "unrelated.txt").writeText("nope")
        val crashName = CrashTrap.crashFileName("com.jobeen.hime")
        File(crashDir, crashName).writeText("stack")
        File(crashDir, "other.log").writeText("nope")

        val zip = DiagExporter.buildExportZip(logsDir, crashDir, outDir) { 1_762_000_000_000L }
        assertTrue(zip.isFile)
        ZipFile(zip).use { zf ->
            val names = zf.entries().toList().map { it.name }.toSet()
            assertEquals(
                setOf(
                    "logs/diag-20261023-100000-000.log",
                    "logs/diag-20261023-110000-000.log",
                    "crash/$crashName",
                    // crash/ 目录非空时一并附版本分组摘要
                    "crash/index.txt",
                ),
                names,
            )
            val logEntry = zf.getEntry("logs/diag-20261023-100000-000.log")
            val content = zf.getInputStream(logEntry).readBytes().decodeToString()
            assertEquals("line a\n", content)
            val index = zf.getInputStream(zf.getEntry("crash/index.txt"))
                .readBytes().decodeToString()
            assertTrue(index.contains("版本未知：1 次"))
        }
    }

    @Test
    fun zipContainsDiagnosticTextAndJournalWhenProvided() {
        val root = Files.createTempDirectory("diag-export-test3").toFile()
        val logsDir = File(root, "logs").apply { mkdirs() }
        val crashDir = File(root, "crash").apply { mkdirs() }
        val outDir = File(root, "out")

        File(logsDir, "diag-20261023-100000-000.log").writeText("line a\n")
        val crashName = CrashTrap.crashFileName("com.jobeen.hime")
        File(crashDir, crashName).writeText(
            "thread: main\ntime: 1000\nversion: 0.0.1.10 (1)\nboom\n",
        )
        File(crashDir, JOURNAL_FILE_NAME).writeText("1000 java\n")

        val zip = DiagExporter.buildExportZip(
            logsDir = logsDir,
            crashDir = crashDir,
            outDir = outDir,
            diagnosticText = "Hime 诊断日志\n",
            currentVersionName = "0.0.1.10",
        ) { 1_762_000_000_000L }
        ZipFile(zip).use { zf ->
            val names = zf.entries().toList().map { it.name }.toSet()
            assertEquals(
                setOf(
                    "diagnostic.txt",
                    "logs/diag-20261023-100000-000.log",
                    "crash/$crashName",
                    "crash/index.txt",
                    "crash/$JOURNAL_FILE_NAME",
                ),
                names,
            )
            assertEquals(
                "Hime 诊断日志\n",
                zf.getInputStream(zf.getEntry("diagnostic.txt")).readBytes().decodeToString(),
            )
            assertEquals(
                "1000 java\n",
                zf.getInputStream(zf.getEntry("crash/$JOURNAL_FILE_NAME"))
                    .readBytes().decodeToString(),
            )
            val index = zf.getInputStream(zf.getEntry("crash/index.txt"))
                .readBytes().decodeToString()
            assertTrue(index.contains("当前版本 0.0.1.10：1 次"))
        }
    }

    @Test
    fun zipWorksWithoutCrashDir() {
        val root = Files.createTempDirectory("diag-export-test2").toFile()
        val logsDir = File(root, "logs").apply { mkdirs() }
        File(logsDir, "diag-20261023-100000-000.log").writeText("only\n")
        val zip = DiagExporter.buildExportZip(logsDir, null, File(root, "out")) { 1_762_000_000_000L }
        ZipFile(zip).use { zf ->
            assertEquals(
                setOf("logs/diag-20261023-100000-000.log"),
                zf.entries().toList().map { it.name }.toSet(),
            )
        }
    }

    @Test
    fun selectPerformanceFiles_newestFirstUpToCap() {
        // m-19：上限内取最新文件；超限的旧文件不导出。
        val root = Files.createTempDirectory("diag-export-perf").toFile()
        val old = File(root, "perf-20260101.jsonl").apply { writeText("x".repeat(100)) }
        val mid = File(root, "perf-20260201.jsonl").apply { writeText("x".repeat(100)) }
        val newest = File(root, "perf-20260301.jsonl").apply { writeText("x".repeat(100)) }
        assertEquals(
            listOf(mid, newest),
            DiagExporter.selectPerformanceFiles(listOf(old, mid, newest), maxBytes = 250),
        )
    }

    @Test
    fun selectPerformanceFiles_newestKeptEvenWhenAloneOverCap() {
        // m-19：最新文件单独超限也保留（不丢最新数据）。
        val root = Files.createTempDirectory("diag-export-perf2").toFile()
        val old = File(root, "perf-20260101.jsonl").apply { writeText("x".repeat(100)) }
        val newest = File(root, "perf-20260301.jsonl").apply { writeText("x".repeat(300)) }
        assertEquals(
            listOf(newest),
            DiagExporter.selectPerformanceFiles(listOf(old, newest), maxBytes = 250),
        )
    }

    @Test
    fun zipCapsPerformanceFiles() {
        // m-19：端到端——perf 目录超 5 MiB 时 zip 里只留最新的文件。
        val root = Files.createTempDirectory("diag-export-test3").toFile()
        val logsDir = File(root, "logs").apply { mkdirs() }
        File(logsDir, "diag-20261023-100000-000.log").writeText("only\n")
        val perfDir = File(root, "performance").apply { mkdirs() }
        File(perfDir, "perf-20260101.jsonl").writeText("x".repeat(3 * 1024 * 1024))
        File(perfDir, "perf-20260201.jsonl").writeText("x".repeat(3 * 1024 * 1024))
        val zip = DiagExporter.buildExportZip(logsDir, null, File(root, "out"), perfDir) { 1_762_000_000_000L }
        ZipFile(zip).use { zf ->
            val names = zf.entries().toList().map { it.name }.toSet()
            assertTrue(names.contains("logs/diag-20261023-100000-000.log"))
            assertTrue(names.contains("performance/perf-20260201.jsonl"))
            assertTrue(!names.contains("performance/perf-20260101.jsonl"))
        }
    }
}
