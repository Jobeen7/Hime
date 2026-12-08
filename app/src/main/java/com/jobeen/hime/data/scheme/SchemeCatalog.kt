// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 内置清单条目（assets/scheme-catalog.json）。内容为初版暂定，见设计文档 §5。 */
@Serializable
data class SchemeCatalogEntry(
    val id: String,
    val name: String,
    val host: String = "github",
    val repo: String,
    val branch: String = "main",
    val type: String = "git",
    val root: String = "",
    val exclude: List<String> = emptyList(),
    val synthesizeDefault: Boolean = false,
    val schemaList: List<String> = emptyList(),
    val release: String? = null,
    /** 过滤后体积（MB），写入前做磁盘空间预估用。 */
    val estSize: Long = 0,
    val note: String = "",
) {
    fun isRelease(): Boolean = type == "release" || release != null

    fun gitSource(): SchemeSource.GitRepo = SchemeSource.GitRepo(host, repo, branch, root)

    /** 包目录名：取仓库名（与方案目录命名口径一致）。 */
    fun packageDir(): String = repo.substringAfterLast('/')

    /** 本条目的快照过滤器：全局规则 + 本条 exclude。 */
    fun filter(): (String) -> Boolean = { path -> SchemeFilter.keep(path, exclude) }
}

@Serializable
private data class SchemeCatalogFile(
    val entries: List<SchemeCatalogEntry> = emptyList(),
)

/** 内置清单解析：未知字段容忍；损坏按空清单处理。 */
object SchemeCatalog {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): List<SchemeCatalogEntry> {
        if (text.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<SchemeCatalogFile>(text).entries
        }.getOrDefault(emptyList())
    }
}
