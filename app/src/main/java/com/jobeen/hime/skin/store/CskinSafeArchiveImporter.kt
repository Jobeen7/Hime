// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Atomic stage -> validate -> mount -> rollback archive importer for `.cskin` packs.
 *
 * Prevents zip-slip path traversal using canonical path checks (`withinBase`)
 * and guarantees the previously mounted skin directory stays intact if any
 * extraction, size check, or rename step fails.
 */
object CskinSafeArchiveImporter {

    private const val MAX_ENTRIES = 1024
    private const val MAX_TOTAL_BYTES = 64L * 1024L * 1024L
    private const val MAX_ENTRY_BYTES = 16L * 1024L * 1024L
    private const val COPY_BUFFER_BYTES = 8 * 1024

    sealed interface Result {
        data class Mounted(val targetDir: File, val fileCount: Int) : Result
        data class Failed(val reason: String, val cause: Throwable? = null) : Result
    }

    /**
     * Checks that [candidate] resolves strictly inside [baseDir] after
     * canonicalization, blocking `..` escapes and symlink traversal.
     */
    fun withinBase(baseDir: File, candidate: File): Boolean {
        // minSdk 24 无 File.toPath：canonical 路径字符串前缀判定（分隔符边界）。
        val basePath = runCatching { baseDir.canonicalPath }.getOrNull() ?: return false
        val targetPath = runCatching { candidate.canonicalPath }.getOrNull() ?: return false
        return targetPath == basePath || targetPath.startsWith(basePath + File.separator)
    }

    fun importZipAtomically(
        input: InputStream,
        skinsRoot: File,
        skinId: String,
        validator: (stagedDir: File) -> String? = ::defaultValidate,
    ): Result {
        val safeId = sanitizeId(skinId) ?: return Result.Failed("Invalid skin id")
        if (!skinsRoot.exists() && !skinsRoot.mkdirs()) {
            return Result.Failed("Unable to create skins root directory")
        }

        val liveDir = File(skinsRoot, safeId)
        val stageDir = File(skinsRoot, ".stage_${safeId}_${System.nanoTime()}")
        val backupDir = File(skinsRoot, ".backup_${safeId}_${System.nanoTime()}")

        if (!withinBase(skinsRoot, liveDir) || !withinBase(skinsRoot, stageDir)) {
            return Result.Failed("Target path escapes skins root")
        }

        var extractedFiles = 0
        var totalBytes = 0L

        try {
            if (!stageDir.mkdirs()) {
                return Result.Failed("Unable to create staging directory")
            }

            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (++extractedFiles > MAX_ENTRIES) {
                        return Result.Failed("Archive exceeds max entry limit ($MAX_ENTRIES)")
                    }
                    val entryName = entry.name.replace('\\', '/')
                    if (entryName.isBlank() || entryName.startsWith("/") || entryName.contains("..")) {
                        return Result.Failed("Blocked unsafe archive entry: $entryName")
                    }

                    val outFile = File(stageDir, entryName)
                    if (!withinBase(stageDir, outFile)) {
                        return Result.Failed("Entry escapes staging directory: $entryName")
                    }

                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        var entryBytes = 0L
                        val buf = ByteArray(COPY_BUFFER_BYTES)
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val read = zis.read(buf)
                                if (read <= 0) break
                                entryBytes += read
                                totalBytes += read
                                if (entryBytes > MAX_ENTRY_BYTES || totalBytes > MAX_TOTAL_BYTES) {
                                    return Result.Failed("Archive exceeds uncompressed size budget")
                                }
                                fos.write(buf, 0, read)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val validationError = validator(stageDir)
            if (validationError != null) {
                return Result.Failed(validationError)
            }

            val hadLive = liveDir.exists()
            if (hadLive && !liveDir.renameTo(backupDir)) {
                return Result.Failed("Failed to move existing skin to backup")
            }

            if (!stageDir.renameTo(liveDir)) {
                if (hadLive && backupDir.exists()) {
                    backupDir.renameTo(liveDir)
                }
                return Result.Failed("Failed to promote staged skin into place")
            }

            if (backupDir.exists()) {
                backupDir.deleteRecursively()
            }
            return Result.Mounted(targetDir = liveDir, fileCount = extractedFiles)
        } catch (t: Throwable) {
            if (!liveDir.exists() && backupDir.exists()) {
                backupDir.renameTo(liveDir)
            }
            return Result.Failed("Archive import failed: ${t.message}", t)
        } finally {
            if (stageDir.exists()) {
                stageDir.deleteRecursively()
            }
            if (backupDir.exists() && liveDir.exists()) {
                backupDir.deleteRecursively()
            }
        }
    }

    private fun defaultValidate(stagedDir: File): String? {
        val config = File(stagedDir, "config.yaml")
        if (config.isFile) return null
        val nested = stagedDir.listFiles()?.any { it.isDirectory && File(it, "config.yaml").isFile } == true
        return if (nested) null else "Missing config.yaml in staged skin archive"
    }

    private fun sanitizeId(raw: String): String? {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") return null
        return cleaned.take(96)
    }
}
