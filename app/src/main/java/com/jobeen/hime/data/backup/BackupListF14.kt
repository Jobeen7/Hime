// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.backup

import com.jobeen.hime.base.speech.cloud.AndroidBase64Codec
import com.jobeen.hime.base.speech.cloud.Base64Codec
import com.jobeen.hime.data.merge.BackupIo

/**
 * F14 备份清单对齐（纯函数，无 Android 依赖，JVM 单测可跑）：
 * 归档格式按上游“管理器 + 归档格式”一家的结构对齐——备份包分段
 * （prefs／剪贴板／词库／皮肤目录／清单），本模块只定清单口径
 * 与皮肤段编解码，加密仍走既有 BackupManager 的口令加密
 * （与 .jbk 备份同一套 JSON 头部格式），不重写、不另发明格式。
 *
 * 四项新增配置的清单口径（此前三项标志位是占位：剪贴板恒真、
 * 语音预设恒假、布局主题恒假，见 BackupManager 旧实现）：
 * - 剪贴板同步配置：prefs 里有 `clipboard_sync` 表即在清单内；
 *   其口令键永不进备份（模块自有规则，见 ClipSyncPrefs），采集
 *   与解析两端都剔除，与 AI 服务商 token 的处理同口径。
 * - 语音预设：用户选中的语音模型／客户端配置（`asr_model`、
 *   `speech_client` 两表）其一在 prefs 里即在清单内；下载记录
 *   表 `speech_model_prefs` 是设备本地状态（模型文件是否已下载），
 *   仍整表跳过还原、不计入本标志。
 * - 统计配置：统计文件 `input_stats_json` 在包内即在清单内；
 *   统计总开关在主偏好表里，随 prefs 整表走，已在清单内。
 * - 布局主题目录：`themes` 段在包内即在清单内；段本身见下。
 *
 * 皮肤段（`themes`）：布局主题目录（旧主题目录 `themes/`）与
 * 皮肤库（`skin_library/`）两目录的文件逐项进包，相对路径 +
 * 字节数 + SHA-256 校验和 + base64 内容，逐行拼成一个字符串段；
 * 段整体超 8MB 时整段跳过（不阻塞整包），由采集方记日志。
 * 还原按“合并写回”：只覆盖同路径文件，不删除包里没有的现文件；
 * 空段（备份时库为空）不写；旧备份无此段时不碰现皮肤。
 * 路径只认 `themes/...` 与 `skin_library/...` 两前缀，`..`、
 * 绝对路径、反斜杠、空段一律拒收，整段判损坏。校验和为 SHA-256
 * （与清单 manifest.digest 同口径）；旧版 fnv1a 校验和的段按
 * 损坏处理，不兼容、不静默收。
 */
object BackupListF14 {

    /** 剪贴板同步配置偏好表名（ClipSyncPrefs 的 PREFS_NAME）。 */
    const val CLIP_SYNC_PREFS_NAME = "clipboard_sync"

    /** 语音预设所在的偏好表：选中的语音模型（asr_model）与客户端配置（speech_client）。 */
    val VOICE_PRESET_PREFS_NAMES: Set<String> = setOf("asr_model", "speech_client")

    /** 语音模型下载记录表：设备本地状态，不计入语音预设标志、不还原。 */
    const val VOICE_DOWNLOAD_RECORD_PREFS_NAME = "speech_model_prefs"

    /** 皮肤段在备份载荷里的键。 */
    const val THEMES_SECTION = "themes"

    /** 皮肤段三目录的相对路径前缀。 */
    const val THEME_ROOT_THEMES = "themes"
    const val THEME_ROOT_SKIN_LIBRARY = "skin_library"
    /** M-I12：图标主题目录（`filesDir/icon_themes`）同进备份段。 */
    const val THEME_ROOT_ICON_THEMES = "icon_themes"

    /** 皮肤段总字节上限（与 BackupManager 类 KDoc 的 8MB 口径一致）。 */
    const val MAX_THEMES_BYTES = 8 * 1024 * 1024

    /** 清单四项标志（与 BackupManifest 的键逐项对应）。 */
    data class BackupListFlags(
        val clipSyncConfigPresent: Boolean,
        val voicePresetsPresent: Boolean,
        val themesDirsPresent: Boolean,
        val inputStatsPresent: Boolean,
    )

    /**
     * 按载荷实际内容算四项标志：只认真实在场的表／段，不认推测。
     * @param prefsNames 载荷 prefs 段里的偏好表名集合
     * @param hasInputStats 载荷含输入统计文件段
     * @param hasThemesSection 载荷含皮肤段（空段也算在场）
     */
    fun flagsFor(
        prefsNames: Set<String>,
        hasInputStats: Boolean,
        hasThemesSection: Boolean,
    ): BackupListFlags = BackupListFlags(
        clipSyncConfigPresent = CLIP_SYNC_PREFS_NAME in prefsNames,
        voicePresetsPresent = prefsNames.any { it in VOICE_PRESET_PREFS_NAMES },
        themesDirsPresent = hasThemesSection,
        inputStatsPresent = hasInputStats,
    )

    /**
     * 剔除备份禁入的偏好键（纯集合运算）：只有剪贴板同步配置表
     * 剔除口令键，其余表原样。调用方把 [secretKeys] 传为
     * ClipSyncPrefs.backupExcludedKeys，不在本模块硬编码键名。
     */
    fun stripSecretKeys(prefsName: String, keys: Set<String>, secretKeys: Set<String>): Set<String> =
        if (prefsName == CLIP_SYNC_PREFS_NAME) keys - secretKeys else keys

    // ---------------- 皮肤段 ----------------

    /** 皮肤段内一个文件：相对路径（themes/... 或 skin_library/...）+ 原始字节。 */
    data class ThemeFile(val relPath: String, val bytes: ByteArray)

    /** 皮肤段相对路径是否合法：三前缀之一、无 `..`、无绝对路径、无反斜杠、无空段、无分隔符 `|`。 */
    fun isSafeThemePath(path: String): Boolean {
        if (path.isEmpty() || path.startsWith("/") || path.contains("\\") ||
            path.contains("..") || path.contains("|") || path.contains("\n") ||
            path.contains("\r")
        ) return false
        val root = path.substringBefore('/')
        if (root != THEME_ROOT_THEMES && root != THEME_ROOT_SKIN_LIBRARY &&
            root != THEME_ROOT_ICON_THEMES
        ) return false
        val rest = path.substringAfter('/', "")
        if (rest.isEmpty()) return false
        return rest.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }

    /**
     * 编码皮肤段：每行 `相对路径|字节数|sha256|base64`，行间 `\n`。
     * 空列表编为空字符串（段在场、库为空）。任一文件路径不合法、
     * 重复、总字节超上限时返回 null（调用方整段跳过）。
     */
    fun encodeThemeFiles(files: List<ThemeFile>, codec: Base64Codec = AndroidBase64Codec): String? {
        var total = 0L
        val seen = HashSet<String>(files.size)
        for (f in files) {
            if (!isSafeThemePath(f.relPath)) return null
            if (!seen.add(f.relPath)) return null
            total += f.bytes.size
            if (total > MAX_THEMES_BYTES) return null
        }
        return files.joinToString("\n") { f ->
            "${f.relPath}|${f.bytes.size}|${BackupIo.sha256(f.bytes)}|${b64Encode(f.bytes, codec)}"
        }
    }

    /**
     * 解码皮肤段：逐行验路径、字节数、SHA-256、base64，任一不符整段
     * 返回 null（调用方按整包损坏处理，不写脏文件）。空字符串
     * 解为空列表（段在场、库为空）。总字节超上限同样判损坏。
     */
    fun decodeThemeFiles(encoded: String, codec: Base64Codec = AndroidBase64Codec): List<ThemeFile>? {
        if (encoded.isEmpty()) return emptyList()
        val out = ArrayList<ThemeFile>()
        val seen = HashSet<String>()
        var total = 0L
        for (line in encoded.split("\n")) {
            if (line.isEmpty()) return null
            val parts = line.split("|")
            if (parts.size != 4) return null
            val (relPath, sizeText, checksum, b64) = parts
            if (!isSafeThemePath(relPath)) return null
            if (!seen.add(relPath)) return null
            val bytes = b64Decode(b64, codec) ?: return null
            val size = sizeText.toIntOrNull() ?: return null
            if (size < 0 || size != bytes.size) return null
            if (BackupIo.sha256(bytes) != checksum) return null
            total += bytes.size
            if (total > MAX_THEMES_BYTES) return null
            out += ThemeFile(relPath, bytes)
        }
        return out
    }

    /** 回滚用：当前磁盘上的皮肤相对路径减去快照里的，即失败还原新增的孤儿文件。 */
    fun orphanThemePaths(current: Set<String>, snapshot: Set<String>): Set<String> =
        current - snapshot

    // ---------------- 用户词库段 ----------------

    /**
     * 用户词库段在备份载荷里的键：逐词库 `.userdb.txt` 文本快照
     * （引擎自带导出做逐库快照，合并还原则是引擎原生行为：导入
     * 只增不减、逐条合并）。每行 `词库名|字节数|sha256|base64`，
     * 与皮肤段同形；空字符串 = 段在场、备份时无词库。
     */
    const val USERDB_SECTION = "userdb"

    /** 单库文本快照上限：超限的库跳过（不阻塞整包，见备份完成报告）。 */
    const val MAX_USERDB_DICT_BYTES = 12 * 1024 * 1024

    /** 用户词库段合计上限：超限后其余库跳过（不阻塞整包）。 */
    const val MAX_USERDB_TOTAL_BYTES = 32 * 1024 * 1024

    /** 段跳过原因（S24 完成报告用）：超限／导出失败／引擎未就绪。 */
    enum class SectionSkipReason { OVER_LIMIT, EXPORT_FAILED, ENGINE_UNAVAILABLE }

    /** 单库跳过明细：词库名＋原因＋超限时的实际字节与上限（其余原因无数值）。 */
    data class UserDbSkip(
        val dictName: String,
        val reason: SectionSkipReason,
        val actualBytes: Long? = null,
        val limitBytes: Long? = null,
    )

    /** 单库文本快照：词库名＋`.userdb.txt` 文本内容。 */
    data class UserDbSnapshot(val dictName: String, val text: String)

    /** 词库名是否合法：非空、非 `.`/`..`、不含路径分隔符与段分隔符。 */
    fun isSafeUserDbDictName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." &&
            !name.contains('/') && !name.contains('\\') && !name.contains('|') &&
            !name.contains('\n') && !name.contains('\r')

    /**
     * 编码用户词库段：任一词库名不合法、重名、单库超上限、合计超
     * 上限时返回 null（调用方整段跳过）。空列表编为空字符串。
     */
    fun encodeUserDbSnapshots(snapshots: List<UserDbSnapshot>, codec: Base64Codec = AndroidBase64Codec): String? {
        var total = 0L
        val seen = HashSet<String>(snapshots.size)
        for (s in snapshots) {
            if (!isSafeUserDbDictName(s.dictName)) return null
            if (!seen.add(s.dictName)) return null
            val bytes = s.text.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_USERDB_DICT_BYTES) return null
            total += bytes.size
            if (total > MAX_USERDB_TOTAL_BYTES) return null
        }
        return snapshots.joinToString("\n") { s ->
            val bytes = s.text.toByteArray(Charsets.UTF_8)
            "${s.dictName}|${bytes.size}|${BackupIo.sha256(bytes)}|${b64Encode(bytes, codec)}"
        }
    }

    /**
     * 解码用户词库段：逐行验词库名、字节数、SHA-256、base64，任一不符
     * 整段返回 null（调用方按整包损坏处理）。空字符串解为空列表。
     * 单库／合计超上限同样判损坏（采集侧已拦，超限只可能来自篡改
     * 或旧版包，不静默收）。
     */
    fun decodeUserDbSnapshots(encoded: String, codec: Base64Codec = AndroidBase64Codec): List<UserDbSnapshot>? {
        if (encoded.isEmpty()) return emptyList()
        val out = ArrayList<UserDbSnapshot>()
        val seen = HashSet<String>()
        var total = 0L
        for (line in encoded.split("\n")) {
            if (line.isEmpty()) return null
            val parts = line.split("|")
            if (parts.size != 4) return null
            val (dictName, sizeText, checksum, b64) = parts
            if (!isSafeUserDbDictName(dictName)) return null
            if (!seen.add(dictName)) return null
            val bytes = b64Decode(b64, codec) ?: return null
            val size = sizeText.toIntOrNull() ?: return null
            if (size < 0 || size != bytes.size) return null
            if (BackupIo.sha256(bytes) != checksum) return null
            if (bytes.size > MAX_USERDB_DICT_BYTES) return null
            total += bytes.size
            if (total > MAX_USERDB_TOTAL_BYTES) return null
            out += UserDbSnapshot(dictName, String(bytes, Charsets.UTF_8))
        }
        return out
    }

    // ---------------- 备份完成报告（S24） ----------------

    /** 输入统计文件上限（与 BackupManager 采集口径一致）：超限整段跳过。 */
    const val MAX_INPUT_STATS_BYTES = 1_048_576

    /** 单段超限跳过明细：原因＋实际字节＋上限（非超限原因无数值）；`section` 记被跳过的段／根（皮肤段分段跳过时为根名）。 */
    data class SectionSkip(
        val reason: SectionSkipReason,
        val actualBytes: Long? = null,
        val limitBytes: Long? = null,
        val section: String? = null,
    )

    /**
     * 备份完成报告：四项清单标志是否在内＋超限明细＋用户词库逐库
     * 明细。由采集侧按实际内容组装（见 [buildSectionReport]），
     * 备份页完成卡展示，超限段明示原因与数值、不静默丢段。
     */
    data class BackupSectionReport(
        val clipSyncConfigIncluded: Boolean,
        val voicePresetsIncluded: Boolean,
        val inputStatsIncluded: Boolean,
        val inputStatsSkip: SectionSkip?,
        val themesIncluded: Boolean,
        /** M-I12：皮肤段逐根跳过明细（分段；空 = 无跳过）。 */
        val themesSkips: List<SectionSkip>,
        val userDbIncludedCount: Int,
        val userDbSkips: List<UserDbSkip>,
        val userDbEngineUnavailable: Boolean,
    )

    /** 按采集实际内容组装完成报告（纯函数）：四项标志即是否在内，跳过明细原样带入。 */
    fun buildSectionReport(
        flags: BackupListFlags,
        inputStatsSkip: SectionSkip?,
        themesSkips: List<SectionSkip>,
        userDbIncludedCount: Int,
        userDbSkips: List<UserDbSkip>,
        userDbEngineUnavailable: Boolean,
    ): BackupSectionReport = BackupSectionReport(
        clipSyncConfigIncluded = flags.clipSyncConfigPresent,
        voicePresetsIncluded = flags.voicePresetsPresent,
        inputStatsIncluded = flags.inputStatsPresent,
        inputStatsSkip = inputStatsSkip,
        themesIncluded = flags.themesDirsPresent,
        themesSkips = themesSkips,
        userDbIncludedCount = userDbIncludedCount,
        userDbSkips = userDbSkips,
        userDbEngineUnavailable = userDbEngineUnavailable,
    )

    /** 用户词库跳过按原因计数（完成卡“超限 N 个／导出失败 N 个”汇总用）。 */
    fun userDbSkipSummary(skips: List<UserDbSkip>): Map<SectionSkipReason, Int> =
        skips.groupingBy { it.reason }.eachCount()

    // ---------------- Base64（共享 Base64Codec；minSdk 24 无 java.util.Base64） ----------------

    /**
     * Base64 字母表（只作解码前校验用：非法字符／错位 `=` 先拦，
     * 再交 [Base64Codec.decode]；编码本身直接走 codec，不手写）。
     */
    private val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    /**
     * G2-C10：手写 b64Encode 改共享 [Base64Codec]。生产默认
     * [AndroidBase64Codec]（NO_WRAP、带填充，与旧手写输出逐字节
     * 一致）；JVM 单测传 [com.jobeen.hime.base.speech.cloud.JdkBase64Codec]。
     */
    fun b64Encode(data: ByteArray, codec: Base64Codec = AndroidBase64Codec): String =
        codec.encodeToString(data)

    /**
     * G2-C10：手写 b64Decode 改共享 [Base64Codec]。先校验再解码：
     * 空串解为空数组；长度 %4==1、尾部超过 2 个 `=`、非尾部 `=`、
     * 字母表外字符一律 null；解码抛错（非法字符等）同样 null。
     * 注意：无填充输入（如 JDK 编码器输出）是合法 Base64，旧实现
     * 的“长度 %4!=0 即 null”已删——生产输入恒带填充，行为不变。
     */
    fun b64Decode(s: String, codec: Base64Codec = AndroidBase64Codec): ByteArray? {
        val clean = s.trim()
        if (clean.isEmpty()) return ByteArray(0)
        if (clean.length % 4 == 1) return null
        val pad = clean.takeLastWhile { it == '=' }.length
        if (pad > 2) return null
        val body = clean.dropLast(pad)
        if (body.any { it == '=' || it !in B64_ALPHABET }) return null
        return runCatching { codec.decode(clean) }.getOrNull()
    }
}
