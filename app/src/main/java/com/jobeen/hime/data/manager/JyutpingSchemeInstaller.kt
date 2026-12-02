// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.manager

import com.jobeen.hime.data.merge.MultilangSchemes
import java.io.File
import java.util.zip.ZipFile

/**
 * 粤语拼音方案包安装器（F04a）：随包 `assets/schemes/jyutping.zip` 的
 * 校验 → 事务化安装 → 卸载。
 *
 * 安装复用 Hime 既有事务化方案导入
 * （[SchemePackageImport.importPackageTransaction]：暂存解压 → 校验 →
 * 换位 → T9 字段注入 → 切指针 → 部署 → 选方案；部署失败内容回滚），
 * 本文件只做粤语包的前置校验与薄委托，不另建事务。
 * 卸载删落盘文件（先改名备份、删失败恢复）并从已装集合去掉 id；
 * 调用方须先把当前方案切离被删目录（指针/镜像不在此处管）。
 */
object JyutpingSchemeInstaller {

    const val SCHEMA_ID: String = "jyutping"

    /** 包内必须齐全的条目（缺一不可；缺词组表时引擎部署会因 import_tables 失败）。 */
    val REQUIRED_ENTRIES: List<String> = listOf(
        "jyutping.schema.yaml",
        "jyutping.dict.yaml",
        "jyutping.phrase.dict.yaml",
        "jyutping.lettered.dict.yaml",
    )

    /** 包上限 32 MiB（随包约 3.1 MiB，留足余量；与方案导入 256 MiB 上限不同口径）。 */
    const val MAX_PACKAGE_BYTES: Long = 32L * 1024 * 1024

    enum class PackageFailure { NOT_ZIP, TOO_LARGE, NO_SCHEMA, WRONG_SCHEMA_ID, MISSING_DICT }

    sealed interface PackageCheck {
        data class Ok(val fileCount: Int, val totalBytes: Long) : PackageCheck
        data class Failed(val reason: PackageFailure) : PackageCheck
    }

    /**
     * 校验方案包：能打开 zip、大小有界、含根级 jyutping.schema.yaml 且
     * 其 schema_id 为 jyutping、三张词典齐全。任一失败返回对应原因，
     * 不抛异常（调用方按原因提示，不静默当作未装）。
     */
    fun verifyPackage(zipFile: File): PackageCheck {
        if (!zipFile.isFile) return PackageCheck.Failed(PackageFailure.NOT_ZIP)
        if (zipFile.length() > MAX_PACKAGE_BYTES) return PackageCheck.Failed(PackageFailure.TOO_LARGE)
        val zip = try {
            ZipFile(zipFile)
        } catch (_: Exception) {
            return PackageCheck.Failed(PackageFailure.NOT_ZIP)
        }
        zip.use {
            val names = it.entries().asSequence().map { e -> e.name }.toList()
            val schemaEntry = it.getEntry("jyutping.schema.yaml")
                ?: return PackageCheck.Failed(PackageFailure.NO_SCHEMA)
            val schemaText = try {
                it.getInputStream(schemaEntry).bufferedReader(Charsets.UTF_8).readText()
            } catch (_: Exception) {
                return PackageCheck.Failed(PackageFailure.NO_SCHEMA)
            }
            if (schemaIdOf(schemaText) != SCHEMA_ID) {
                return PackageCheck.Failed(PackageFailure.WRONG_SCHEMA_ID)
            }
            if (REQUIRED_ENTRIES.any { req -> req !in names }) {
                return PackageCheck.Failed(PackageFailure.MISSING_DICT)
            }
            val total = it.entries().asSequence().sumOf { e -> e.size.coerceAtLeast(0L) }
            return PackageCheck.Ok(names.size, total)
        }
    }

    /** 由方案文件文本取 schema_id（顶格 `schema:` 段内 `schema_id:` 行；取不到返回 null）。 */
    fun schemaIdOf(schemaText: String): String? {
        var inSchema = false
        for (line in schemaText.lineSequence()) {
            val firstNonWs = line.indexOfFirst { !it.isWhitespace() }
            if (!inSchema) {
                if (firstNonWs == 0 && line.trim() == "schema:") inSchema = true
                continue
            }
            if (line.isBlank()) continue
            if (firstNonWs == 0) break
            val m = Regex("""^\s*schema_id:\s*["']?([A-Za-z0-9_.\-]+)["']?\s*$""").find(line)
            if (m != null) return m.groupValues[1]
        }
        return null
    }

    private fun mapVerifyFailure(reason: PackageFailure): ImportFailure = when (reason) {
        PackageFailure.NOT_ZIP -> ImportFailure.NOT_ZIP
        PackageFailure.TOO_LARGE -> ImportFailure.TOO_LARGE
        PackageFailure.NO_SCHEMA, PackageFailure.WRONG_SCHEMA_ID, PackageFailure.MISSING_DICT ->
            ImportFailure.NO_SCHEMA
    }

    /**
     * 安装随包粤语方案：先校验包，再委托事务化导入（部署 lambda 与选方案
     * lambda 由调用方传入生产实现；测试传假实现）。校验失败直接返回
     * [ImportOutcome.Failed]，不进事务、不动磁盘。
     */
    suspend fun install(
        zipFile: File,
        schemeDirsRoot: File,
        sharedDir: File,
        cacheDir: File,
        writeMirror: (List<String>) -> Unit,
        setCurrentDir: (String) -> Unit,
        deploy: suspend (Long) -> DeployAwaitResult,
        selectSchema: (String) -> Unit,
    ): ImportOutcome {
        val check = verifyPackage(zipFile)
        if (check is PackageCheck.Failed) {
            return ImportOutcome.Failed(mapVerifyFailure(check.reason))
        }
        return SchemePackageImport.importPackageTransaction(
            zipFile = zipFile,
            fallbackName = SCHEMA_ID,
            schemeDirsRoot = schemeDirsRoot,
            sharedDir = sharedDir,
            cacheDir = cacheDir,
            writeMirror = writeMirror,
            setCurrentDir = setCurrentDir,
            deploy = deploy,
            selectSchema = selectSchema,
        )
    }

    /**
     * 卸载粤语方案：删掉方案根目录下含 jyutping.schema.yaml 的子目录
     * （逐个先改名备份再删，删失败恢复原名并返回 null）与根目录散落的
     * jyutping.* 文件；成功返回去掉 jyutping 后的已装集合。
     * 未找到任何文件时同样返回去掉 id 的集合（幂等：文件已不在，登记也不留）。
     */
    fun uninstall(schemeDirsRoot: File, installed: Set<String>): Set<String>? {
        if (!schemeDirsRoot.isDirectory) return MultilangSchemes.uninstall(installed, SCHEMA_ID)
        val backedUp = ArrayList<Pair<File, File>>()
        try {
            val subdirs = schemeDirsRoot.listFiles { f -> f.isDirectory }.orEmpty()
            for (dir in subdirs) {
                if (!File(dir, "jyutping.schema.yaml").isFile) continue
                val backup = uniqueBackupFile(schemeDirsRoot, dir.name + ".jyutping-uninstall-bak")
                if (!dir.renameTo(backup)) return rollback(backedUp)
                backedUp.add(dir to backup)
                if (!backup.deleteRecursively()) return rollback(backedUp)
            }
            for (file in schemeDirsRoot.listFiles().orEmpty()) {
                if (!file.isFile || !file.name.startsWith("jyutping.")) continue
                val backup = uniqueBackupFile(schemeDirsRoot, file.name + ".jyutping-uninstall-bak")
                if (!file.renameTo(backup)) return rollback(backedUp)
                backedUp.add(file to backup)
                if (!backup.delete()) return rollback(backedUp)
            }
            return MultilangSchemes.uninstall(installed, SCHEMA_ID)
        } catch (_: Exception) {
            return rollback(backedUp)
        }
    }

    private fun uniqueBackupFile(parent: File, base: String): File {
        var candidate = File(parent, base)
        var n = 1
        while (candidate.exists()) {
            candidate = File(parent, "$base-$n")
            n++
        }
        return candidate
    }

    /** 恢复已备份的目录/文件；无论恢复成败都返回 null（卸载失败，不谎报成功）。 */
    private fun rollback(backedUp: List<Pair<File, File>>): Set<String>? {
        for ((original, backup) in backedUp) {
            if (backup.exists()) backup.renameTo(original)
        }
        return null
    }
}
