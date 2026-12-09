// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import com.jobeen.hime.data.manager.parseDefaultYamlSchemaList
import com.jobeen.hime.data.manager.SchemePackageImport
import com.jobeen.hime.skin.store.AtomicFiles
import java.io.File

/** 同步收尾结果：清单/历史是否写成、自检问题、预选 schema 与是否落盘。 */
data class FinishResult(
    val manifestWritten: Boolean,
    val historyAppended: Boolean,
    val selfCheckIssues: List<SelfCheckIssue>,
    val preselected: List<String>,
    val preselectWritten: Boolean,
)

/**
 * 同步收尾：写清单 + 追加历史 + 词库自检 + 预选 schema。
 *
 * 口径：同步完成不自动部署（用户去方案包管理确认并切换）；
 * 预选 schema 只在目标目录尚无 default.custom.yaml 时写入，
 * 已有用户定制文件时原样保留，不整文件覆盖。
 */
object SchemeToolFinish {

    fun finish(
        packageDir: File,
        source: SchemeSource,
        commit: String?,
        mode: SyncMode,
        disposition: String,
        written: List<String>,
        added: Int,
        modified: Int,
        deleted: Int,
        bytes: Long,
        failures: List<String>,
        backupName: String?,
        files: List<SchemeEntry>,
        catalogSchemaList: List<String>,
        shaKind: String = "GIT_BLOB_SHA1",
    ): FinishResult {
        val manifestWritten = SchemeManifestStore.write(
            packageDir,
            SchemeManifestStore.build(source, commit, files, shaKind),
        )
        val historyAppended = runCatching {
            val parts = when (source) {
                is SchemeSource.GitRepo -> listOf(
                    source.host, source.repo, source.branch, source.root, null, null,
                )
                is SchemeSource.ReleaseAsset -> listOf(
                    source.host, source.repo, "", "", source.tag, source.assetName,
                )
            }
            val host = parts[0] ?: ""
            val repo = parts[1] ?: ""
            val branch = parts[2] ?: ""
            val root = parts[3] ?: ""
            val tag = parts[4] ?: ""
            val asset = parts[5] ?: ""
            SchemeHistoryStore.append(
                packageDir,
                SchemeHistoryRecord(
                    time = System.currentTimeMillis(),
                    host = host,
                    repo = repo,
                    branch = branch,
                    root = root,
                    tag = tag,
                    asset = asset,
                    commit = commit,
                    mode = mode.name,
                    disposition = disposition,
                    written = written.size,
                    added = added,
                    modified = modified,
                    deleted = deleted,
                    bytes = bytes,
                    failures = failures,
                    backupName = backupName,
                ),
            )
            true
        }.getOrDefault(false)
        val selfCheckIssues = SchemeSelfCheck.check(packageDir)
        val preselected = preselectSchemaIds(packageDir, catalogSchemaList)
        val customFile = File(packageDir, "default.custom.yaml")
        val preselectWritten = if (preselected.isNotEmpty() && !customFile.exists()) {
            runCatching {
                AtomicFiles.write(customFile, SchemePackageImport.buildDefaultCustomYamlContent(preselected))
                true
            }.getOrDefault(false)
        } else {
            false
        }
        return FinishResult(manifestWritten, historyAppended, selfCheckIssues, preselected, preselectWritten)
    }

    /**
     * 预选 schema：读 default.yaml 的 schema_list（仅保留实际存在的 schema 文件），
     * 否则用清单的 schemaList，否则列出全部 *.schema.yaml。
     */
    fun preselectSchemaIds(packageDir: File, catalogSchemaList: List<String>): List<String> {
        val existing = packageDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".schema.yaml") }
            ?.map {
                val text = runCatching { it.readText() }.getOrNull() ?: ""
                SchemeYamlKeys.readSchemaId(text) ?: it.name.removeSuffix(".schema.yaml")
            }?.toSet() ?: emptySet()
        if (existing.isEmpty()) return emptyList()
        val defaultFile = File(packageDir, "default.yaml")
        if (defaultFile.isFile) {
            val listed = runCatching {
                parseDefaultYamlSchemaList(
                    SchemeYamlKeys.stripBom(defaultFile.readText()),
                )
            }.getOrDefault(emptyList())
            val kept = listed.filter { it in existing }
            if (kept.isNotEmpty()) return kept
        }
        val fromCatalog = catalogSchemaList.filter { it in existing }
        if (fromCatalog.isNotEmpty()) return fromCatalog
        return existing.sorted()
    }
}
