// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import java.io.File

/** 词库自检发现的缺失词典：只提示，不阻塞、不自动修。 */
data class SelfCheckIssue(
    val schemaId: String,
    val dictionary: String,
)

/**
 * 轻量词库自检：扫根部与一级子目录的 `*.schema.yaml`，读
 * `translator.dictionary` 与 `import_tables`；词典存在性按
 * `<包>/<name>.dict.yaml`、`<包>/<name>.txt`、原样引用路径三者任一通过。
 */
object SchemeSelfCheck {

    fun check(packageDir: File): List<SelfCheckIssue> {
        if (!packageDir.isDirectory) return emptyList()
        val issues = mutableListOf<SelfCheckIssue>()
        for (schemaFile in schemaFiles(packageDir)) {
            val text = runCatching { schemaFile.readText() }.getOrNull() ?: continue
            val id = SchemeYamlKeys.readSchemaId(text)
                ?: schemaFile.name.removeSuffix(".schema.yaml")
            val names = mutableListOf<String>()
            SchemeYamlKeys.readNestedScalar(text, "translator", "dictionary")
                ?.let { names += it }
            names += SchemeYamlKeys.readNestedList(text, "translator", "import_tables")
            for (name in names) {
                if (!dictionaryExists(packageDir, name)) {
                    issues += SelfCheckIssue(id, name)
                }
            }
        }
        return issues
    }

    private fun schemaFiles(packageDir: File): List<File> {
        val out = mutableListOf<File>()
        val top = packageDir.listFiles() ?: return out
        for (child in top) {
            when {
                child.isFile && child.name.endsWith(".schema.yaml") -> out += child
                child.isDirectory && !child.name.startsWith(".") -> {
                    for (sub in child.listFiles() ?: emptyArray()) {
                        if (sub.isFile && sub.name.endsWith(".schema.yaml")) out += sub
                    }
                }
            }
        }
        return out.sortedBy { it.name }
    }

    private fun dictionaryExists(packageDir: File, name: String): Boolean {
        if (File(packageDir, name).isFile) return true
        if (File(packageDir, "$name.dict.yaml").isFile) return true
        if (File(packageDir, "$name.txt").isFile) return true
        return false
    }
}
