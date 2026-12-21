// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.log

import android.content.Context
import android.os.Build
import com.jobeen.hime.base.CrashTrap
import com.jobeen.hime.base.truncateCrashText
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.diag.DiagPrefs
import com.jobeen.hime.skin.image.SceneryBackgrounds
import com.jobeen.hime.skin.image.UserBackgroundStore
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import java.io.File

/**
 * 两路诊断导出的公共内容 builder（审计 §7）：
 * 关于页（DiagExport）与日志页（DiagExporter）共用同一份
 * diagnostic.txt 全文与崩溃分组摘要，只实现一次。
 *
 * 全部函数均为纯函数（除 [collectSnapshot] / [buildFullDiagnosticText]
 * 两处 Context 采集外，可 JVM 单测）；只记元数据——id、尺寸、
 * 计数、结果码、异常堆栈，绝不记用户输入、候选词、剪贴板、
 * 词库、凭据、带 token 的 URL（开工单 §3 隐私红线）。
 */
object DiagPackage {

    /** 最后已知方案 id（工人 B 写，导出只读；键盘从未运行过时无值）。 */
    const val KEY_LAST_SCHEMA_ID = "diag_last_schema_id"

    /** 最后已知键盘名（工人 B 写，导出只读）。 */
    const val KEY_LAST_KEYBOARD_NAME = "diag_last_keyboard_name"

    /** 最后已知键盘类型（工人 B 写，导出只读）。 */
    const val KEY_LAST_KEYBOARD_TYPE = "diag_last_keyboard_type"

    /** 崩溃节附当前版本近 N 次（与 CrashBreaker 轮转份数对齐）。 */
    const val CRASH_SECTION_LIMIT = 3

    /** 状态快照：全部从 prefs/context 直读，不碰引擎、不读用户数据。 */
    data class Snapshot(
        val themeId: String,
        val lightThemeId: String,
        val darkThemeId: String,
        val resolvedThemeId: String?,
        val colorMode: String,
        val activePackFamily: String?,
        val backgroundImageAsset: String?,
        val sceneryId: String?,
        val userBackgroundOverride: String?,
        val diagnosticMode: Boolean,
        val lastSchemaId: String?,
        val lastKeyboardName: String?,
        val lastKeyboardType: String?,
        /** 图标主题活动名（用户所选）；无选择为 null。 */
        val iconThemeActiveName: String? = null,
        /** 图标主题包 id（用户所选记录）。 */
        val iconThemePackId: String? = null,
        /** 绑定覆盖图标 id/name；无绑定为 null。 */
        val iconThemeBoundId: String? = null,
        val iconThemeBoundName: String? = null,
        /** 生效图标主题名与图标数（绑定优先于用户所选）。 */
        val iconThemeEffectiveName: String? = null,
        val iconThemeIconCount: Int? = null,
        /** 生效套禁用分类。 */
        val iconThemeDisabledCategories: Set<String> = emptySet(),
        /** 图标主题代次（刷新推送计数）。 */
        val iconThemeRevision: Int? = null,
        /** 落盘副本清单：名/槽数/哈希前缀，逐行。 */
        val storedIconThemes: List<String> = emptyList(),
        /** 外观层激活 id；未激活为 null。 */
        val appearanceActiveId: String? = null,
        /** 导入皮肤快照是否激活（皮肤 id）；未激活为 null。 */
        val importedSnapshotSkinId: String? = null,
        /** 背景工作室设置摘要（视频/轮播/镜像/模糊/亮度）。 */
        val backgroundStudioSummary: String? = null,
        /** 手动图标选择标志。 */
        val iconManualSelection: Boolean? = null,
    )

    /**
     * 采集状态快照（IO 线程调）：主题 id 三槽 + 颜色模式 +
     * 生效包家族 + 解析后主题 id/背景图资产 + 风景 id（派生）+
     * 用户背景覆盖 + 诊断模式开关 + 最后已知方案/键盘。
     * 解析失败（主题不可解析等）时对应字段回落 null/未知，不抛异常。
     */
    fun collectSnapshot(context: Context): Snapshot {
        val appContext = context.applicationContext
        val themeId = KeyboardManager.Keyboard.getThemeId(appContext)
        val resolvedThemeId =
            runCatching { KeyboardColors.themeFor(appContext).id }.getOrNull()
        val backgroundImageAsset =
            runCatching { KeyboardColors.resolve(appContext).backgroundImageAsset }.getOrNull()
        val prefs = appContext.getSharedPreferences(
            KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE,
        )
        return Snapshot(
            themeId = themeId,
            lightThemeId = KeyboardManager.Keyboard.getLightThemeId(appContext),
            darkThemeId = KeyboardManager.Keyboard.getDarkThemeId(appContext),
            resolvedThemeId = resolvedThemeId,
            colorMode = SkinLibraryPrefs.getColorMode(appContext).stored,
            activePackFamily = SkinLibraryPrefs.getActivePackFamily(appContext),
            backgroundImageAsset = backgroundImageAsset,
            sceneryId = deriveSceneryId(resolvedThemeId ?: themeId, backgroundImageAsset),
            userBackgroundOverride =
                runCatching { UserBackgroundStore.getOverrideAssetId(appContext) }.getOrNull(),
            diagnosticMode = DiagPrefs.isDiagnosticMode(appContext),
            lastSchemaId = prefs.getString(KEY_LAST_SCHEMA_ID, null),
            lastKeyboardName = prefs.getString(KEY_LAST_KEYBOARD_NAME, null),
            lastKeyboardType = prefs.getString(KEY_LAST_KEYBOARD_TYPE, null),
            iconThemeActiveName = runCatching {
                com.jobeen.hime.skin.icon.IconThemeStore.getActiveName(appContext)
            }.getOrNull(),
            iconThemePackId = runCatching {
                SkinLibraryPrefs.getActiveIconTheme(appContext)
            }.getOrNull(),
            iconThemeBoundId = runCatching {
                com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
                    .iconThemeId(appContext)
            }.getOrNull(),
            iconThemeBoundName = runCatching {
                com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
                    .iconThemeName(appContext)
            }.getOrNull(),
            iconThemeEffectiveName = runCatching {
                com.jobeen.hime.skin.icon.IconThemeManager
                    .activeTheme(appContext).name
            }.getOrNull(),
            iconThemeIconCount = runCatching {
                com.jobeen.hime.skin.icon.IconThemeManager
                    .activeTheme(appContext).icons.size
            }.getOrNull(),
            iconThemeDisabledCategories = runCatching {
                com.jobeen.hime.skin.icon.IconThemeManager
                    .activeTheme(appContext).disabledCategories
            }.getOrDefault(emptySet()),
            iconThemeRevision = runCatching {
                SkinLibraryPrefs.getIconThemeRevision(appContext)
            }.getOrNull(),
            storedIconThemes = runCatching {
                com.jobeen.hime.skin.icon.IconThemeStore.list(appContext)
                    .map { theme ->
                        val hash = com.jobeen.hime.skin.icon.IconThemeStore
                            .canonicalHash(theme).take(8)
                        "${theme.name} 槽=${theme.icons.size} 哈希=$hash"
                    }
            }.getOrDefault(emptyList()),
            appearanceActiveId = runCatching {
                com.jobeen.hime.skin.appearance.AppearanceStore.getActiveId(appContext)
            }.getOrNull(),
            importedSnapshotSkinId = runCatching {
                com.jobeen.hime.skin.store.SkinSnapshotFactory.peekActive()?.skinId
            }.getOrNull(),
            backgroundStudioSummary = runCatching {
                val st = com.jobeen.hime.skin.image.BackgroundStudioStore.read(appContext)
                "video=${st.videoAsset ?: "无"} slides=${st.slides.size} " +
                    "mirror=${st.mirrorEnabled} blur=${st.blurRadiusDp ?: "未设"} " +
                    "brightness=${st.brightness ?: "未设"}"
            }.getOrNull(),
            iconManualSelection = runCatching {
                com.jobeen.hime.skin.icon.IconThemeStore.hasManualSelection(appContext)
            }.getOrNull(),
        )
    }

    /**
     * 风景 id 派生：主题 id 含 `scenery_` 前缀取后缀；
     * 否则背景图资产 id 在登记表内取对应 id；都不是则 null。
     */
    fun deriveSceneryId(themeId: String?, backgroundImageAsset: String?): String? {
        if (themeId != null && themeId.startsWith("scenery_")) {
            return themeId.removePrefix("scenery_")
        }
        if (backgroundImageAsset != null) {
            return SceneryBackgrounds.ALL
                .firstOrNull { it.assetId == backgroundImageAsset }?.id
        }
        return null
    }

    /** 状态快照节：逐行 id/名/结果码，首行标注“导出时刻 prefs 值”。 */
    fun formatSnapshotSection(s: Snapshot): String = buildString {
        appendLine("=== 状态快照 ===")
        appendLine("（导出时刻 prefs 值）")
        appendLine("主题 id：${s.themeId}")
        appendLine("浅色主题 id：${s.lightThemeId}")
        appendLine("深色主题 id：${s.darkThemeId}")
        appendLine("解析后主题 id：${s.resolvedThemeId ?: "未知"}")
        appendLine("颜色模式：${s.colorMode}")
        appendLine("生效包家族：${s.activePackFamily ?: "未选包"}")
        appendLine("解析后背景图资产：${s.backgroundImageAsset ?: "无"}")
        appendLine("风景主题：${s.sceneryId ?: "无"}")
        appendLine("用户背景覆盖：${s.userBackgroundOverride ?: "无"}")
        appendLine("诊断模式：${if (s.diagnosticMode) "开启" else "关闭"}")
        appendLine("最后已知方案：${s.lastSchemaId ?: "未知"}")
        appendLine("最后已知键盘：${s.lastKeyboardName ?: "未知"}")
        appendLine("最后已知键盘类型：${s.lastKeyboardType ?: "未知"}")
        appendLine("图标主题活动名：${s.iconThemeActiveName ?: "无"}")
        appendLine("图标主题包 id：${s.iconThemePackId ?: "无"}")
        appendLine(
            "图标主题绑定覆盖：" +
                if (s.iconThemeBoundId == null) "无"
                else "${s.iconThemeBoundId}/${s.iconThemeBoundName ?: "?"}",
        )
        appendLine(
            "图标主题生效套：${s.iconThemeEffectiveName ?: "未知"}" +
                "（图标 ${s.iconThemeIconCount ?: "?"} 个）",
        )
        appendLine(
            "图标主题禁用分类：" +
                s.iconThemeDisabledCategories.ifEmpty { setOf("无") }
                    .joinToString(","),
        )
        appendLine("图标主题代次：${s.iconThemeRevision ?: "未知"}")
        appendLine(
            "图标主题落盘副本：" +
                if (s.storedIconThemes.isEmpty()) "无"
                else s.storedIconThemes.joinToString("；"),
        )
        appendLine("外观层激活：${s.appearanceActiveId ?: "无"}")
        appendLine("导入皮肤快照激活：${s.importedSnapshotSkinId ?: "无"}")
        appendLine("背景工作室设置：${s.backgroundStudioSummary ?: "未知"}")
        appendLine(
            "手动图标选择：" + when (s.iconManualSelection) {
                true -> "是"; false -> "否"; null -> "未知"
            },
        )
    }

    /**
     * 崩溃节（当前版本过滤）：只附当前版本崩溃（时间倒序近 N 次）
     * 与版本未知记录（单独列）；无当前版本崩溃时明写最近崩溃的
     * 版本与时间；无任何崩溃时明写“无崩溃记录”。正文复用
     * CrashTrap 的 MAX_CHARS 截断上限。
     */
    fun formatCrashSection(
        selection: CrashTrap.CrashSelection,
        currentVersionName: String,
        formatTime: (Long) -> String,
    ): String = buildString {
        appendLine("=== 崩溃 ===")
        if (selection.current.isEmpty() &&
            selection.unknownVersion.isEmpty() &&
            selection.latestOther == null
        ) {
            appendLine("无崩溃记录")
            return@buildString
        }
        if (selection.current.isNotEmpty()) {
            appendLine("当前版本 $currentVersionName 崩溃（${selection.current.size}）：")
            selection.current.forEach { rec ->
                appendLine("- ${formatTime(rec.occurredAtMs)} ${rec.fileName}")
                appendLine(truncateCrashText(rec.text))
            }
        } else {
            val latest = selection.latestOther
            val (version, time) = if (latest != null) {
                (latest.versionName ?: "版本未知") to latest.occurredAtMs
            } else {
                // 只有版本未知记录：取其最新一条的时间
                "版本未知" to selection.unknownVersion.first().occurredAtMs
            }
            appendLine("当前版本无崩溃（最近崩溃为 $version，${formatTime(time)}）")
        }
        if (selection.unknownVersion.isNotEmpty()) {
            appendLine("版本未知崩溃（${selection.unknownVersion.size}）：")
            selection.unknownVersion.forEach { rec ->
                appendLine("- ${formatTime(rec.occurredAtMs)} ${rec.fileName}")
                appendLine(truncateCrashText(rec.text))
            }
        }
    }

    /**
     * 崩溃版本分组摘要（crash/index.txt 用）：全部记录按版本分组，
     * 当前版本、其他版本（各版本一组，按最新时间倒序）、版本未知。
     * currentVersionName 为 null 时不设当前组，全按其他/未知分组。
     */
    fun formatCrashIndex(
        records: List<CrashTrap.CrashRecord>,
        currentVersionName: String?,
        formatTime: (Long) -> String,
    ): String = buildString {
        appendLine("=== 崩溃版本分组 ===")
        if (records.isEmpty()) {
            appendLine("无崩溃记录")
            return@buildString
        }
        val sorted = records.sortedByDescending { it.occurredAtMs }
        val current = sorted.filter {
            it.versionName != null && it.versionName == currentVersionName
        }
        val unknown = sorted.filter { it.versionName == null }
        val others = sorted
            .filter { it.versionName != null && it.versionName != currentVersionName }
            .groupBy { it.versionName!! }
            .entries.sortedByDescending { (_, list) -> list.maxOf { it.occurredAtMs } }
        if (currentVersionName != null) {
            appendLine("当前版本 $currentVersionName：${current.size} 次")
            current.forEach { appendLine("- ${formatTime(it.occurredAtMs)} ${it.fileName}") }
        }
        others.forEach { (version, list) ->
            appendLine("其他版本 $version：${list.size} 次")
            list.forEach { appendLine("- ${formatTime(it.occurredAtMs)} ${it.fileName}") }
        }
        if (unknown.isNotEmpty()) {
            appendLine("版本未知：${unknown.size} 次")
            unknown.forEach { appendLine("- ${formatTime(it.occurredAtMs)} ${it.fileName}") }
        }
    }

    /** 一张风景图的核对结果：存在/大小字节数（不解码、不记像素内容）。 */
    data class SceneryAssetStatus(
        val id: String,
        val assetPath: String,
        val exists: Boolean,
        val sizeBytes: Long?,
    )

    /** 资产核对结果：只记存在/大小/哈希前缀，不记内容。 */
    data class AssetCheck(
        val resourceVersionPresent: Boolean,
        val resourceVersionCode: String?,
        val resourceVersionMd5Prefix: String?,
        val resourceVersionMalformed: Boolean,
        val sentinelExists: Boolean,
        val schemaVersion: String?,
        val manifestShaPrefix: String?,
        val scenery: List<SceneryAssetStatus>,
        val sceneryListing: List<String>,
    )

    /**
     * 解析 resource-manifest.json 的 zipSha256（纯字符串查找，
     * 不引 JSON 库；返回完整哈希，调用方取前 8 位展示）。
     */
    fun parseManifestSha256(manifestText: String?): String? {
        if (manifestText == null) return null
        val keyIdx = manifestText.indexOf("\"zipSha256\"")
        if (keyIdx < 0) return null
        val colonIdx = manifestText.indexOf(':', keyIdx + "\"zipSha256\"".length)
        if (colonIdx < 0) return null
        val openQuote = manifestText.indexOf('"', colonIdx + 1)
        if (openQuote < 0) return null
        val closeQuote = manifestText.indexOf('"', openQuote + 1)
        if (closeQuote < 0) return null
        return manifestText.substring(openQuote + 1, closeQuote)
            .takeIf { it.isNotBlank() }
    }

    /**
     * 采集资产核对（IO 线程调）：
     * 外部根 version.txt（AppStartup 口径 `versionCode:md5`）与
     * shared/version.txt（WanxiangUpdateManager 口径，方案版本）
     * 是两个文件，分开读；resource-manifest.json 只读 zipSha256；
     * 风景图逐张试读（只取大小，不解码）+ assets.list 清单。
     * 读失败一律回落“无/缺失”，不抛异常。
     */
    fun collectAssetCheck(
        extRoot: File,
        readManifestText: () -> String?,
        probeScenery: (assetPath: String) -> Long?,
        listScenery: () -> List<String>,
    ): AssetCheck {
        val rawVersion = runCatching {
            val f = File(extRoot, "version.txt")
            if (f.isFile) f.readText().trim().takeIf { it.isNotEmpty() } else null
        }.getOrNull()
        val (versionCode, md5Prefix) = rawVersion?.let { parseResourceVersion(it) }
            ?: (null to null)
        val sentinelExists = File(extRoot, "shared/default.yaml").isFile
        val schemaVersion = runCatching {
            val f = File(extRoot, "shared/version.txt")
            if (f.isFile) {
                f.readText().trim().takeIf { it.isNotEmpty() }?.let { "v$it" }
            } else {
                null
            }
        }.getOrNull()
        val manifestShaPrefix = parseManifestSha256(
            runCatching { readManifestText() }.getOrNull(),
        )?.take(8)
        val scenery = SceneryBackgrounds.ALL.map { bg ->
            val size = runCatching { probeScenery(bg.assetPath) }.getOrNull()
            SceneryAssetStatus(bg.id, bg.assetPath, size != null, size)
        }
        val listing = runCatching { listScenery() }.getOrDefault(emptyList())
        return AssetCheck(
            resourceVersionPresent = rawVersion != null,
            resourceVersionCode = versionCode,
            resourceVersionMd5Prefix = md5Prefix,
            resourceVersionMalformed = rawVersion != null && versionCode == null,
            sentinelExists = sentinelExists,
            schemaVersion = schemaVersion,
            manifestShaPrefix = manifestShaPrefix,
            scenery = scenery,
            sceneryListing = listing,
        )
    }

    /** 解析 `versionCode:md5`，取 md5 前 8 位；格式不对返回空。 */
    private fun parseResourceVersion(raw: String): Pair<String?, String?> {
        val parts = raw.split(":")
        if (parts.size != 2) return null to null
        val code = parts[0].trim().takeIf { it.isNotEmpty() } ?: return null to null
        val md5 = parts[1].trim().takeIf { it.isNotEmpty() } ?: return null to null
        return code to md5.take(8)
    }

    /** 资产核对节：version.txt 与 shared/version.txt 分两行写清。 */
    fun formatAssetSection(check: AssetCheck): String = buildString {
        appendLine("=== 资产核对 ===")
        when {
            !check.resourceVersionPresent ->
                appendLine("resource.zip version.txt：无")
            check.resourceVersionMalformed ->
                appendLine("resource.zip version.txt：有（格式异常）")
            else ->
                appendLine(
                    "resource.zip version.txt：有（versionCode=" +
                        "${check.resourceVersionCode}，md5=${check.resourceVersionMd5Prefix}…）",
                )
        }
        appendLine("shared/default.yaml 哨兵：${if (check.sentinelExists) "存在" else "缺失"}")
        appendLine("shared/version.txt 方案版本：${check.schemaVersion ?: "无"}")
        appendLine(
            "resource-manifest.json zipSha256：" +
                (check.manifestShaPrefix?.let { "$it…" } ?: "无"),
        )
        appendLine("风景图（${check.scenery.size} 张）：")
        check.scenery.forEach { st ->
            if (st.exists) appendLine("- ${st.id}：存在，${st.sizeBytes} 字节")
            else appendLine("- ${st.id}：缺失")
        }
        val listing = check.sceneryListing
        appendLine(
            "skin/scenery 实际清单（${listing.size} 项）：" +
                if (listing.isEmpty()) "空" else listing.joinToString(", "),
        )
    }

    /** 缓冲行：seq time P/tag message（seq 断口即证丢弃）。 */
    fun formatBufferLine(entry: AppLogEntry): String {
        val p = when (entry.priority) {
            2 -> "V"
            3 -> "D"
            4 -> "I"
            5 -> "W"
            6 -> "E"
            else -> "?"
        }
        return "${entry.seq} ${entry.time} $p/${entry.tag} ${entry.message}"
    }

    /** 缓冲丢弃行：溢出与去重分开计。 */
    fun droppedLine(overflowDropped: Long, dedupDropped: Long): String =
        "缓冲丢弃：溢出 $overflowDropped 条 / 去重 $dedupDropped 条"

    /**
     * diagnostic.txt 全文：头 + 状态快照 + 崩溃 + 资产核对 +
     * 环形缓冲（含 seq 与丢弃计数）。旧解析按行尾/节名匹配不受影响
     * （新增节统一用 `=== 节名 ===` 分节，行首加 seq 字段）。
     */
    fun buildDiagnosticText(
        versionName: String,
        packageName: String,
        androidRelease: String,
        sdkInt: Int,
        manufacturer: String,
        model: String,
        now: String,
        entries: List<AppLogEntry>,
        overflowDropped: Long = 0L,
        dedupDropped: Long = 0L,
        snapshotSection: String? = null,
        crashSection: String? = null,
        assetSection: String? = null,
    ): String = buildString {
        appendLine("Hime 诊断日志")
        appendLine("应用版本：$versionName")
        appendLine("包名：$packageName")
        appendLine("Android：$androidRelease（SDK $sdkInt）")
        appendLine("设备：$manufacturer $model")
        appendLine("导出时间：$now")
        appendLine("说明：仅本进程 Timber 日志")
        appendLine(droppedLine(overflowDropped, dedupDropped))
        appendLine("----")
        snapshotSection?.let { append(it); appendLine() }
        crashSection?.let { append(it); appendLine() }
        assetSection?.let { append(it); appendLine() }
        entries.forEach { appendLine(formatBufferLine(it)) }
    }

    /**
     * 两路导出共用的 diagnostic.txt 全文采集 + 构建（IO 线程调）：
     * 快照、资产、崩溃三节一次采齐；任一采集失败回落对应节的
     * “未知/无”表述，不抛异常、不阻塞导出。
     */
    fun buildFullDiagnosticText(
        context: Context,
        versionName: String,
        now: String,
        entries: List<AppLogEntry>,
        overflowDropped: Long,
        dedupDropped: Long,
    ): String {
        val appContext = context.applicationContext
        val snapshot = runCatching { collectSnapshot(appContext) }.getOrNull()
        val extRoot = appContext.getExternalFilesDir(null) ?: appContext.filesDir
        val assetCheck = collectAssetCheck(
            extRoot = extRoot,
            readManifestText = {
                runCatching {
                    appContext.assets.open("resource-manifest.json")
                        .bufferedReader().use { it.readText() }
                }.getOrNull()
            },
            probeScenery = { path ->
                runCatching {
                    appContext.assets.open(path).use { it.available().toLong() }
                }.getOrNull()
            },
            listScenery = {
                runCatching {
                    appContext.assets.list(SceneryBackgrounds.ASSET_DIR)?.toList()
                }.getOrNull().orEmpty()
            },
        )
        val crashDir = File(appContext.filesDir, "crash")
        val records = runCatching { CrashTrap.listCrashRecords(crashDir) }
            .getOrDefault(emptyList())
        val selection = CrashTrap.selectCrashes(records, versionName, CRASH_SECTION_LIMIT)
        return buildDiagnosticText(
            versionName = versionName,
            packageName = appContext.packageName,
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            now = now,
            entries = entries,
            overflowDropped = overflowDropped,
            dedupDropped = dedupDropped,
            snapshotSection = snapshot?.let { formatSnapshotSection(it) },
            crashSection = formatCrashSection(selection, versionName, FileStamp::formatDisplay),
            assetSection = formatAssetSection(assetCheck),
        )
    }
}
