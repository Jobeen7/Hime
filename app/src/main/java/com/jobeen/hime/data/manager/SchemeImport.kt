// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.manager

import com.jobeen.hime.skin.compat.CompatLayout
import com.jobeen.hime.skin.compat.CustomLayoutJson
import com.jobeen.hime.skin.compat.CustomLayoutStore
import com.jobeen.hime.skin.model.WhitelistAction
import java.io.File

/**
 * 多目录方案导入：SAF/下载的 zip 解压到独立新目录（同名合并覆盖），
 * 再做 T9 字段注入、写启用表、切指针、部署、选首位方案。
 *
 * stripTopDir/isProtectedEntry 移植自 .6 单目录导入
 * （feature/single-dir-scheme 的 SingleSchemeImport.kt），语义不变；
 * 其余（目录名、T9 注入、导入编排）为本包新写。
 * 调用方负责：zipFile 是已落盘的暂存文件（用后自删）；部署与选方案、
 * 指针写盘、镜像写盘以 lambda 传入（本文件不碰引擎与 Context，便于单测）。
 */

/** 导入 zip 上限：256MiB（DESIGN P3；复制期与编排期双重检查）。 */
const val MAX_IMPORT_ZIP_BYTES = 256L * 1024 * 1024

/**
 * 计算可剥离的顶层目录前缀。
 *
 * 契约：
 * - [names] 为空时返回 null。
 * - 取首个名字的 `/` 之前部分为候选前缀；首个名字不含 `/` 时返回 null。
 * - 全部名字都以 `前缀 + "/"` 开头时返回该前缀，否则返回 null。
 */
fun stripTopDir(names: List<String>): String? {
    if (names.isEmpty()) return null
    val first = names.first()
    val slashIdx = first.indexOf('/')
    if (slashIdx <= 0) return null
    val prefix = first.substring(0, slashIdx)
    val prefixSlash = prefix + "/"
    if (prefix.isEmpty()) return null
    for (name in names) {
        if (!name.startsWith(prefixSlash)) return null
    }
    return prefix
}

/**
 * 判断相对路径是否为受保护的用户文件（永不覆盖）。
 *
 * 契约：
 * - rel 按 `/` 分段，任一段以 `.userdb` 结尾时返回 true。
 * - 取最后一段为文件名：根级（只有一段）的 `default.yaml` 返回 true；
 *   文件名以 `.custom.yaml` 结尾返回 true；文件名为 `custom_phrase.txt` 返回 true；
 *   文件名以 `.userdict.txt` 结尾返回 true。
 * - 其余返回 false。
 */
fun isProtectedEntry(rel: String): Boolean {
    if (rel.isEmpty()) return false
    val segments = rel.split('/')
    for (segment in segments) {
        if (segment.endsWith(".userdb")) return true
    }
    val fileName = segments.last()
    if (segments.size == 1 && fileName == "default.yaml") return true
    if (fileName.endsWith(".custom.yaml")) return true
    if (fileName == "custom_phrase.txt") return true
    if (fileName.endsWith(".userdict.txt")) return true
    return false
}

/**
 * 新目录名：包内单一顶层目录名优先，否则 zip 文件名去 .zip 后净化。
 * 净化与保留名（build、初始目录）走 [SchemeDirs.importDirName]；结果为空、
 * `.`、`..` 时回落为 `imported`（绝不让解压目标落到根本身）。
 */
fun determineDirName(topDir: String?, fallbackName: String): String {
    val raw = topDir?.takeIf { it.isNotBlank() }
        ?: fallbackName.removeSuffix(".zip").removeSuffix(".ZIP")
    val cleaned = raw.takeIf { it.isNotBlank() } ?: "imported"
    val named = SchemeDirs.importDirName(cleaned)
    return named.takeIf { it.isNotBlank() && it != "." && it != ".." } ?: "imported"
}

/** T9 字段注入映射：按 [parseSchemaFile] 读出的 schema_id 命中，与文件名无关。 */
private val T9_FIELD_INJECTIONS: Map<String, Map<String, String>> = mapOf(
    "wanxiang_t9" to mapOf(
        "layout" to "T9",
        "punctuation" to "FullWidth",
        "kind" to "PinYin",
        "candidateKind" to "T9PinYin",
    ),
    // t9i 与 t9 同为九键拼音：缺 candidateKind 时左列“可能拼音”门控必空，
    // 故与 t9 同口径注入；其 t9_processor 在当前 librime 内无注册，
    // 部署时被软跳过（engine.cc 记错后 continue，不阻断部署）。
    "wanxiang_t9i" to mapOf(
        "layout" to "T9",
        "punctuation" to "FullWidth",
        "kind" to "PinYin",
        "candidateKind" to "T9PinYin",
    ),
    "wanxiang_lite" to mapOf(
        "layout" to "Qwerty",
        "punctuation" to "FullWidth",
        "kind" to "PinYin",
        "candidateKind" to "PinYin",
    ),
    "wanxiang_english" to mapOf(
        "layout" to "Qwerty",
        "punctuation" to "HalfWidth",
        "kind" to "English",
    ),
    // 混合编码与 lite 同为全键盘拼音系：英文直输、标点半角、候选拼音；
    // 上游无 switches，故无 options 注入（见 OPTIONS_INJECTIONS 注释）。
    "wanxiang_mixedcode" to mapOf(
        "layout" to "Qwerty",
        "punctuation" to "HalfWidth",
        "kind" to "PinYin",
        "candidateKind" to "PinYin",
    ),
    // F04a 粤语拼音：全键盘粤拼（拉丁字母键序），与 lite 同口径注入，
    // 令导入的方案文件带键盘 UI 元数据（布局/标点/候选拼音门控）。
    "jyutping" to mapOf(
        "layout" to "Qwerty",
        "punctuation" to "FullWidth",
        "kind" to "PinYin",
        "candidateKind" to "PinYin",
    ),
    // 14/17 键 companion schema（随本批新增，见 T9_FIELD_INJECTIONS
    // 顶注）：14 键布局即既有 T14Keyboard——其分组与万象 14 键逐项
    // 一致（CompactLayoutGenerator.groupingFor(14) 合并 (5,4,3)，
    // 与 wanxiang_14key JSON 模式同值）；17 键布局为新增 T17Keyboard
    // （万象原分组，见 CompactLayoutGenerator.T17_GROUPS）。
    // 两者皆为紧凑拼音：candidateKind 与 t9/t9i 同口径 "T9PinYin"
    // （左列“可能拼音”门控与紧凑展开共用此值），kind PinYin，
    // 标点 FullWidth。注入是方案→布局绑定的保证：上游方案文件大多
    // 不写 layout（SchemeDisk.parseSchemaFile 兜底只认 t9/t9i 整段，
    // 14key/17key 无字段时得空串、回落全键盘），设置页加载与目录
    // 切换时 repairSchemeFiles 靠本表补字段。
    "wanxiang_14key" to mapOf(
        "layout" to "T14",
        "punctuation" to "FullWidth",
        "kind" to "PinYin",
        "candidateKind" to "T9PinYin",
    ),
    "wanxiang_17key" to mapOf(
        "layout" to "T17",
        "punctuation" to "FullWidth",
        "kind" to "PinYin",
        "candidateKind" to "T9PinYin",
    ),
)

/** 一次注入的汇总：注入后正确的文件数（已改写或原本已正确），与读/写失败而跳过的文件主干名。 */
data class InjectResult(
    val injected: Int,
    val skipped: List<String>,
)

/**
 * 原子写盘（换位后注入用）：同目录写 `<文件名>.tmp` 再 rename 覆盖，
 * 与 [SchemeEnabled.writeEnabledCustomFile] 同口径。写盘中途失败时
 * 原文件保持旧内容（不截断、不半写），tmp 删掉；返回 false 表示
 * 写盘未完成（调用方记 skipped）。同一线程同步执行，不换线程/队列；
 * tmp 名与启用表的 tmp 名（default.custom.yaml.tmp）不冲突。
 */
internal fun writeInjectFileAtomically(file: File, text: String): Boolean {
    val parent = file.parentFile ?: return false
    val tmpFile = File(parent, file.name + ".tmp")
    return try {
        tmpFile.writeText(text)
        if (!tmpFile.renameTo(file)) {
            tmpFile.delete()
            false
        } else {
            true
        }
    } catch (_: Exception) {
        tmpFile.delete()
        false
    }
}

/**
 * 对本次解压出的根级方案文件做 T9 字段注入（只改 schema: 段内四键）。
 *
 * 契约：
 * - 每个主干名对应 `dir/<主干>.schema.yaml`；解析不到 schema_id（无 schema: 段、
 *   读失败）时记 skipped，不中断。
 * - schema_id 不在三映射内时原样不动（不计 injected、不计 skipped）。
 * - 映射键：段内有则替换值（保留原缩进、值加双引号），无则插到段尾
 *   （用段内首个键的缩进，无则两空格）；其余行（含 options/speller）原样不动。
 * - wanxiang_english 不写 candidateKind，段内已有则删行。
 * - 写盘走 tmp＋rename 原子写：写盘失败记 skipped、不中断，且原文件内容不变。
 */
/**
 * 主干拼路径前的校验：主干只许单段文件名（无分隔符/穿越），且
 * 解析后的父目录须恰为 [dir]（符号链接指向目录外同样拒）。
 */
private fun schemaFileIn(dir: File, stem: String): File? {
    if (stem.isEmpty() || stem == "." || stem == ".." ||
        stem.any { it == '/' || it == '\\' || it.code == 0 }
    ) {
        return null
    }
    val file = File(dir, "$stem.schema.yaml")
    val parent = runCatching { file.canonicalFile.parentFile }.getOrNull()
    val root = runCatching { dir.canonicalFile }.getOrNull()
    return file.takeIf { parent != null && parent == root }
}

fun injectT9Fields(dir: File, filenameStems: List<String>): InjectResult {
    var injected = 0
    val skipped = mutableListOf<String>()
    for (stem in filenameStems) {
        val file = schemaFileIn(dir, stem)
        if (file == null) {
            skipped.add(stem)
            continue
        }
        val disk = try {
            parseSchemaFile(file)
        } catch (_: Exception) {
            null
        }
        if (disk == null) {
            skipped.add(stem)
            continue
        }
        val fields = T9_FIELD_INJECTIONS[disk.id] ?: continue
        val ok = try {
            injectSchemaFields(file, fields, disk.id == "wanxiang_english")
        } catch (_: Exception) {
            false
        }
        if (ok) injected++ else skipped.add(stem)
    }
    return InjectResult(injected, skipped)
}

/** 一项 options 段条目：name/key/keys/lock/value 与内置三文件逐方案旧值一致。 */
private data class OptionItem(
    val name: String,
    val key: String,
    val keys: String,
    val lock: Boolean,
    val value: Boolean,
)

/**
 * options 段注入映射：开关到引擎的唯一桥。导入的上游包本来就没有
 * options: 段，不补则英文方案的 ascii_mode 等开关再次脱节（2026-10-19
 * 旧修在多目录下的复发）。t9i 取与 t9 相同的口径。
 * 14/15/17 键取与 t9 相同的口径：三者 companion schema 的 options 段
 * 彼此相同、与 t9 一致（s2t lock:false、ascii_mode lock:true）。
 * wanxiang_mixedcode 不在映射内：上游无 switches 段，options 无桥可接；
 * 内置适配源同样不写 options（见 tools/wanxiang-builtin/README.md）。
 */
/**
 * 六条共用的默认 options 列表（E-NEW-3）：t9/lite/t9i/14/15/17 逐字相同
 *（s2t lock:false、emoji lock:false、ascii_mode lock:true，value 全 false）。
 * wanxiang_english 口径不同，单独保留。
 */
private val DEFAULT_OPTIONS = listOf(
    OptionItem("traditional_chinese_enabled", "s2t", "[s2s, s2t, s2hk, s2tw]", false, false),
    OptionItem("emoji_enabled", "emoji", "[emoji]", false, false),
    OptionItem("ascii_mode_enabled", "ascii_mode", "[ascii_mode]", true, false),
)

private val OPTIONS_INJECTIONS: Map<String, List<OptionItem>> = mapOf(
    "wanxiang_t9" to DEFAULT_OPTIONS,
    "wanxiang_lite" to DEFAULT_OPTIONS,
    "wanxiang_english" to listOf(
        OptionItem("traditional_chinese_enabled", "s2t", "[s2s, s2t, s2hk, s2tw]", true, false),
        OptionItem("emoji_enabled", "emoji", "[emoji]", false, false),
        OptionItem("ascii_mode_enabled", "ascii_mode", "[ascii_mode]", false, false),
    ),
    "wanxiang_t9i" to DEFAULT_OPTIONS,
    "wanxiang_14key" to DEFAULT_OPTIONS,
    "wanxiang_15key" to DEFAULT_OPTIONS,
    "wanxiang_17key" to DEFAULT_OPTIONS,
)

/**
 * 对本次解压出的根级方案文件做 options 段注入（只改顶格 options: 段）。
 *
 * 契约（与 [injectT9Fields] 同口径）：
 * - schema_id 不在映射内时原样不动（不计 injected、不计 skipped）。
 * - 无 options: 段时在文件尾追加整段；有则逐项比对：缺项补整项，
 *   已有项的 lock/value 与旧值不符则纠正，key/keys 原样不动。
 * - 已正确的文件不改写（幂等，不 churn mtime）。
 * - 解析不到 schema_id 或写盘异常记 skipped，不中断；写盘走 tmp＋rename
 *   原子写，失败时原文件内容不变。
 */
fun injectOptionsSegments(dir: File, filenameStems: List<String>): InjectResult {
    var injected = 0
    val skipped = mutableListOf<String>()
    for (stem in filenameStems) {
        val file = schemaFileIn(dir, stem)
        if (file == null) {
            skipped.add(stem)
            continue
        }
        val disk = try {
            parseSchemaFile(file)
        } catch (_: Exception) {
            null
        }
        if (disk == null) {
            skipped.add(stem)
            continue
        }
        val expected = OPTIONS_INJECTIONS[disk.id] ?: continue
        val ok = try {
            if (file.length() > MAX_SCHEMA_YAML_BYTES) throw java.io.IOException("schema too large")
            val lines = file.readText().split("\n")
            val out = transformOptionsLines(lines, expected)
            if (out != lines) writeInjectFileAtomically(file, out.joinToString("\n")) else true
        } catch (_: Exception) {
            false
        }
        if (ok) injected++ else skipped.add(stem)
    }
    return InjectResult(injected, skipped)
}

/**
 * 纯行变换：对方案文件行做 options 段注入，返回新行（调用方比对后写盘）。
 * 顶格 `options:` 行缺失时在尾部追加整段；已有时逐项补齐/纠正 lock/value，
 * 未知条目与空行原样保留。实现为整段重建，不做行号算术。
 */
private fun transformOptionsLines(
    lines: List<String>,
    expected: List<OptionItem>,
): List<String> {
    val optionsIdx = lines.indexOfFirst { line ->
        val firstNonWs = line.indexOfFirst { !it.isWhitespace() }
        firstNonWs == 0 && line.trim() == "options:"
    }
    if (optionsIdx < 0) {
        val out = lines.toMutableList()
        // split 尾空行（文件以换行结尾时）会把追加段顶到空行之后，
        // 属正常空行分隔，不影响 YAML 解析。
        out.add("options:")
        for (item in expected) out.addAll(optionItemLines(item))
        return out
    }
    var blockEnd = lines.size
    for (i in optionsIdx + 1 until lines.size) {
        val line = lines[i]
        if (line.isBlank()) continue
        val firstNonWs = line.indexOfFirst { !it.isWhitespace() }
        if (firstNonWs == 0) {
            blockEnd = i
            break
        }
    }
    val expectedByName = expected.associateBy { it.name }
    val out = mutableListOf<String>()
    out.addAll(lines.subList(0, optionsIdx + 1))
    val seen = mutableSetOf<String>()
    var i = optionsIdx + 1
    while (i < blockEnd) {
        val line = lines[i]
        val m = ITEM_NAME_REGEX.find(line)
        if (m == null) {
            out.add(line)
            i++
            continue
        }
        var j = i + 1
        while (j < blockEnd && ITEM_NAME_REGEX.find(lines[j]) == null) j++
        val name = m.groupValues[2].trim()
        val itemLines = lines.subList(i, j)
        val want = expectedByName[name]
        if (want != null) {
            seen.add(name)
            out.addAll(correctOptionItemLines(itemLines, want))
        } else {
            out.addAll(itemLines)
        }
        i = j
    }
    for (item in expected) {
        if (item.name !in seen) out.addAll(optionItemLines(item))
    }
    out.addAll(lines.subList(blockEnd, lines.size))
    return out
}

private val ITEM_NAME_REGEX = Regex("""^(\s*)- name: (.+)$""")

/** 纠正单条目内的 lock/value 行（保留原缩进；缺失则补在条目尾）。 */
private fun correctOptionItemLines(
    itemLines: List<String>,
    want: OptionItem,
): List<String> {
    val out = itemLines.toMutableList()
    val lockIdx = out.indexOfFirst { it.trim().startsWith("lock:") }
    if (lockIdx >= 0) {
        val indent = out[lockIdx].substringBefore("lock:")
        out[lockIdx] = indent + "lock: " + want.lock
    } else {
        out.add("    lock: " + want.lock)
    }
    val valueIdx = out.indexOfFirst { it.trim().startsWith("value:") }
    if (valueIdx >= 0) {
        val indent = out[valueIdx].substringBefore("value:")
        out[valueIdx] = indent + "value: " + want.value
    } else {
        out.add("    value: " + want.value)
    }
    return out
}

private fun optionItemLines(item: OptionItem): List<String> = listOf(
    "  - name: " + item.name,
    "    key: " + item.key,
    "    keys: " + item.keys,
    "    lock: " + item.lock,
    "    value: " + item.value,
)

/**
 * 改写单个方案文件的 schema: 段：映射键替换/插入，english 删 candidateKind。
 * 返回 false 当且仅当找不到顶格 `schema:` 行或原子写盘失败（调用方记 skipped）；
 * 写盘失败时原文件内容不变。行尾换行按原文保留（split/join 不增不减）。
 * 已正确的文件不改写（幂等）。
 */
private fun injectSchemaFields(
    file: File,
    fields: Map<String, String>,
    deleteCandidateKind: Boolean,
): Boolean {
    if (file.length() > MAX_SCHEMA_YAML_BYTES) return false
    val lines = file.readText().split("\n")
    val out = transformSchemaLines(lines, fields, deleteCandidateKind) ?: return false
    if (out != lines && !writeInjectFileAtomically(file, out.joinToString("\n"))) return false
    return true
}

/** 纯行变换：对方案文件行做 schema: 段注入，返回新行；找不到顶格 schema: 行返回 null。 */
internal fun transformSchemaLines(
    lines: List<String>,
    fields: Map<String, String>,
    deleteCandidateKind: Boolean,
): List<String>? {
    val schemaIdx = lines.indexOfFirst { line ->
        val firstNonWs = line.indexOfFirst { !it.isWhitespace() }
        firstNonWs == 0 && line.trim() == "schema:"
    }
    if (schemaIdx < 0) return null
    var blockEnd = lines.size
    for (i in schemaIdx + 1 until lines.size) {
        val line = lines[i]
        if (line.isBlank()) continue
        val firstNonWs = line.indexOfFirst { !it.isWhitespace() }
        if (firstNonWs == 0) {
            blockEnd = i
            break
        }
    }
    val found = mutableSetOf<String>()
    val newBlock = mutableListOf<String>()
    var blockIndent: String? = null
    for (i in schemaIdx + 1 until blockEnd) {
        val line = lines[i]
        if (line.isBlank()) {
            newBlock.add(line)
            continue
        }
        val firstNonWs = line.indexOfFirst { !it.isWhitespace() }
        if (firstNonWs <= 0) {
            newBlock.add(line)
            continue
        }
        val colon = line.indexOf(':')
        if (colon <= 0) {
            newBlock.add(line)
            continue
        }
        val key = line.substring(0, colon).trim()
        if (blockIndent == null) blockIndent = line.substring(0, firstNonWs)
        if (deleteCandidateKind && key == "candidateKind") continue
        val value = fields[key]
        if (value != null) {
            found.add(key)
            newBlock.add(line.substring(0, firstNonWs) + key + ": \"" + value + "\"")
        } else {
            newBlock.add(line)
        }
    }
    val indent = blockIndent ?: "  "
    for ((key, value) in fields) {
        if (key !in found) newBlock.add(indent + key + ": \"" + value + "\"")
    }
    val out = mutableListOf<String>()
    out.addAll(lines.subList(0, schemaIdx + 1))
    out.addAll(newBlock)
    out.addAll(lines.subList(blockEnd, lines.size))
    return out
}

/** 导入失败种类（调用方据此 toast；DEPLOY_FAILED/DEPLOY_TIMEOUT 时调用方回滚指针＋镜像）。 */
enum class ImportFailure {
    NOT_ZIP,
    TOO_LARGE,
    NO_SCHEMA,
    /** 怪包：重复/冲突/超长/超深/超条目——包本身有问题，与磁盘错误区分。 */
    BAD_PACKAGE,
    IO_ERROR,
    DEPLOY_FAILED,
    DEPLOY_TIMEOUT,
}

/** 导入结果：成功带新目录名、新方案 id、注入汇总；失败带种类与原始异常（可空）。 */
sealed interface ImportOutcome {
    data class Success(
        val dirName: String,
        val newSchemaIds: List<String>,
        val injected: Int,
        val injectSkipped: List<String>,
    ) : ImportOutcome

    data class Failed(
        val failure: ImportFailure,
        val cause: Throwable? = null,
    ) : ImportOutcome
}

/**
 * 存量修复：对目录内已有的根级方案文件补齐 schema: 字段与 options: 段
 * （与导入注入同口径，仅写内容有变的文件）。只修传入的目录，不动 shared。
 * 调用点：目录切换前、设置页加载当前目录时——覆盖导入前已落盘的旧目录。
 */
fun repairSchemeFiles(dir: File) {
    val stems = dir.listFiles { f -> f.isFile && f.name.endsWith(".schema.yaml") }
        ?.map { it.name.removeSuffix(".schema.yaml") }
        ?: return
    if (stems.isEmpty()) return
    injectT9Fields(dir, stems)
    injectOptionsSegments(dir, stems)
}

/** 一次布局绑定的汇总：已落存储的布局 id，与有布局文件但未落存储的方案主干名。 */
data class LayoutBindResult(
    val bound: List<String>,
    val skipped: List<String>,
)

/** 布局文件上限：与 [CustomLayoutStore] 读盘上限同口径，超限的布局不落存储（读盘侧同样拒收）。 */
private const val MAX_LAYOUT_FILE_BYTES = 1024L * 1024L

/**
 * 导入方案绑定自定义布局（§3.1-15）：包内与方案同主干的 `<stem>.layout.json`
 * （F10 JSON 形状，rows[].keys[]）经 [CustomLayoutJson.fromJson] 解析后
 * 交 [saveLayout] 落自定义布局存储；方案 `layout:` 字段写了
 * `custom:<id>` 时改按该 id 绑定（文件先找 `<id>.layout.json`，无则
 * 回落 `<stem>.layout.json`）。运行时 `custom:<id>` 走同一存储建键盘，
 * 引用至此才有东西可读；无此绑定时方案的自定义布局引用恒落空。
 *
 * 契约：
 * - 无布局文件时不写存储（不计 bound、不计 skipped）。
 * - 布局文件超限/读失败/解析失败、目标 id 非法、或 saveLayout 返回
 *   false/抛异常时记 skipped，不抛异常、不中断其余方案。
 * - 绑定是可选附加：调用方不得因 skipped 使整单导入失败（与注入
 *   skipped 整单失败不同口径——布局坏了方案本身仍可用）。
 * - 本文件不碰 Context：存储写盘由调用方以 lambda 传入
 *   （生产传 `CustomLayoutStore.save(context, it)`）。
 * - 布局字段与文件名来自包内文件，不可信：拼路径前只用
 *   [CustomLayoutStore.isValidId] 通过的 id，非法 id 永不进路径。
 */
fun bindImportedLayouts(
    dir: File,
    schemaIds: List<String>,
    saveLayout: (CompatLayout) -> Boolean,
): LayoutBindResult {
    val bound = mutableListOf<String>()
    val skipped = mutableListOf<String>()
    for (stem in schemaIds) {
        // F7：stem 进路径前先校验（与 refId/targetId 同口径）：非法 id
        // 永不进路径，直接记 skipped——否则 `../x` 会读到包目录外的
        // schema 文件（读动作本身已越界，即使最终不落存储）。
        if (!CustomLayoutStore.isValidId(stem)) {
            skipped.add(stem)
            continue
        }
        val refId = parseSchemaFile(File(dir, "$stem.schema.yaml"))?.layout
            ?.takeIf { it.startsWith(WhitelistAction.CUSTOM_LAYOUT_PREFIX) }
            ?.removePrefix(WhitelistAction.CUSTOM_LAYOUT_PREFIX)
            ?.takeIf { it.isNotBlank() }
        val targetId = refId ?: stem
        val stemFile = if (CustomLayoutStore.isValidId(stem)) {
            File(dir, "$stem.layout.json").takeIf { it.isFile }
        } else {
            null
        }
        val layoutFile = if (refId != null && CustomLayoutStore.isValidId(refId)) {
            File(dir, "$refId.layout.json").takeIf { it.isFile } ?: stemFile
        } else {
            stemFile
        }
        if (layoutFile == null) continue
        if (!CustomLayoutStore.isValidId(targetId)) {
            skipped.add(stem)
            continue
        }
        val layout = readLayoutFile(layoutFile, targetId)
        if (layout == null) {
            skipped.add(stem)
            continue
        }
        if (runCatching { saveLayout(layout) }.getOrDefault(false)) {
            bound.add(targetId)
        } else {
            skipped.add(stem)
        }
    }
    return LayoutBindResult(bound, skipped)
}

/** 读布局文件并解析：超限/读失败/解析失败返回 null（调用方记 skipped）。 */
private fun readLayoutFile(file: File, layoutId: String): CompatLayout? {
    return runCatching {
        if (!file.isFile || file.length() > MAX_LAYOUT_FILE_BYTES) return null
        CustomLayoutJson.fromJson(file.readText(Charsets.UTF_8), layoutId)
    }.getOrNull()
}

