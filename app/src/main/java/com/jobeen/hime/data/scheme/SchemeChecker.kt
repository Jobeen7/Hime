// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import com.jobeen.hime.data.manager.parseDefaultYamlSchemaList
import java.io.File

/**
 * 方案检测：任意目录体检。
 *
 * - 根定位：向下最多 3 层找同时含 default.yaml 与 ≥1 个 *.schema.yaml 的目录；
 * - 缺 default.yaml 时按 *.schema.yaml 生成一份（默认列全部 schema）；
 * - schema_list 缺项/失效项自动增删（含历史坏文件里的 `- schema: null`）；
 * - schema_id 与文件名不一致、schema 在子目录、缺词典、UTF-8 BOM 都会列出来；
 * - 嵌套子目录 schema 只报错不自动挪文件。
 */
object SchemeChecker {

    fun check(dir: File): HealthReport {
        // 严格根定位失败时回退：起测目录内有 schema 文件仍以起测目录为根体检
        //（缺 default.yaml 可生成、子目录 schema 只警告）；无 schema 文件仍报 FATAL。
        val root = SchemeZipRoot.findSchemeRoot(dir) ?: fallbackRoot(dir) ?: return HealthReport.of(
            listOf(
                HealthItem(
                    Severity.FATAL,
                    "未找到方案根目录（目录内须同时有 default.yaml 与至少一个 *.schema.yaml）",
                    null,
                ),
            ),
        )
        val items = mutableListOf<HealthItem>()
        val defaultFile = File(root, "default.yaml")
        val topSchemas = root.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".schema.yaml") }
            ?.sortedBy { it.name } ?: emptyList()
        val subSchemas = root.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.flatMap { sub ->
                sub.listFiles()
                    ?.filter { it.isFile && it.name.endsWith(".schema.yaml") }
                    ?.map { sub.name + "/" + it.name } ?: emptyList()
            } ?: emptyList()
        // 列表成员判定用全部 schema id（含子目录）；子目录 schema 另给警告。
        val allIds = (topSchemas.map { schemaIdOf(it) } + subSchemas.map {
            val f = File(root, it)
            schemaIdOf(f)
        }).toSet()
        for (sub in subSchemas) {
            items += HealthItem(
                Severity.WARNING,
                "方案在子目录 $sub，不会自动移动文件",
                null,
            )
        }
        if (!defaultFile.isFile) {
            items += HealthItem(
                Severity.ERROR,
                "缺少 default.yaml，将按 ${topSchemas.size} 个方案生成一份",
                HealthFix(FixKind.CREATE_DEFAULT, "default.yaml", null, "生成 default.yaml"),
            )
        } else {
            val defaultText = runCatching { defaultFile.readText() }.getOrNull() ?: ""
            if (hasBom(defaultFile)) {
                items += HealthItem(
                    Severity.WARNING,
                    "default.yaml 含 UTF-8 BOM",
                    HealthFix(FixKind.REMOVE_BOM, "default.yaml", null, "去除 BOM"),
                )
            }
            val listed = parseDefaultYamlSchemaList(SchemeYamlKeys.stripBom(defaultText))
            for (id in allIds) {
                if (id !in listed) {
                    items += HealthItem(
                        Severity.ERROR,
                        "schema_list 缺少 $id",
                        HealthFix(FixKind.APPEND_TO_LIST, "default.yaml", id, "补进 schema_list"),
                    )
                }
            }
            for (listedId in listed) {
                if (listedId !in allIds) {
                    items += HealthItem(
                        Severity.ERROR,
                        "schema_list 有失效项 $listedId",
                        HealthFix(FixKind.REMOVE_FROM_LIST, "default.yaml", listedId, "删出 schema_list"),
                    )
                }
            }
        }
        for (schemaFile in topSchemas) {
            val text = runCatching { schemaFile.readText() }.getOrNull() ?: continue
            val id = SchemeYamlKeys.readSchemaId(text)
            val base = schemaFile.name.removeSuffix(".schema.yaml")
            if (id != null && id != base) {
                items += HealthItem(
                    Severity.WARNING,
                    "${schemaFile.name} 的 schema_id 是 $id，与文件名不一致",
                    null,
                )
            }
            if (hasBom(schemaFile)) {
                items += HealthItem(
                    Severity.WARNING,
                    "${schemaFile.name} 含 UTF-8 BOM",
                    HealthFix(FixKind.REMOVE_BOM, schemaFile.name, null, "去除 BOM"),
                )
            }
        }
        for (issue in SchemeSelfCheck.check(root)) {
            items += HealthItem(
                Severity.WARNING,
                "方案 ${issue.schemaId} 缺词典 ${issue.dictionary}",
                null,
            )
        }
        return HealthReport.of(items)
    }

    /**
     * 严格根定位失败时的回退：起测目录内（含 3 层子目录，与 findSchemeRoot
     * 同一搜索深度）有 schema 文件时以起测目录为根；跳过目录与
     * SchemeZipRoot 的 skipDirs 一致（.git 等内即使有 schema 文件也不算）。
     */
    private fun fallbackRoot(start: File): File? {
        if (!start.isDirectory) return null
        val skip = setOf(".git", ".github", "build", "sync", "docs", "others", "recipes", "test", "tests")
        val found = start.walkTopDown()
            .onEnter { d -> d == start || (!d.name.startsWith(".") && d.name !in skip) }
            .maxDepth(4)
            .any { it.isFile && it.name.endsWith(".schema.yaml") }
        return if (found) start else null
    }

    private fun schemaIdOf(file: File): String {
        val text = runCatching { file.readText() }.getOrNull() ?: return file.name.removeSuffix(".schema.yaml")
        return SchemeYamlKeys.readSchemaId(text) ?: file.name.removeSuffix(".schema.yaml")
    }

    private fun hasBom(file: File): Boolean {
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
        return bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
    }
}
