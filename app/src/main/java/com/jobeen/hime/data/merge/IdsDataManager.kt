// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.io.File
import java.security.MessageDigest

/**
 * IDS 数据文件管理（文件 IO，不联网、不依赖 Android Context）。
 *
 * 布局（`filesDir/hime-ids/` 下，数据不打进 APK）：
 * - `ids.txt`：当前可用数据（live）。
 * - `ids.txt.bak`：上一份可用数据（回滚锚点）。
 * - `ids.txt.tmp`：下载中的临时文件，校验通过后才推广。
 *
 * 读回校验：大小上下限 + 可选 SHA-256 + 逐行 IDS 解析（见
 * [IdsLookup.parseIdsLine]，注释行 `#` 跳过）+ 条目数下限。
 * 任一环节失败即拒收，不动 live 文件，不静默用坏数据。
 */
object IdsDataManager {

    const val DIR_NAME = "hime-ids"
    const val LIVE_NAME = "ids.txt"
    const val BACKUP_NAME = "ids.txt.bak"
    const val TEMP_NAME = "ids.txt.tmp"

    /** 数据上限 64MB（文本数据约 2MB，留足余量）；超限拒收，防异常响应撑爆磁盘。 */
    const val MAX_IDS_BYTES = 64L * 1024 * 1024

    /** 数据下限 1KB：小于此值必为错误页/截断体，拒收。 */
    const val MIN_IDS_BYTES = 1024L

    /** 校验默认条目数下限（真实 IDS 数据以万计；100 是防截断的低门槛）。 */
    const val MIN_ENTRIES_DEFAULT = 100

    fun dataDir(filesDir: File): File =
        File(filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    fun liveFile(dir: File): File = File(dir, LIVE_NAME)
    fun backupFile(dir: File): File = File(dir, BACKUP_NAME)
    fun tempFile(dir: File): File = File(dir, TEMP_NAME)

    sealed class VerifyResult {
        data class Ok(val entries: Int) : VerifyResult()
        data class Failed(val reason: String) : VerifyResult()
    }

    sealed class DataStatus {
        object NotDownloaded : DataStatus()
        data class Ready(val entries: Int) : DataStatus()
        data class Corrupt(val reason: String) : DataStatus()
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /**
     * 读回校验：大小 → SHA-256（配置了才验）→ UTF-8 解码 →
     * 逐行解析（非法行即失败）→ 条目数下限。无 IDS 算子的笔画-only 行
     * （如 `口 #(-丨𠃍-一z)(.)`）跳过不计坏行；含算子却解析失败的行才
     * 判坏——上游文本（ids_lv1.txt）实测 101,952 条可解析、81 行笔画-only、
     * 0 坏行（2026-12-01 核对）。
     */
    fun verifyBytes(
        bytes: ByteArray,
        expectedSha256: String? = null,
        minEntries: Int = MIN_ENTRIES_DEFAULT,
    ): VerifyResult {
        if (bytes.size.toLong() < MIN_IDS_BYTES) return VerifyResult.Failed("too_small")
        if (bytes.size.toLong() > MAX_IDS_BYTES) return VerifyResult.Failed("too_large")
        if (!expectedSha256.isNullOrBlank()) {
            val actual = sha256Hex(bytes)
            if (!actual.equals(expectedSha256.trim().lowercase(), ignoreCase = true)) {
                return VerifyResult.Failed("sha256_mismatch")
            }
        }
        val text = bytes.toString(Charsets.UTF_8)
        if (text.indexOf('\uFFFD') >= 0) return VerifyResult.Failed("not_utf8")
        var entries = 0
        var bad = 0
        var badSample: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parsed = IdsLookup.parseIdsLine(line)
            if (parsed != null) {
                entries++
            } else if (IdsLookup.lineHasIdsOperator(line)) {
                // 含算子却解析失败：数据真坏了，记坏行。
                bad++
                if (badSample == null) badSample = line.take(40)
            }
            // 无算子的笔画-only 行跳过，不计坏行（见上）。
        }
        if (bad > 0) return VerifyResult.Failed("bad_line:$bad:${badSample ?: ""}")
        if (entries < minEntries) return VerifyResult.Failed("too_few_entries:$entries")
        return VerifyResult.Ok(entries)
    }

    /** 宽松读盘：跳过非法行；live 文件缺失返回空表。 */
    fun loadEntries(dir: File): List<IdsLookup.IdsEntry> {
        val live = liveFile(dir)
        if (!live.exists()) return emptyList()
        return try {
            live.readLines(Charsets.UTF_8)
                .mapNotNull { IdsLookup.parseIdsLine(it) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 当前数据状态（供设置页展示）：未下载 / 就绪（条目数）/ 损坏（原因）。 */
    fun status(dir: File): DataStatus {
        val live = liveFile(dir)
        if (!live.exists()) return DataStatus.NotDownloaded
        return try {
            val bytes = live.readBytes()
            when (val v = verifyBytes(bytes, null, 1)) {
                is VerifyResult.Ok -> DataStatus.Ready(v.entries)
                is VerifyResult.Failed -> DataStatus.Corrupt(v.reason)
            }
        } catch (e: Exception) {
            DataStatus.Corrupt("read_failed:${e.javaClass.simpleName}")
        }
    }

    /**
     * 推广临时文件为 live：先把现 live 备份，再把 temp 改名/拷贝为 live。
     * 任一步失败返回 false（调用方随后尝试 [rollback]）。
     */
    fun installTemp(temp: File, dir: File): Boolean {
        return try {
            val live = liveFile(dir)
            val backup = backupFile(dir)
            if (live.exists()) {
                live.copyTo(backup, overwrite = true)
            }
            val moved = temp.renameTo(live)
            if (!moved) {
                temp.copyTo(live, overwrite = true)
                temp.delete()
            }
            live.exists() && live.length() > 0
        } catch (_: Exception) {
            false
        }
    }

    /** 回滚到上一份可用数据；无备份返回 false。 */
    fun rollback(dir: File): Boolean {
        return try {
            val backup = backupFile(dir)
            if (!backup.exists() || backup.length() <= 0) return false
            backup.copyTo(liveFile(dir), overwrite = true)
            liveFile(dir).exists() && liveFile(dir).length() > 0
        } catch (_: Exception) {
            false
        }
    }
}
