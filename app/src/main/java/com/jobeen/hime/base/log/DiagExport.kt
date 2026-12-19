// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.log

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 诊断日志导出纯逻辑（不碰 Android 框架，可单测）。
 *
 * 落盘位置约束：zip 必须落在 FileProvider 已配置的根内，否则
 * getUriForFile 会抛 IllegalArgumentException（真机曾因此 100%
 * 导出失败：旧实现写 cacheDir 根目录，而 file_paths.xml 只配了
 * cache-path shared/ 与 update/ 两个子目录）。这里固定写
 * cacheDir/shared/，与 file_paths.xml 的 shared 根对应。
 *
 * 文本构建已收敛到 [DiagPackage.buildDiagnosticText]（两路导出
 * 共用）；本对象只保留落盘口与 zip 写盘。
 */
object DiagExport {

    const val ZIP_ENTRY_NAME = "diagnostic.txt"

    /** 诊断 zip 的落盘路径：cacheDir/shared/hime-diag-<now>.zip（只算路径，不建目录）。 */
    fun diagZipFile(cacheDir: File, now: String): File =
        File(File(cacheDir, "shared"), "hime-diag-$now.zip")

    /**
     * 诊断文本：应用/设备头 + 状态快照 + 崩溃 + 资产核对 +
     * 缓冲日志行（格式与旧实现一致，行首加 seq）。
     * 旧调用（无新增节、丢弃计数 0）输出与旧版一致。
     */
    fun buildDiagnosticText(
        versionName: String,
        packageName: String,
        androidRelease: String,
        sdkInt: Int,
        manufacturer: String,
        model: String,
        now: String,
        entries: List<AppLogEntry>,
        overflowDropped: Long = 0L,
        dedupDropped: Long = 0L,
        snapshotSection: String? = null,
        crashSection: String? = null,
        assetSection: String? = null,
    ): String = DiagPackage.buildDiagnosticText(
        versionName = versionName,
        packageName = packageName,
        androidRelease = androidRelease,
        sdkInt = sdkInt,
        manufacturer = manufacturer,
        model = model,
        now = now,
        entries = entries,
        overflowDropped = overflowDropped,
        dedupDropped = dedupDropped,
        snapshotSection = snapshotSection,
        crashSection = crashSection,
        assetSection = assetSection,
    )

    /**
     * 空包判定：日志、崩溃、性能文件三者全空才算空；只剩其一也不算空
     *（与既有实现同口径：开关开了只产生 perf 文件时，导出也不出空包 Toast）。
     */
    fun isEmptyExport(logEmpty: Boolean, hasCrash: Boolean, perfFiles: List<File>): Boolean =
        logEmpty && !hasCrash && perfFiles.isEmpty()

    /**
     * 写 zip（自动建父目录），返回落盘文件；extraFiles 不存在的跳过。
     * @param extraFiles 附加文件条目（条目名 → 文件，流式写入）
     * @param extraTexts 附加文本条目（条目名 → 文本，如 crash/index.txt）
     */
    fun writeDiagZip(
        zipFile: File,
        txt: String,
        extraFiles: List<Pair<String, File>> = emptyList(),
        extraTexts: List<Pair<String, String>> = emptyList(),
    ): File {
        zipFile.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry(ZIP_ENTRY_NAME))
            zos.write(txt.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            extraFiles.forEach { (name, file) ->
                if (!file.isFile) return@forEach
                zos.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
            extraTexts.forEach { (name, text) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        // 诊断包含日志与崩溃记录：只留最新一份，旧包不长期滞留
        // 在 FileProvider 共享的 cache/shared 里。
        zipFile.parentFile?.listFiles()?.forEach { old ->
            if (old.isFile && old.name != zipFile.name &&
                old.name.startsWith("hime-diag-") && old.name.endsWith(".zip")
            ) {
                old.delete()
            }
        }
        return zipFile
    }
}
