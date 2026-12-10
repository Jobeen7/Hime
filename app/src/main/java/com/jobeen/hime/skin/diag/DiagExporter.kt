package com.jobeen.hime.skin.diag

import com.jobeen.hime.base.CrashTrap
import com.jobeen.hime.base.JOURNAL_FILE_NAME
import com.jobeen.hime.base.log.DiagPackage
import com.jobeen.hime.base.util.FileStamp
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 诊断日志导出（详设十三.5）：把近期诊断日志与最近崩溃文件打成
 * 单个 .zip，供设置页经系统分享/保存直接发送。内容只含 [DiagLog]
 * 的元数据日志与 CrashTrap 的崩溃堆栈，不含任何用户数据文件。
 *
 * 与关于页（DiagExport）共用 [DiagPackage] 的 diagnostic.txt
 * 全文与崩溃分组摘要（审计 §7 统一口径）：本路 zip 在 logs/ +
 * crash/ + performance/ 之外增加 diagnostic.txt；crash/ 下
 * 增加版本分组摘要 crash/index.txt 与熔断日志
 * crash/crash_journal.txt。
 */
object DiagExporter {

    /**
     * @param logsDir [DiagLog] 的日志目录
     * @param crashDir CrashTrap 的崩溃目录（filesDir/crash），可为 null
     * @param outDir zip 落点（须在 FileProvider 已声明的共享路径内）
     * @param performanceDir 性能报告目录（filesDir/Logs/performance），
     *   可为 null；有则把当日及历史 perf-*.jsonl 一并打进
     *   performance/ 条目（2026-10-29 item-1 B）。
     * @param diagnosticText 共用 diagnostic.txt 全文（null = 不附该条目）
     * @param currentVersionName 当前应用版本（crash/index.txt 分组用；
     *   null = 不设当前组，全按其他/未知分组）
     */
    fun buildExportZip(
        logsDir: File,
        crashDir: File?,
        outDir: File,
        performanceDir: File? = null,
        diagnosticText: String? = null,
        currentVersionName: String? = null,
        clock: () -> Long = { System.currentTimeMillis() },
    ): File {
        outDir.mkdirs()
        val zipFile = File(outDir, "hime-diag-${FileStamp.stamp(clock())}.zip")
        ZipOutputStream(zipFile.outputStream().buffered()).use { zip ->
            if (diagnosticText != null) {
                addTextEntry(zip, "diagnostic.txt", diagnosticText)
            }
            collectLogs(logsDir).forEach { file ->
                addEntry(zip, "logs/${file.name}", file)
            }
            collectCrashes(crashDir).forEach { file ->
                addEntry(zip, "crash/${file.name}", file)
            }
            if (crashDir != null) {
                val records = CrashTrap.listCrashRecords(crashDir)
                addTextEntry(
                    zip,
                    "crash/index.txt",
                    DiagPackage.formatCrashIndex(
                        records,
                        currentVersionName,
                        FileStamp::formatDisplay,
                    ),
                )
                collectJournal(crashDir)?.let { journal ->
                    addEntry(zip, "crash/${journal.name}", journal)
                }
            }
            collectPerformance(performanceDir).forEach { file ->
                addEntry(zip, "performance/${file.name}", file)
            }
        }
        return zipFile
    }

    private fun collectPerformance(performanceDir: File?): List<File> =
        performanceDir?.listFiles { f ->
            f.isFile && f.name.startsWith("perf-") && f.name.endsWith(".jsonl")
        }?.sortedBy { it.name } ?: emptyList()

    /** logs/ 收集口径：DiagLog 滚动保留的 diag-*.log（关于页复用）。 */
    internal fun collectLogs(logsDir: File): List<File> =
        logsDir.listFiles { f -> f.isFile && DiagLogCore.isLogFileName(f.name) }
            ?.sortedBy { it.name } ?: emptyList()

    /** crash/ 收集口径：全部崩溃文件（含轮转备份，关于页复用）。 */
    internal fun collectCrashes(crashDir: File?): List<File> =
        crashDir?.listFiles { f -> f.isFile && CrashTrap.isCrashFileName(f.name) }
            ?.sortedBy { it.name } ?: emptyList()

    /** 熔断日志（crash_journal.txt）：只含 `<epochMs> <kind>` 行，无用户数据。 */
    internal fun collectJournal(crashDir: File?): File? =
        crashDir?.let { File(it, JOURNAL_FILE_NAME) }?.takeIf { it.isFile }

    private fun addEntry(zip: ZipOutputStream, name: String, file: File) {
        zip.putNextEntry(ZipEntry(name))
        FileInputStream(file).use { it.copyTo(zip) }
        zip.closeEntry()
    }

    private fun addTextEntry(zip: ZipOutputStream, name: String, text: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(text.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }
}
