// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import com.jobeen.hime.R
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.skin.compat.AppearanceJsonReader
import com.jobeen.hime.skin.compat.AppearanceBackgroundAssets
import com.jobeen.hime.skin.compat.BdsSkinParser
import com.jobeen.hime.skin.compat.ExternalSkinPackConverter
import com.jobeen.hime.skin.compat.CustomLayoutReader
import com.jobeen.hime.skin.compat.ThemeModelBuilder
import com.jobeen.hime.skin.model.SkinIssue
import com.jobeen.hime.skin.model.skinReadIssue
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.sensitiveActionNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import com.jobeen.hime.base.util.AtomicFiles

/**
 * 皮肤导入流程：收文件 → `staging/` → 内容嗅探 → 解析 → 校验 → 安装到
 * `skins/<id>/` → 登记 → 返回快照或 issue 列表。
 *
 * 嗅探口径（按内容，不以扩展名）：
 * - `PK\x03\x04` 开头 → 皮肤包；
 * - `{` 开头 → JSON：含 `skin` 为外观文档，含 `rows` + `input` 为布局文档，
 *   仅含 `rows` 为 Hime 自有布局 JSON；
 * - 其余 → YAML 主题（`preset_keyboards` 可解析为准）。
 * 失败返回 snapshot=null + issue，不落盘半成品（已解包的资产目录一并清掉）。
 * 布局与外观按 id 配对：外观先到暂存样式，布局后到时合并进同一快照。
 */
object SkinImporter {

    data class ImportResult(
        val snapshot: SkinSnapshot?,
        val skinId: String?,
        val issues: List<SkinIssue>,
    )

    private val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,64}")

    /**
     * M-A6（N2 边界）：外观侧保留 id——导入皮肤 id 不得取这些值。
     * 外观覆盖层（C26）只写 `("wallpaper", "wallpaper")`，预设 id 为
     * `preset-*`；编辑器侧（F09b）只写内置主题 id（`amoled` /
     * `light` / `monet` / `native_*` / `scenery_*`）。两路同落盘格式
     * `skins/<id>/overrides/<id>.json`，导入 id 一旦撞保留字，删导入
     * 皮肤可能连带删外观数据。保留校验进 [isValidSkinId]，三处写入口
     * （hint、派生名、BDS 探查 id）同受益；派生名撞保留字时改名
     * （`skin-<名>`），不拒导入。
     */
    private val RESERVED_SKIN_ID_EXACT = setOf("wallpaper", "amoled", "light", "monet")

    fun isReservedSkinId(id: String): Boolean =
        id in RESERVED_SKIN_ID_EXACT ||
            id.startsWith("preset-") ||
            id.startsWith("native_") ||
            id.startsWith("scenery_")

    fun isValidSkinId(id: String): Boolean = ID_PATTERN.matches(id) && !isReservedSkinId(id)

    /**
     * 皮肤导入单文件上限 64 MiB：超限在入口即拒，不解析、不落盘。
     * F-16：与 BDS 解析层整文件上限对齐（BdsArchive.MAX_FILE_BYTES
     * = 64 MiB）；其余格式解析上限更低（外观/布局 JSON ≤ 2 MB），
     * 故 64–256 MiB 的包在任何格式下都不可能合法，不再走到解析层。
     * 注：import() 入参已是整包字节，限流省的是解析成本而非读盘内存。
     */
    const val MAX_SKIN_IMPORT_BYTES: Int = 64 * 1024 * 1024

    fun import(
        root: File,
        bytes: ByteArray,
        fileName: String,
        hintId: String? = null,
    ): ImportResult {
        SkinSnapshotFactory.configure(root)
        if (bytes.isEmpty()) {
            return ImportResult(null, null, listOf(skinReadIssue("empty_file", "", fileName, template = R.string.skin_issue_empty_file)))
        }
        if (bytes.size > MAX_SKIN_IMPORT_BYTES) {
            return ImportResult(
                null, null,
                listOf(skinReadIssue("file_too_large", "", fileName, template = R.string.skin_issue_file_too_large)),
            )
        }
        val hash = DigestUtil.sha256Hex(bytes)
        val kind = sniffKind(bytes)
            ?: return ImportResult(
                null, null,
                listOf(skinReadIssue("unknown_format", "", fileName, template = R.string.skin_issue_unknown_format, args = listOf(fileName))),
            )
        return when (kind) {
            SkinSource.BDS -> importBds(root, bytes, hash, hintId)
            SkinSource.CSKIN -> importCskin(root, bytes, hash, hintId)
            SkinSource.YAML_THEME -> importYaml(root, bytes, hash, hintId)
            SkinSource.APPEARANCE_JSON -> importJson(
                root, bytes, hash, hintId, isAppearance = true,
                forceRgbaAppearance = fileName.endsWith(".song" + "yanskin.json", ignoreCase = true) ||
                    fileName.endsWith(".song" + "yan.json", ignoreCase = true),
            )
            SkinSource.LAYOUT_JSON -> importJson(root, bytes, hash, hintId, isAppearance = false)
        }
    }

    /** 内容嗅探：BDS magic / JSON（外观/布局/自有）/ YAML 主题。 */
    fun sniffKind(bytes: ByteArray): SkinSource? {
        // F-17：空 ZIP（PK\x05\x06，EOCD）与分卷标记（PK\x07\x08）
        // 同样是 ZIP 签名——走 BDS 分支报 invalid_archive，不再报
        // “未知格式”（文案级：空包是坏包，不是未知格式）。
        if (bytes.size >= 4) {
            val head = bytes.sliceArray(0..3)
            if (head.contentEquals(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) ||
                head.contentEquals(byteArrayOf(0x50, 0x4B, 0x05, 0x06)) ||
                head.contentEquals(byteArrayOf(0x50, 0x4B, 0x07, 0x08))
            ) {
                // ZIP 先查 CSKIN 结构（config.yaml + 同根 light//dark/
                // 布局 YAML，可带单层目录前缀），命中 CSKIN，否则 BDS。
                val names = SkinSnapshotFactory.cskinEntryNames(bytes)
                return if (names != null && SkinSnapshotFactory.isCskinStructure(names)) {
                    SkinSource.CSKIN
                } else {
                    SkinSource.BDS
                }
            }
        }
        val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull() ?: return null
        val trimmed = text.trimStart()
        if (trimmed.startsWith("{")) {
            return when (AppearanceJsonReader.sniff(text)) {
                AppearanceJsonReader.Sniffed.APPEARANCE -> SkinSource.APPEARANCE_JSON
                AppearanceJsonReader.Sniffed.LAYOUT -> SkinSource.APPEARANCE_JSON
                // 裸皮肤文档（仅 variants + id）：纯样式，按外观文档走，待同 id 布局配对。
                AppearanceJsonReader.Sniffed.SKIN -> SkinSource.APPEARANCE_JSON
                AppearanceJsonReader.Sniffed.OTHER -> {
                    val tree = runCatching {
                        Json.parseToJsonElement(text) as? JsonObject
                    }.getOrNull()
                    if (tree != null && CustomLayoutReader.parse(tree, "sniff") != null) {
                        SkinSource.LAYOUT_JSON
                    } else {
                        null
                    }
                }
            }
        }
        return if (ThemeModelBuilder.parseTheme(text, "sniff") != null) SkinSource.YAML_THEME else null
    }

    private fun resolveSkinId(
        root: File,
        hintId: String?,
        parsedName: String,
        hash: String,
    ): String {
        val hint = hintId?.trim()?.takeIf { isValidSkinId(it) }
        if (hint != null) return hint
        // Catalog ids are deliberately ASCII-only (the same contract enforced
        // by SkinCatalog.ID_PATTERN).  `Char.isLetterOrDigit()` also accepts
        // CJK names, which produced an id that passed this derivation step but
        // then threw from SkinCatalog.skinDir before the normal install-failed
        // result could be returned.  Keep readable ASCII names and fall back
        // to the content hash for names written in other scripts.
        val sanitized = parsedName.filter {
            it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_'
        }
            .take(32).trim('-', '_')
        // M-A6：皮肤名派生出的 id 撞保留字时改名，不落盘到外观命名空间。
        val base0 = sanitized.ifEmpty { "skin-${hash.take(8)}" }
        val base = if (isReservedSkinId(base0)) "skin-$base0" else base0
        val existing = SkinCatalog.get(root, base)
        if (existing == null) return base
        if (existing.hash == hash) return base
        return "${base.take(24)}-${hash.take(8)}"
    }

    private fun upsertEntry(
        root: File,
        skinId: String,
        name: String,
        kind: SkinSource,
        hash: String,
        layoutSource: String?,
        layoutKind: SkinSource?,
        styleSource: String?,
        styleKind: SkinSource?,
        styleFormat: String? = null,
        sourceYamlPath: String? = null,
    ): Boolean {
        val existing = SkinCatalog.get(root, skinId)
        val generation = existing?.let { if (it.hash != hash) it.generation + 1 else it.generation } ?: 1
        val entry = SkinCatalog.Entry(
            id = skinId,
            name = name,
            source = kind.name,
            hash = hash,
            // 内容哈希变化即取消激活：新键动作不得借旧激活直接生效，
            // 须用户重新选择该皮肤（导入报告同时披露敏感动作）。
            activated = existing?.activated == true && existing.hash == hash,
            hasLayout = (existing?.hasLayout ?: false) || layoutSource != null,
            layoutSource = layoutSource ?: existing?.layoutSource,
            layoutKind = layoutKind?.name ?: existing?.layoutKind,
            styleSource = styleSource ?: existing?.styleSource,
            styleKind = styleKind?.name ?: existing?.styleKind,
            styleFormat = if (styleSource != null) styleFormat else existing?.styleFormat,
            sourceYamlPath = sourceYamlPath ?: existing?.sourceYamlPath,
            generation = generation,
        )
        val saved = SkinCatalog.upsert(root, entry)
        SkinSnapshotFactory.invalidate(skinId)
        return saved
    }

    private fun importBds(root: File, bytes: ByteArray, hash: String, hintId: String?): ImportResult {
        val stagingDir = SkinCatalog.stagingDir(root).apply { mkdirs() }
        val stagingFile = File(stagingDir, "import-${hash.take(8)}.bds")
        runCatching { stagingFile.writeBytes(bytes) }.getOrNull()
            ?: return ImportResult(null, null, listOf(skinReadIssue("staging_failed", "", hintId ?: "skin", template = R.string.skin_issue_staging_failed)))
        // 探查解析只写 staging 探查目录，绝不写 skins/<probeId>：
        // hint 指向已装皮肤时，坏包解析失败不得删/改已装皮肤的
        // 文件与资产（登记表仍指向它）。成功后才把资产装入目标。
        val probeId = hintId?.trim()?.takeIf { isValidSkinId(it) } ?: "skin-${hash.take(8)}"
        val probeDir = File(stagingDir, "probe-${hash.take(8)}")
        runCatching { probeDir.deleteRecursively() }
        val probeAssets = File(probeDir, SkinCatalog.ASSETS_DIR)
        val parsed = BdsSkinParser.parse(stagingFile, probeId, probeAssets, hash)
        val snapshot = parsed.snapshot
        if (snapshot == null) {
            runCatching { stagingFile.delete() }
            runCatching { probeDir.deleteRecursively() }
            return ImportResult(null, null, parsed.issues)
        }
        val skinId = resolveSkinId(root, hintId, snapshot.name, hash)
        if (!installProbeAssets(root, skinId, probeAssets)) {
            // 资产装入失败即整包失败（不静默吞掉）：只清 staging
            // 探查目录，不上登记，报 rename_failed（原因可见）；
            // 预置的未登记目标目录与已装皮肤文件均不动。
            runCatching { probeDir.deleteRecursively() }
            runCatching { stagingFile.delete() }
            return ImportResult(
                null, null,
                listOf(skinReadIssue("rename_failed", "", skinId, template = R.string.skin_issue_rename_failed)),
            )
        }
        runCatching { probeDir.deleteRecursively() }
        if (!installSourceFile(root, skinId, "skin.bds", bytes)) {
            runCatching { stagingFile.delete() }
            return installFailed(skinId)
        }
        runCatching { stagingFile.delete() }
        if (!upsertEntry(root, skinId, snapshot.name, SkinSource.BDS, hash, "skin.bds", SkinSource.BDS, null, null)) {
            return installFailed(skinId)
        }
        return withSensitiveDisclosure(ImportResult(SkinSnapshotFactory.peek(skinId), skinId, parsed.issues))
    }


    /**
     * CSKIN 导入（仿 importBds staging/probe）：先在 staging 探查
     * 转换 + 路由懒加载，全部通过才装入 skins/<id>/skin.cskin 并
     * 登记；任一步失败只清 staging，不动已生效皮肤的文件与登记。
     * 装入后快照重建失败则恢复旧源文件与旧登记。
     */
    private fun importCskin(root: File, bytes: ByteArray, hash: String, hintId: String?): ImportResult {
        val stagingDir = SkinCatalog.stagingDir(root).apply { mkdirs() }
        val stagingFile = File(stagingDir, "import-${hash.take(8)}.cskin")
        runCatching { stagingFile.writeBytes(bytes) }.getOrNull()
            ?: return ImportResult(null, null, listOf(skinReadIssue("staging_failed", "", hintId ?: "skin", template = R.string.skin_issue_staging_failed)))
        fun fail(issues: List<SkinIssue>): ImportResult {
            runCatching { stagingFile.delete() }
            // CSKIN 路径失败直接报错并记原因，严禁回落旧转换器
            // 生成 user:bundle 冒充成功（Lee 2026-12-21 硬令）。
            DiagLog.w(
                "CskinRoute", "import",
                mapOf(
                    "source" to "CSKIN",
                    "result" to "failed",
                    "reason" to issues.joinToString(",") { it.code },
                ),
            )
            return ImportResult(null, null, issues)
        }
        // probe：转换与主路由页都须成立（与 Factory 重建同口径）。
        val converted = runCatching { ExternalSkinPackConverter.convert(bytes) }.getOrNull()
            ?: return fail(listOf(skinReadIssue("invalid_archive", "", hintId ?: "skin", template = R.string.skin_issue_unknown_format, args = listOf(hintId ?: "skin"))))
        val probePage = SkinSnapshotFactory.loadCskinDocument(bytes)
            ?: return fail(listOf(skinReadIssue("invalid_archive", "", hintId ?: "skin", template = R.string.skin_issue_unknown_format, args = listOf(hintId ?: "skin"))))
        // 原始 YAML 路径：包内根前缀 + 实际命中的主布局页。
        val entryNames = SkinSnapshotFactory.cskinEntryNames(bytes).orEmpty()
        val packRoot = SkinSnapshotFactory.cskinConfigRoot(entryNames).orEmpty()
        val sourceYamlPath = packRoot +
            (if (probePage.dark) "dark/" else "light/") + probePage.stem + ".yaml"
        val skinId = resolveSkinId(root, hintId, converted.name, hash)
        val previousEntry = SkinCatalog.get(root, skinId)
        val sourceFile = File(SkinCatalog.skinDir(root, skinId), "skin.cskin")
        val previousSource = runCatching {
            if (sourceFile.isFile) sourceFile.readBytes() else null
        }.getOrNull()
        fun restorePrevious() {
            runCatching {
                if (previousSource != null) AtomicFiles.write(sourceFile, previousSource)
                else sourceFile.delete()
            }
            if (previousEntry != null) SkinCatalog.upsert(root, previousEntry)
            SkinSnapshotFactory.invalidate(skinId)
        }
        if (!installSourceFile(root, skinId, "skin.cskin", bytes)) {
            runCatching { stagingFile.delete() }
            return installFailed(skinId)
        }
        runCatching { stagingFile.delete() }
        if (!upsertEntry(root, skinId, converted.name, SkinSource.CSKIN, hash, "skin.cskin", SkinSource.CSKIN, null, null, sourceYamlPath = sourceYamlPath)) {
            restorePrevious()
            return installFailed(skinId)
        }
        val snapshot = SkinSnapshotFactory.peek(skinId)
        if (snapshot == null) {
            restorePrevious()
            DiagLog.w(
                "CskinRoute", "import",
                mapOf(
                    "source" to "CSKIN",
                    "result" to "failed",
                    "reason" to "snapshot_rebuild_failed",
                    "skinId" to skinId,
                ),
            )
            return installFailed(skinId)
        }
        DiagLog.i(
            "CskinRoute", "import",
            mapOf(
                "source" to "CSKIN",
                "result" to "ok",
                "skinId" to skinId,
                "yaml" to sourceYamlPath,
            ),
        )
        val issues = converted.issues.map { skinReadIssue("cskin_convert_issue", it, skinId) } +
            skinReadIssue(
                "cskin_convert_issue",
                "page=${probePage.stem} rows=${converted.rowCount} keys=${converted.keyCount}",
                skinId,
            )
        return withSensitiveDisclosure(ImportResult(snapshot, skinId, issues))
    }

    /**
     * 把探查资产装入 skins/<skinId>/assets：
     * - 目标未登记且目录非空（预置/孤儿目录）：拒绝，不覆盖不删除；
     * - 目标已登记（同 id 更新）：只换 assets，旧资产先挪 staging
     *   备份，新资产就位后删备份，失败恢复旧资产；其余文件
     *   （覆盖层等）不动；
     * - 目标不存在/空目录：建目录后移入。
     * 探查无资产时按空资产集装入（更新包无图则旧图不残留）。
     */
    private fun installProbeAssets(root: File, skinId: String, probeAssets: File): Boolean {
        val targetDir = SkinCatalog.skinDir(root, skinId)
        val registered = SkinCatalog.get(root, skinId) != null
        if (!registered && targetDir.isDirectory &&
            (targetDir.listFiles()?.isNotEmpty() == true)
        ) {
            return false
        }
        val targetAssets = SkinCatalog.assetDir(root, skinId)
        val stagingDir = SkinCatalog.stagingDir(root).apply { mkdirs() }
        val backup = File(stagingDir, "assets-backup-$skinId")
        runCatching { backup.deleteRecursively() }
        val hadOldAssets = targetAssets.isDirectory
        if (hadOldAssets && !moveDir(targetAssets, backup)) return false
        val staged = if (probeAssets.isDirectory) probeAssets else File(probeAssets.path).apply { mkdirs() }
        targetDir.mkdirs()
        if (!moveDir(staged, targetAssets)) {
            if (hadOldAssets) moveDir(backup, targetAssets)
            return false
        }
        runCatching { backup.deleteRecursively() }
        return true
    }

    /** 目录移动：同盘 rename，失败退拷贝后删源（跨文件系统兜底）。 */
    private fun moveDir(from: File, to: File): Boolean {
        if (from.renameTo(to)) return true
        return runCatching {
            from.copyRecursively(to, overwrite = false)
            from.deleteRecursively()
            true
        }.getOrDefault(false)
    }

    /** 写盘失败口径（M-I1）：不上登记、不返 skinId，只报 install_failed issue。 */
    private fun installFailed(skinId: String): ImportResult =
        ImportResult(
            null, null,
            listOf(skinReadIssue("install_failed", "", skinId, template = R.string.skin_issue_install_failed)),
        )

    private fun importYaml(root: File, bytes: ByteArray, hash: String, hintId: String?): ImportResult {
        val text = bytes.toString(Charsets.UTF_8)
        // FMT-m6：失败时把 parseTheme 已积累的 issues 一并带回（此前丢弃），
        // 调用方得以向用户说明“无键盘”之前已发现的问题。
        val flushedIssues = mutableListOf<SkinIssue>()
        val parsed = ThemeModelBuilder.parseTheme(text, "skin", flushedIssues)
            ?: return ImportResult(
                null, null,
                listOf(skinReadIssue("yaml_parse_failed", "", hintId ?: "yaml", template = R.string.skin_issue_yaml_parse_failed)) + flushedIssues,
            )
        val skinId = resolveSkinId(root, hintId, parsed.name, hash)
        if (!installSourceFile(root, skinId, "theme.yaml", bytes)) return installFailed(skinId)
        if (!upsertEntry(root, skinId, parsed.name, SkinSource.YAML_THEME, hash, "theme.yaml", SkinSource.YAML_THEME, null, null)) {
            return installFailed(skinId)
        }
        return withSensitiveDisclosure(ImportResult(SkinSnapshotFactory.peek(skinId), skinId, parsed.issues))
    }

    private fun importJson(
        root: File,
        bytes: ByteArray,
        hash: String,
        hintId: String?,
        isAppearance: Boolean,
        forceRgbaAppearance: Boolean = false,
    ): ImportResult {
        val text = bytes.toString(Charsets.UTF_8)
        if (isAppearance) {
            val decoded = if (forceRgbaAppearance) {
                AppearanceJsonReader.decodeRgbaAppearance(text, hintId)
            } else {
                AppearanceJsonReader.decode(text, hintId)
            }
                ?: return ImportResult(null, null, listOf(skinReadIssue("json_decode_failed", "", hintId ?: "json", template = R.string.skin_issue_json_decode_failed)))
            val skinId = resolveSkinId(root, hintId, decoded.name, hash)
            if (decoded.layout != null) {
                // 纯布局文档存 layout.json；外观文档存 appearance.json，分文件，
                // 先到的外观样式才不会被后到的布局覆盖（配对靠登记表，不靠同名）。
                if (!installSourceFile(root, skinId, "layout.json", bytes)) return installFailed(skinId)
                if (!upsertEntry(
                        root, skinId, decoded.name, SkinSource.APPEARANCE_JSON, hash,
                        "layout.json", SkinSource.APPEARANCE_JSON, null, null,
                    )
                ) {
                    return installFailed(skinId)
                }
                return withSensitiveDisclosure(ImportResult(SkinSnapshotFactory.peek(skinId), skinId, decoded.issues))
            }
            val sourceFile = File(SkinCatalog.skinDir(root, skinId), "appearance.json")
            val previousSource = runCatching {
                if (sourceFile.isFile) sourceFile.readBytes() else null
            }.getOrElse { return installFailed(skinId) }
            val installed = AppearanceBackgroundAssets.install(root, skinId, decoded) {
                if (!installSourceFile(root, skinId, "appearance.json", bytes)) return@install false
                val registered = upsertEntry(
                    root, skinId, decoded.name, SkinSource.APPEARANCE_JSON, hash,
                    null, null, "appearance.json", SkinSource.APPEARANCE_JSON,
                    styleFormat = decoded.sourceFormat,
                )
                if (!registered) runCatching {
                    if (previousSource != null) AtomicFiles.write(sourceFile, previousSource)
                    else sourceFile.delete()
                }
                registered
            }
            if (!installed) return installFailed(skinId)
            val issues = decoded.issues + skinReadIssue(
                "style_stored_pending_layout",
                "",
                skinId,
                template = R.string.skin_issue_style_stored_pending_layout,
            )
            return withSensitiveDisclosure(ImportResult(SkinSnapshotFactory.peek(skinId), skinId, issues))
        }
        val tree = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        // FMT-m36：CustomLayoutReader 的解码 issue 透传给导入结果（此前丢弃）。
        val decodeIssues = mutableListOf<com.jobeen.hime.skin.compat.LayoutModelJson.LayoutDecodeIssue>()
        val compat = tree?.let { CustomLayoutReader.parse(it, "skin", decodeIssues) }
            ?: return ImportResult(null, null, listOf(skinReadIssue("json_decode_failed", "", hintId ?: "json", template = R.string.skin_issue_layout_json_decode_failed)))
        val skinId = resolveSkinId(root, hintId, compat.name, hash)
        if (!installSourceFile(root, skinId, "layout.json", bytes)) return installFailed(skinId)
        if (!upsertEntry(
                root, skinId, compat.name, SkinSource.LAYOUT_JSON, hash,
                "layout.json", SkinSource.LAYOUT_JSON, null, null,
            )
        ) {
            return installFailed(skinId)
        }
        val issues = decodeIssues.map {
            skinReadIssue("layout_decode_issue", "", skinId, template = it.template, args = it.args)
        }
        return withSensitiveDisclosure(ImportResult(SkinSnapshotFactory.peek(skinId), skinId, issues))
    }

    /**
     * 敏感动作披露：快照布局中绑定的语音/剪贴板/同步/打开链接/
     * 直送按键等动作逐名列入导入报告，用户激活前可见。
     */
    private fun withSensitiveDisclosure(result: ImportResult): ImportResult {
        val snapshot = result.snapshot ?: return result
        val keys = snapshot.layout.rows.flatten() +
            (snapshot.layout.auxBar?.keys ?: emptyList())
        val names = keys.flatMap { key ->
            listOf(
                key.tap, key.swipeUp, key.swipeDown, key.swipeLeft, key.swipeRight,
                key.preeditTap, key.preeditSwipeUp, key.preeditSwipeDown,
                key.preeditSwipeLeft, key.preeditSwipeRight, key.uppercasedTap,
                key.repeat,
            ).flatMap { sensitiveActionNames(it) } +
                (key.longPress ?: emptyList()).flatMap { sensitiveActionNames(it) }
        }.distinct()
        if (names.isEmpty()) return result
        return result.copy(
            issues = result.issues + skinReadIssue(
                "sensitive_actions_present",
                names.joinToString(","),
                result.skinId ?: snapshot.skinId,
                args = listOf(names.joinToString(",")),
            ),
        )
    }

    private fun installSourceFile(root: File, skinId: String, fileName: String, bytes: ByteArray): Boolean {
        return runCatching {
            val dir = SkinCatalog.skinDir(root, skinId).apply { mkdirs() }
            AtomicFiles.write(File(dir, fileName), bytes)
            true
        }.getOrDefault(false)
    }
}
