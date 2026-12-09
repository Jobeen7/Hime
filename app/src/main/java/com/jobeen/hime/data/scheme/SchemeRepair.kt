// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import com.jobeen.hime.data.manager.parseDefaultYamlSchemaList
import com.jobeen.hime.skin.store.AtomicFiles
import java.io.File

/** 一项修复写入：目标文件（包内相对路径）、新全文、是否为新建。 */
data class RepairChange(
    val file: String,
    val newText: String,
    val isCreate: Boolean,
)

/** 修复计划：同文件修复已合并；空计划表示无事可做。 */
data class RepairPlan(
    val changes: List<RepairChange>,
) {
    val isEmpty: Boolean get() = changes.isEmpty()
}

/** 修复结果：备份目录（仅新建以外的写入才备份）、已写文件、失败。 */
data class RepairResult(
    val backupDir: File?,
    val written: List<String>,
    val failures: List<String>,
)

/**
 * 检测修复的写入端。
 *
 * `patchSchemaList` 是行级文本改写（保留换行符与缩进），不经过 YAML
 * 解析器回写；含注释/非常规缩进的 default.yaml 由单测覆盖。
 * 非新建动作写入前先整目录备份 `.backup-检测修复-时间戳`；
 * 逐文件 tmp+rename 原子写。
 */
object SchemeRepair {

    fun buildDefaultYaml(schemaIds: List<String>): String = buildString {
        appendLine("schema_list:")
        schemaIds.forEach { appendLine("  - schema: $it") }
    }

    /**
     * 行级改写 default.yaml 的 schema_list：删失效项、补缺项。
     * 保留原换行符（\n 或 \r\n）、原缩进与注释；无 schema_list 段时在末尾追加。
     */
    fun patchSchemaList(text: String, add: List<String>, remove: List<String>): String {
        // 行级解析认顶格 "schema_list:"，BOM 会让首行匹配失败：先剥 BOM（去 BOM 本就是修复动作之一）。
        val cleanText = SchemeYamlKeys.stripBom(text)
        val newline = if (cleanText.contains("\r\n")) "\r\n" else "\n"
        // 末尾换行先剥掉，处理完再补回，避免 split 产生的空尾元素被当成段内空行。
        val endsWithNewline = cleanText.endsWith(newline)
        val rawLines = cleanText.split(newline)
        val lines = if (endsWithNewline && rawLines.isNotEmpty() && rawLines.last().isEmpty()) {
            rawLines.dropLast(1).toMutableList()
        } else {
            rawLines.toMutableList()
        }
        val join = { parts: List<String> ->
            parts.joinToString(newline) + if (endsWithNewline) newline else ""
        }
        var sectionIndex = -1
        var itemIndent = "  "
        for (i in lines.indices) {
            val line = lines[i]
            if (line.isBlank() || line.trimStart().startsWith("#")) continue
            if (line.first().isWhitespace()) continue
            if (line.trim() == "schema_list:") {
                sectionIndex = i
                break
            }
        }
        if (sectionIndex < 0) {
            if (add.isEmpty()) return cleanText
            val out = StringBuilder(cleanText)
            if (out.isNotEmpty() && !out.endsWith(newline)) out.append(newline)
            out.append("schema_list:").append(newline)
            add.forEach { out.append("  - schema: $it").append(newline) }
            return out.toString()
        }
        // 找段内第一个列表项的缩进。
        for (i in sectionIndex + 1 until lines.size) {
            val line = lines[i]
            if (line.isBlank()) continue
            if (!line.first().isWhitespace()) break
            if (line.trimStart().startsWith("- ")) {
                itemIndent = line.takeWhile { it == ' ' || it == '\t' }
                break
            }
            break
        }
        val listed = parseDefaultYamlSchemaList(cleanText)
        val toAdd = add.filter { it !in listed }
        val kept = mutableListOf<String>()
        var i = sectionIndex + 1
        var sectionEnd = lines.size
        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) {
                kept += line
                i++
                continue
            }
            if (!line.first().isWhitespace()) {
                sectionEnd = i
                break
            }
            val content = line.trimStart()
            if (content.startsWith("- ")) {
                val item = content.removePrefix("- ").trim()
                val id = if (item.startsWith("schema:")) {
                    val raw = item.removePrefix("schema:").trim()
                    // scalarOrNull 把 YAML null 字面量与空值都折成 null；
                    // 删失效项时 null 字面量本身就是要删的 id。
                    SchemeYamlKeys.scalarOrNull(raw)
                        ?: raw.substringBefore("#").trim().takeIf { it == "null" }
                } else {
                    SchemeYamlKeys.scalarOrNull(item)
                }
                if (id != null && id in remove) {
                    i++
                    continue
                }
            }
            kept += line
            i++
        }
        val out = mutableListOf<String>()
        out += lines.subList(0, sectionIndex + 1)
        out += kept
        toAdd.forEach { out += "$itemIndent- schema: $it" }
        out += lines.subList(sectionEnd, lines.size)
        return join(out)
    }

    /** 把一组修复合并成逐文件计划；无实际改动的修复直接跳过。 */
    fun plan(root: File, fixes: List<HealthFix>): RepairPlan {
        val byFile = linkedMapOf<String, MutableList<HealthFix>>()
        for (fix in fixes) byFile.getOrPut(fix.targetFile) { mutableListOf() } += fix
        val changes = mutableListOf<RepairChange>()
        for ((rel, fileFixes) in byFile) {
            val file = File(root, rel)
            val current = if (file.isFile) runCatching { file.readText() }.getOrNull() else null
            var text = current
            var isCreate = false
            var changed = false
            for (fix in fileFixes) {
                when (fix.kind) {
                    FixKind.CREATE_DEFAULT -> {
                        if (current != null) continue
                        val ids = root.listFiles()
                            ?.filter { it.isFile && it.name.endsWith(".schema.yaml") }
                            ?.sortedBy { it.name }
                            ?.map {
                                val t = runCatching { it.readText() }.getOrNull() ?: ""
                                SchemeYamlKeys.readSchemaId(t)
                                    ?: it.name.removeSuffix(".schema.yaml")
                            } ?: emptyList()
                        text = buildDefaultYaml(ids)
                        isCreate = true
                        changed = true
                    }
                    FixKind.APPEND_TO_LIST -> {
                        val id = fix.schemaId ?: continue
                        val base = text ?: ""
                        val listed = parseDefaultYamlSchemaList(base)
                        if (id in listed) continue
                        text = patchSchemaList(base, add = listOf(id), remove = emptyList())
                        changed = true
                    }
                    FixKind.REMOVE_FROM_LIST -> {
                        val id = fix.schemaId ?: continue
                        val base = text ?: continue
                        val listed = parseDefaultYamlSchemaList(base)
                        if (id !in listed) continue
                        text = patchSchemaList(base, add = emptyList(), remove = listOf(id))
                        changed = true
                    }
                    FixKind.REMOVE_BOM -> {
                        val base = text ?: continue
                        if (!base.startsWith("\uFEFF")) continue
                        text = base.substring(1)
                        changed = true
                    }
                }
            }
            if (changed && text != null) changes += RepairChange(rel, text, isCreate)
        }
        return RepairPlan(changes)
    }

    /**
     * 应用修复：非新建写入前先整目录备份；逐文件原子写；单文件失败
     * 收集进结果，不中断其余文件。
     */
    fun apply(root: File, plan: RepairPlan): RepairResult {
        if (plan.isEmpty) return RepairResult(null, emptyList(), emptyList())
        val needsBackup = plan.changes.any { !it.isCreate }
        val backupDir = if (needsBackup) SchemeBackups.createBackup(root) else null
        if (needsBackup && backupDir == null) {
            return RepairResult(null, emptyList(), listOf("备份失败，未写入任何文件"))
        }
        val written = mutableListOf<String>()
        val failures = mutableListOf<String>()
        for (change in plan.changes) {
            try {
                val target = File(root, change.file)
                target.parentFile?.mkdirs()
                AtomicFiles.write(target, change.newText)
                written += change.file
            } catch (e: Exception) {
                failures += "${change.file}: ${e.message}"
            }
        }
        return RepairResult(backupDir, written, failures)
    }
}
