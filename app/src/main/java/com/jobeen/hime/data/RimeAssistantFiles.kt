/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data

import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.base.util.FileUtil
import com.jobeen.hime.data.manager.SchemeDirs
import com.jobeen.hime.skin.store.AtomicFiles
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** 提案与当前配置不一致：整批拒绝，不写任何活动文件。 */
class RimeAssistantConflict(message: String) : IllegalStateException(message)

/** A bounded, detached configuration workspace. No method here writes to a live profile. */
internal object RimeAssistantFiles {
    const val MAX_FILE_BYTES = 256 * 1024
    const val MAX_TOTAL_BYTES = 2 * 1024 * 1024
    const val MAX_FILES = 128
    const val MAX_WRITES = 16
    const val DIRECTORY = "rime-assistant"
    private val reserved = setOf("user.yaml", "installation.yaml", "shared_data_version.yaml")

    @Serializable data class Target(val profile: String, val path: String)
    class Document(val content: String, val sha256: String, val bytes: Int, private val original: ByteArray) {
        fun originalBytes(): ByteArray = original.copyOf()
    }
    data class Snapshot(val target: Target, val files: Map<String, Document>) {
        val expected get() = files.mapValues { it.value.sha256 }
        val fingerprint: String get() = digest(buildString {
            append(target.profile).append('\u0000').append(target.path).append('\u0000')
            files.toSortedMap().forEach { (name, document) ->
                append(name).append('\u0000').append(document.sha256).append('\n')
            }
        }.toByteArray(Charsets.UTF_8))
    }
    @Serializable data class Plan(
        val target: Target,
        val expected: Map<String, String?>,
        val payloadHashes: Map<String, String>,
    )

    /** A page-only receipt, issued exclusively after the owner successfully installs a save. */
    class UndoRecord private constructor(
        private val before: Snapshot,
        private val changed: Set<String>,
        val expectedAfter: Map<String, String>,
    ) {
        val target: Target get() = before.target
        val created: Set<String> = changed - before.files.keys
        val replaced: Set<String> = changed - created
        @Volatile private var undone = false

        fun verify(user: File) {
            check(!undone) { "This Rime assistant save has already been undone" }
            require(user.canonicalPath == target.path && File(target.path).canonicalPath == target.path)
            RimeAssistantFiles.verify(user, expectedAfter)
        }

        fun verifyCreated(user: File, name: String) {
            require(name in created && allowed(name))
            require(read(child(user, name)).sha256 == expectedAfter.getValue(name)) {
                "New Rime configuration changed: $name"
            }
        }

        internal fun original(name: String): Document {
            require(name in replaced)
            return before.files.getValue(name)
        }

        internal fun completed() { undone = true }

        companion object {
            internal fun installed(before: Snapshot, hashes: Map<String, String>): UndoRecord =
                UndoRecord(before, hashes.keys.toSet(), before.expected + hashes)
        }
    }

    class SaveReceipt internal constructor() {
        @Volatile private var result: UndoRecord? = null
        internal fun completed(record: UndoRecord) { result = record }
        fun undoRecord(): UndoRecord = checkNotNull(result) { "The Rime save did not complete" }
    }

    // Only in-flight owner handoffs live here; page records are never persisted or replayed.
    private val saves = ConcurrentHashMap<UUID, SaveReceipt>()
    private val undos = ConcurrentHashMap<UUID, UndoRecord>()

    fun expectSave(id: UUID): SaveReceipt = SaveReceipt().also { check(saves.putIfAbsent(id, it) == null) }
    fun forgetSave(id: UUID) { saves.remove(id) }

    fun saveCompletion(id: UUID, source: Snapshot, plan: Plan): () -> Unit {
        val receipt = saves[id]
        return { receipt?.completed(UndoRecord.installed(source, plan.payloadHashes.toMap())) }
    }

    fun handoffUndo(record: UndoRecord): UUID = UUID.randomUUID().also { check(undos.putIfAbsent(it, record) == null) }
    fun takeUndo(id: UUID): UndoRecord = checkNotNull(undos.remove(id)) { "This Rime undo request has expired" }
    fun forgetUndo(id: UUID) { undos.remove(id) }

    /** A reverse payload may restore bytes and remove only creations proved by this saved receipt. */
    fun stageUndo(root: File, record: UndoRecord, user: File): File {
        record.verify(user)
        check(root.mkdirs())
        try {
            record.replaced.forEach { name ->
                AtomicFiles.write(child(root, name), record.original(name).originalBytes())
            }
            validateUndo(root, record, user)
            return root
        } catch (error: Throwable) {
            FileUtil.delete(root).exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
    }

    fun validateUndo(payload: File, record: UndoRecord, user: File) {
        record.verify(user)
        require(payload.isDirectory)
        val entries = requireNotNull(payload.listFiles())
        require(entries.map { it.name }.toSet() == record.replaced && entries.size == record.replaced.size)
        var bytes = 0
        record.replaced.forEach { name ->
            val document = read(child(payload, name))
            require(document.sha256 == record.original(name).sha256) { "Rime undo payload changed: $name" }
            bytes += document.bytes
            require(bytes <= MAX_TOTAL_BYTES)
        }
        record.created.forEach { record.verifyCreated(user, it) }
    }

    /** Only root-level configuration YAML, never dictionaries, metadata or executable files. */
    fun allowed(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return name.isNotEmpty() && name.toByteArray(Charsets.UTF_8).size <= 240 &&
            name.first() != '.' && name.none { it.isISOControl() || it in "/\\:\u0000" } &&
            name == name.trim() && lower.endsWith(".yaml") && !lower.endsWith(".dict.yaml") &&
            lower !in reserved && ".userdb" !in lower
    }

    /** Join a path under root; the result must stay inside root (no traversal, no symlink escape). */
    private fun safeChild(root: File, path: String): File {
        val base = root.canonicalFile
        val joined = File(base, path).canonicalFile
        require(joined == base || joined.path.startsWith(base.path + File.separator)) {
            "Configuration path leaves the current profile"
        }
        return joined
    }

    private fun child(root: File, name: String): File {
        require(allowed(name)) { "Unsupported Rime configuration: $name" }
        return safeChild(root.canonicalFile, name).also {
            require(it.canonicalFile.parentFile == root.canonicalFile) { "Configuration path leaves the current profile" }
        }
    }

    private fun names(root: File): Set<String> {
        require(root.isDirectory && root.canRead()) { "Cannot read the current Rime directory" }
        val entries = requireNotNull(root.listFiles()) { "Cannot list the current Rime directory" }
        val names = entries.filter { allowed(it.name) }.mapNotNull { entry ->
            val safe = child(root, entry.name)
            if (safe.isDirectory) null else {
                require(safe.isFile) { "Configuration is not a regular file: ${entry.name}" }
                entry.name
            }
        }.toSet()
        require(names.size <= MAX_FILES) { "Too many Rime configuration files (maximum $MAX_FILES)" }
        return names
    }

    private fun read(file: File): Document {
        require(file.isFile && file.length() <= MAX_FILE_BYTES) { "Rime configuration exceeds 256 KiB: ${file.name}" }
        val bytes = ByteArrayOutputStream()
        file.inputStream().use { input ->
            val chunk = ByteArray(8192)
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                require(count <= MAX_FILE_BYTES - bytes.size()) { "Rime configuration exceeds 256 KiB: ${file.name}" }
                bytes.write(chunk, 0, count)
            }
        }
        val data = bytes.toByteArray()
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString()
        require('\u0000' !in text) { "Configuration contains binary data: ${file.name}" }
        return Document(text, digest(data), data.size, data)
    }

    fun capture(target: Target): Snapshot {
        require(SchemeDirs.isValidDirName(target.profile))
        val root = File(target.path)
        require(root.canonicalPath == target.path) { "Rime configuration target is not canonical" }
        val files = linkedMapOf<String, Document>()
        var bytes = 0
        names(root).sorted().forEach { name ->
            val document = read(child(root, name))
            require(document.bytes <= MAX_TOTAL_BYTES - bytes) { "Rime configurations exceed 2 MiB in total" }
            bytes += document.bytes
            files[name] = document
        }
        return Snapshot(target, files).also { verify(root, it.expected) }
    }

    /** Compare the inventory too: a newly created include must invalidate the old proposal. */
    fun verify(root: File, expected: Map<String, String?>) {
        require(expected.size <= MAX_FILES + MAX_WRITES && expected.keys.all(::allowed))
        require(expected.values.all { it == null || it.matches(Regex("[0-9a-f]{64}")) })
        if (names(root) != expected.filterValues { it != null }.keys) {
            throw RimeAssistantConflict("Rime configuration files changed. Reload the assistant.")
        }
        var bytes = 0
        expected.forEach { (name, hash) ->
            val file = child(root, name)
            val actual = if (file.exists()) read(file) else null
            if (actual?.sha256 != hash) throw RimeAssistantConflict("Rime configuration changed: $name")
            bytes += actual?.bytes ?: 0
            require(bytes <= MAX_TOTAL_BYTES) { "Rime configurations exceed 2 MiB in total" }
        }
    }

    fun validateChanges(snapshot: Snapshot, changes: Map<String, String>) {
        require(changes.size in 1..MAX_WRITES && changes.keys.all(::allowed)) { "Invalid Rime file operations" }
        var bytes = 0
        changes.forEach { (name, content) ->
            val size = content.toByteArray(Charsets.UTF_8).size
            require(size <= MAX_FILE_BYTES && size <= MAX_TOTAL_BYTES - bytes && '\u0000' !in content) {
                "Rime proposal exceeds the file size limit: $name"
            }
            bytes += size
            validateYamlDocument(content)
            require(snapshot.files[name]?.content != content) { "Rime proposal does not change $name" }
        }
        val resulting = snapshot.files.filterKeys { it !in changes }.values.sumOf { it.bytes } + bytes
        require(resulting <= MAX_TOTAL_BYTES && (snapshot.files.keys + changes.keys).size <= MAX_FILES) {
            "Rime proposal exceeds the workspace limit"
        }
    }

    /** Call only after explicit user confirmation. The live profile stays untouched. */
    fun stage(root: File, snapshot: Snapshot, changes: Map<String, String>): UUID {
        validateChanges(snapshot, changes)
        verify(File(snapshot.target.path), snapshot.expected)
        val id = UUID.randomUUID()
        val job = safeChild(root.canonicalFile, id.toString())
        check(job.mkdirs())
        try {
            val hashes = changes.mapValues { (name, content) ->
                AtomicFiles.write(safeChild(job, "payload/$name"), content)
                digest(content.toByteArray(Charsets.UTF_8))
            }
            val expected: Map<String, String?> = snapshot.expected + changes.keys.filter { it !in snapshot.files }.associateWith { null }
            AtomicFiles.write(safeChild(job, "plan.json"), Json.encodeToString(Plan(snapshot.target, expected, hashes)))
            return id
        } catch (error: Throwable) {
            FileUtil.delete(job).exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
    }

    fun readPlan(job: File): Plan {
        val file = safeChild(job, "plan.json")
        require(file.isFile && file.length() <= 256 * 1024) { "Invalid Rime assistant save plan" }
        return Json.decodeFromString<Plan>(file.readText())
    }

    /** Revalidate staged bytes, destinations and all source hashes on the native owner. */
    fun validatedPayload(job: File, user: File, plan: Plan): File {
        require(user.canonicalPath == plan.target.path)
        verify(user, plan.expected)
        require(plan.payloadHashes.size in 1..MAX_WRITES && plan.payloadHashes.keys.all(::allowed))
        require(plan.payloadHashes.keys.all { it in plan.expected })
        val payload = safeChild(job, "payload")
        require(payload.isDirectory)
        val entries = requireNotNull(payload.listFiles())
        require(entries.map { it.name }.toSet() == plan.payloadHashes.keys && entries.size == plan.payloadHashes.size)
        var bytes = 0
        val changes = linkedMapOf<String, String>()
        plan.payloadHashes.forEach { (name, hash) ->
            val document = read(child(payload, name))
            require(document.sha256 == hash) { "Rime assistant staged file changed: $name" }
            bytes += document.bytes
            require(bytes <= MAX_TOTAL_BYTES)
            validateYamlDocument(document.content)
            changes[name] = document.content
            child(user, name) // Reject links and directory conflicts before stopping the engine.
            require(!File(user, name).exists() || File(user, name).isFile)
        }
        // The owner checks the resulting inventory and size as well as the staged batch.
        // A forged private plan must not bypass the same limits enforced before preview.
        val current = capture(plan.target)
        require(current.expected == plan.expected.filterValues { it != null })
        validateChanges(current, changes)
        return payload
    }

    fun digest(bytes: ByteArray): String = DigestUtil.sha256Hex(bytes)

    /**
     * 有界 YAML 语法门（Hime 原生：仓内无 SnakeYAML 依赖，S3 不碰
     * build.gradle.kts、不新增依赖，故不用来源的完整解析器）。
     *
     * 拦住部署前就能确定的坏提案：多文档、显式标签、Tab 缩进、
     * 流式嵌套超 40 层、锚点自引用／未定义／展开爆炸、重复键、
     * 非映射根。空文档（新建空文件）放行，与来源一致。
     * 部署（librime 编译）是最终校验；漏网的坏内容由安装器回滚兜底。
     * shortcut: 完整 YAML 语义校验（跨行流式值内的锚点展开、嵌套
     * 映射重键、引号内转义边界）须引 SnakeYAML，当前门是近似检查。
     */
    private fun validateYamlDocument(content: String) {
        val text = content.removePrefix("\uFEFF")
        if (text.isBlank()) return
        val codeLines = text.lines().map { stripYamlComment(it) }
        // Document markers and tab indentation.
        for (raw in text.lines()) {
            val line = raw.removePrefix("\uFEFF")
            require(!line.startsWith("\t") && !line.startsWith(" \t")) { "YAML does not allow tab indentation" }
            val trimmed = line.trim()
            require(trimmed != "---" && !trimmed.startsWith("--- ") && trimmed != "..." && !trimmed.startsWith("... ")) {
                "Multiple YAML documents are not supported"
            }
        }
        // Whole-text scan outside quotes/comments: tags, bracket depth, anchors/aliases.
        val anchors = linkedMapOf<String, Int>() // anchor -> defining line index
        val aliasUses = mutableListOf<Triple<String, Int, Int>>() // name, line, column
        var depth = 0
        val scanner = YamlCodeScanner(blankBlockScalarContent(text))
        var token = scanner.next()
        while (token != null) {
            when (token.kind) {
                YamlTokenKind.BANG -> require(false) { "Explicit YAML tags are not supported" }
                YamlTokenKind.OPEN -> {
                    depth++
                    require(depth <= 40) { "YAML nesting exceeds the editing limit" }
                }
                YamlTokenKind.CLOSE -> {
                    depth--
                    require(depth >= 0) { "Unbalanced YAML brackets" }
                }
                YamlTokenKind.ANCHOR -> {
                    require(token.name !in anchors) { "Duplicate YAML anchor: ${token.name}" }
                    anchors[token.name] = token.line
                }
                YamlTokenKind.ALIAS -> aliasUses += Triple(token.name, token.line, token.column)
                else -> Unit
            }
            token = scanner.next()
        }
        require(depth == 0) { "Unbalanced YAML brackets" }
        require(aliasUses.size <= 50) { "Too many YAML aliases" }
        // Anchor expansion counts aliases over the anchor node's full
        // span (defining line plus following more-indented lines), not
        // just its defining line: a block anchor with alias items below
        // it expands exactly like the same-line flow form.
        val lines = text.lines()
        fun spanEnd(anchorLine: Int): Int {
            val indent = lines.getOrElse(anchorLine) { "" }.indentWidth()
            var end = anchorLine + 1
            while (end < lines.size) {
                val line = lines[end]
                if (line.isNotBlank() && line.indentWidth() <= indent) break
                end++
            }
            return end
        }
        val expansion = mutableMapOf<String, Long>()
        fun expand(name: String, visiting: Set<String>): Long {
            expansion[name]?.let { return it }
            require(name in anchors) { "Undefined YAML anchor: $name" }
            require(name !in visiting) { "YAML anchor cycle: $name" }
            val line = anchors.getValue(name)
            val end = spanEnd(line)
            var total = 1L
            for ((ref, refLine, _) in aliasUses) {
                if (refLine < line || refLine >= end) continue
                total += expand(ref, visiting + name)
                require(total <= 4096) { "YAML anchor expansion exceeds the limit" }
            }
            expansion[name] = total
            return total
        }
        for ((name, line, _) in aliasUses) {
            require(anchors[name] != line) { "YAML anchor cycle: $name" }
            expand(name, emptySet())
        }
        // Duplicate keys per block level, and a mapping root.
        val levels = ArrayDeque<Pair<Int, MutableSet<String>>>()
        var firstMeaningful: String? = null
        for ((index, raw) in text.lines().withIndex()) {
            val line = raw.removePrefix("\uFEFF")
            if (line.isBlank()) continue
            val stripped = line.trimStart(' ')
            if (stripped.startsWith("#")) continue
            if (firstMeaningful == null) firstMeaningful = stripped
            if (stripped == "-" || stripped.startsWith("- ")) {
                while (levels.isNotEmpty() && levels.last().first >= line.indentWidth()) levels.removeLast()
                continue
            }
            val key = yamlMappingKey(codeLines[index]) ?: continue
            val indent = line.indentWidth()
            while (levels.isNotEmpty() && levels.last().first > indent) levels.removeLast()
            if (levels.isEmpty() || levels.last().first < indent) {
                levels.addLast(indent to mutableSetOf(key))
            } else {
                require(levels.last().second.add(key)) { "Duplicate YAML key: $key" }
            }
        }
        val first = firstMeaningful
        require(first != null) { "Empty YAML document" }
        require(!first.startsWith("- ") && first != "-" && !first.startsWith("[")) {
            "YAML document root must be a mapping"
        }
        require(first.startsWith("{") || first.startsWith("?") || yamlMappingKey(stripYamlComment(first)) != null) {
            "YAML document root must be a mapping"
        }
    }

    private fun String.indentWidth(): Int = takeWhile { it == ' ' }.length

    /**
     * Blank out block-scalar content lines (same length, newlines
     * kept) so quotes inside literal text cannot swallow real
     * alias/anchor tokens after the block. Content is the following
     * blank or more-indented lines.
     */
    private fun blankBlockScalarContent(text: String): String {
        val lines = text.split("\n")
        val out = lines.toMutableList()
        var i = 0
        while (i < lines.size) {
            if (!isBlockScalarHeader(lines[i])) {
                i++
                continue
            }
            val indent = lines[i].indentWidth()
            var j = i + 1
            while (j < lines.size &&
                (lines[j].isBlank() || lines[j].indentWidth() > indent)
            ) {
                out[j] = " ".repeat(lines[j].length)
                j++
            }
            i = j
        }
        return out.joinToString("\n")
    }

    private fun isBlockScalarHeader(line: String): Boolean {
        var rest = line.trimEnd().trimEnd('\r').trimEnd()
        val comment = rest.indexOf(" #")
        if (comment >= 0) rest = rest.substring(0, comment).trimEnd()
        if (rest.isEmpty()) return false
        var tail = rest
        if (tail.last().isDigit()) tail = tail.dropLast(1)
        if (tail.isNotEmpty() && (tail.last() == '+' || tail.last() == '-')) {
            tail = tail.dropLast(1)
        }
        if (tail.isEmpty() || (tail.last() != '|' && tail.last() != '>')) return false
        val before = tail.dropLast(1).trimEnd()
        return before.endsWith(":") || before.endsWith("-")
    }


    /** Remove a `#` comment (only when `#` starts a comment: line start or after whitespace, outside quotes). */
    private fun stripYamlComment(line: String): String {
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                inSingle -> if (c == '\'') inSingle = false
                inDouble -> if (c == '\\') i++ else if (c == '"') inDouble = false
                c == '\'' -> inSingle = true
                c == '"' -> inDouble = true
                c == '#' && (i == 0 || line[i - 1].isWhitespace()) -> return line.substring(0, i)
            }
            i++
        }
        return line
    }

    /** Mapping key of a `key:` / `key: value` line in code text; null for flow/sequence/continuation lines. */
    private fun yamlMappingKey(code: String): String? {
        val trimmed = code.trimStart(' ')
        if (trimmed.isEmpty() || trimmed.startsWith("- ") || trimmed == "-" || trimmed.startsWith("{") ||
            trimmed.startsWith("[") || trimmed.startsWith("?") || trimmed.startsWith("#")
        ) return null
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < trimmed.length) {
            val c = trimmed[i]
            when {
                inSingle -> if (c == '\'') inSingle = false
                inDouble -> if (c == '\\') i++ else if (c == '"') inDouble = false
                c == '\'' -> inSingle = true
                c == '"' -> inDouble = true
                c == '{' || c == '[' || c == ',' -> return null
                c == ':' && (i + 1 == trimmed.length || trimmed[i + 1] == ' ') -> {
                    val key = trimmed.substring(0, i).trim().removeSurrounding("\"").removeSurrounding("'")
                    return key.ifEmpty { null }
                }
            }
            i++
        }
        return null
    }

    private enum class YamlTokenKind { BANG, OPEN, CLOSE, ANCHOR, ALIAS, OTHER }
    private data class YamlToken(val kind: YamlTokenKind, val name: String = "", val line: Int = 0, val column: Int = 0)

    /**
     * Minimal YAML code scanner: yields structural tokens outside quotes and
     * comments. `&`/`*` only count at node positions (after `:`, `-`, `[`,
     * `,`, `{`, `?` or line start) so plain scalars such as `2*3` are not
     * mistaken for aliases.
     */
    private class YamlCodeScanner(private val text: String) {
        private var i = 0
        private var line = 0

        fun next(): YamlToken? {
            while (i < text.length) {
                val c = text[i]
                when {
                    c == '\n' -> { line++; i++ }
                    c == '\r' -> { i++ }
                    c == '#' && (i == 0 || text[i - 1].isWhitespace()) -> {
                        while (i < text.length && text[i] != '\n') i++
                    }
                    c == '\'' -> {
                        i++
                        while (i < text.length && text[i] != '\'') i++
                        if (i < text.length) i++
                        return YamlToken(YamlTokenKind.OTHER, line = line)
                    }
                    c == '"' -> {
                        i++
                        while (i < text.length) {
                            if (text[i] == '\\') i += 2
                            else if (text[i] == '"') { i++; break } else i++
                        }
                        return YamlToken(YamlTokenKind.OTHER, line = line)
                    }
                    c == '!' && i + 1 < text.length && text[i + 1] == '!' -> {
                        i += 2
                        return YamlToken(YamlTokenKind.BANG, line = line)
                    }
                    c == '[' || c == '{' -> { i++; return YamlToken(YamlTokenKind.OPEN, line = line) }
                    c == ']' || c == '}' -> { i++; return YamlToken(YamlTokenKind.CLOSE, line = line) }
                    (c == '&' || c == '*') && atNodePosition() -> {
                        val start = i
                        val column = i
                        i++
                        val nameStart = i
                        while (i < text.length && (text[i].isLetterOrDigit() || text[i] in "_-")) i++
                        if (i == nameStart) continue
                        val name = text.substring(nameStart, i)
                        return YamlToken(
                            if (c == '&') YamlTokenKind.ANCHOR else YamlTokenKind.ALIAS,
                            name, line, column - lineStartOffset(start),
                        )
                    }
                    else -> i++
                }
            }
            return null
        }

        private fun lineStartOffset(pos: Int): Int {
            var start = pos
            while (start > 0 && text[start - 1] != '\n') start--
            return start
        }

        private fun atNodePosition(): Boolean {
            var j = i - 1
            while (j >= 0 && (text[j] == ' ' || text[j] == '\t')) j--
            if (j < 0) return true
            val prev = text[j]
            if (prev == '\n') return true
            return prev == ':' || prev == '-' || prev == '[' || prev == ',' || prev == '{' || prev == '?'
        }
    }
}
