// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.settings

import android.content.Context
import com.jobeen.hime.data.merge.DictRegistry
import java.io.File

/** 查词命中来源：内置词库，或导入词库（名 = 文件名去后缀）。展示方按当前语言解析。 */
sealed interface DictSource {
    data object BuiltIn : DictSource
    data class Imported(val name: String) : DictSource
}

/** 查词命中：词在哪个来源里，各是什么编码。导入的 PLAIN 词库无编码列，[codes] 为空。 */
data class DictionaryHit(val source: DictSource, val word: String, val codes: List<String>)

/**
 * 查词引擎（C11）：参考实现查词模块的 Hime 移植，纯函数，便于单测。
 *
 * - 不查 librime live：流式逐行扫 `.dict.yaml`（主表经 `import_tables` 递归）+
 *   已导入的 PLAIN 词库；返回按来源分组、去重后的命中。
 * - 主表：手机端用 Lite 方案，主表为 `wanxiang_lite.dict.yaml`（部署后的
 *   `dicts/` 目录现扫；主表缺失时只查 `import_tables` 递归不到的表——不静默
 *   改扫全目录，避免把未部署的残留表也算进去）。
 * - 诚实边界：运行时学到的用户词（LevelDB `.userdb`）不在查词范围内；
 *   导入词库是 PLAIN「词 权重」格式，无编码列，查中时只报“在导入词库中有该词”，不编造编码。
 * - 性能：流式 `useLines`，不整文件进内存；调用方须在 IO 线程跑，大表查词时 UI 显进度条。
 */
object DictionaryLookup {

    /** 手机端主表名（Lite 方案）。 */
    const val DEFAULT_MAIN_TABLE: String = "wanxiang_lite"

    /** Context 便捷入口：词库目录按 [DictRegistry.resolveDictsDir] 解析，导入目录为 `hime-userdict/`。 */
    fun find(context: Context, word: String): List<DictionaryHit> =
        find(
            dictsDir = DictRegistry.resolveDictsDir(context),
            importedDir = DictRegistry.importedDir(context),
            word = word,
        )

    fun find(dictsDir: File, importedDir: File, word: String, main: String = DEFAULT_MAIN_TABLE): List<DictionaryHit> {
        val target = word.trim()
        if (target.isEmpty()) return emptyList()
        val hits = mutableListOf<DictionaryHit>()
        builtInTables(dictsDir, main).forEach { file ->
            codes(file, target).takeIf { it.isNotEmpty() }?.let {
                hits += DictionaryHit(DictSource.BuiltIn, target, it)
            }
        }
        importedDir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }
            ?.sortedBy { it.name }?.forEach { file ->
                if (containsPlain(file, target)) {
                    hits += DictionaryHit(DictSource.Imported(file.name.removeSuffix(".txt")), target, emptyList())
                }
            }
        // 多张内置表可能含同一词：按来源合并为一行，编码去重。
        return hits.groupBy { it.source }.map { (source, rows) ->
            DictionaryHit(source, target, rows.flatMap { it.codes }.distinct())
        }
    }

    /** 主表 `.dict.yaml` 及其 `import_tables` 递归引入的表（去重、保序）。 */
    fun builtInTables(dictsDir: File, main: String = DEFAULT_MAIN_TABLE): List<File> {
        val seen = LinkedHashSet<File>()
        val root = runCatching { dictsDir.canonicalFile }.getOrNull() ?: return emptyList()
        // 安全：import_tables 只认 dictsDir 内的相对路径（真实方案
        // 有 cn_dicts/base 这类子目录表），解析后 canonical 必须仍
        // 在 dictsDir 内；按 canonical 去重并限表数，防穿越（../、
        // 绝对路径、符号链接逃逸）与别名环递归。
        val rootPrefix = if (root.path.endsWith(File.separator)) root.path
            else root.path + File.separator
        fun visit(name: String) {
            if (seen.size >= 64) return
            if (name.isBlank() || name.startsWith("/") || name.contains('\\') ||
                name.split('/').any { it.isEmpty() || it == "." || it == ".." }
            ) {
                return
            }
            val file = runCatching { File(root, "$name.dict.yaml").canonicalFile }
                .getOrNull() ?: return
            if (!file.path.startsWith(rootPrefix)) return
            if (!file.isFile || !seen.add(file)) return
            importTables(file).forEach(::visit)
        }
        visit(main)
        return seen.toList()
    }

    /** 读 `import_tables:` 列表（`...` 之前才算表头；坏行直接结束列表，不抛错）。 */
    fun importTables(file: File): List<String> {
        val names = mutableListOf<String>()
        var inList = false
        runCatching {
            file.useLines { lines ->
                for (line in lines) {
                    if (line.trim() == "...") break
                    if (line.startsWith("import_tables:")) {
                        inList = true
                        continue
                    }
                    if (inList) {
                        val item = line.trim()
                        when {
                            item.startsWith("- ") -> names += item.removePrefix("- ").substringBefore('#').trim()
                            item.isEmpty() || item.startsWith("#") -> Unit
                            else -> inList = false
                        }
                    }
                }
            }
        }
        return names.filter { it.isNotEmpty() }
    }

    /** 词在 `.dict.yaml` 里的编码：`词<TAB>编码[<TAB>权重]`（`...` 之后才算正文），去重。 */
    fun codes(file: File, word: String): List<String> {
        if (!file.isFile) return emptyList()
        val prefix = word + "\t"
        val out = mutableListOf<String>()
        var body = false
        runCatching {
            file.useLines { lines ->
                for (line in lines) {
                    if (!body) {
                        if (line.trim() == "...") body = true
                        continue
                    }
                    if (line.startsWith(prefix)) {
                        line.split('\t').getOrNull(1)?.takeIf { it.isNotBlank() }?.let(out::add)
                    }
                }
            }
        }
        return out.distinct()
    }

    /** PLAIN 导入词库是否含该词：每行「词 权重」（空格或制表符分隔），行首词精确匹配。 */
    fun containsPlain(file: File, word: String): Boolean {
        if (!file.isFile) return false
        var found = false
        runCatching {
            file.useLines { lines ->
                for (line in lines) {
                    val first = line.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
                    if (first == word) {
                        found = true
                        break
                    }
                }
            }
        }
        return found
    }
}
