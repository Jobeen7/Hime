// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.jobeen.hime.data.clipboard.sync.ClipKind

/**
 * F13 跨设备同步：服务端档案与过滤规则（偏好层）。
 *
 * 三个后端与参考实现同协议口径（各自原生实现，见 [ClipSyncTransport]）：
 * - SYNC_CLIPBOARD：SyncClipboard 服务，`{base}SyncClipboard.json`（Basic 认证＋ETag）
 *   与 `POST {base}api/history/query` 分页历史；
 * - ONE_CLIP：OneClip 服务，`GET /api/current`、`POST /api/upload`、
 *   `POST /api/upload-image`、`GET /api/events`（SSE）；
 * - CLIP_CASCADE：ClipCascade 服务，`POST /login`＋`/api/user-info`（PBKDF2 参数），
 *   WebSocket `{base}/clipsocket` 上跑 STOMP（`/app/cliptext` 发送、
 *   `/user/queue/cliptext` 订阅），负载 AES-256-GCM。
 *
 * 默认不配置、不联网：未填服务器地址时同步恒不可用，[ClipSyncCoordinator.syncNow]
 * 直接返回未配置，不发起任何网络调用。口令经
 * [com.jobeen.hime.base.speech.cloud.KeystoreCrypto]（别名
 * `hime_clipsync`）加密后存盘，落盘无明文；偏好文件本身亦由备份规则排除，
 * 不进备份、不写日志。
 */
enum class ClipSyncBackend {
    SYNC_CLIPBOARD,
    ONE_CLIP,
    CLIP_CASCADE;

    companion object {
        fun fromProfileType(profileType: String?): ClipSyncBackend = when {
            profileType.equals("oneclip", ignoreCase = true) -> ONE_CLIP
            profileType.equals("clipcascade", ignoreCase = true) -> CLIP_CASCADE
            else -> SYNC_CLIPBOARD
        }
    }
}

/** 服务端档案（纯数据）：地址＋Basic 认证凭据。 */
data class ClipSyncServerConfig(
    val backend: ClipSyncBackend = ClipSyncBackend.SYNC_CLIPBOARD,
    val serverAddress: String = "",
    val username: String = "",
    val password: String = "",
    /**
     * 是否允许明文同步（显式 http:// / ws://，默认不允许）：
     * 与 WebDAV 的 allowHttp 同口径，开关在剪贴板同步设置页，开启须二次确认。
     * 关时明文地址在地址规范化一步即被拒绝，不发起任何网络调用。
     */
    val allowPlaintext: Boolean = false,
) {
    val isConfigured: Boolean get() = serverAddress.isNotBlank()
}

/**
 * 同步过滤规则（纯数据）：最大体积、禁用后缀、文本长度上下限、不同步的分组。
 * 口径与参考实现一致：后缀按文件扩展名比对（不含点号、小写）；
 * 文本长度按字符计；体积按字节计；任一规则为空＝该规则不起作用。
 * 分组排除：[excludedGroupIds] 内的分组条目不上传（拉取不受影响，
 * 远端条目无分组归属）；空集＝全部分组都参与同步。
 */
data class ClipSyncFilterRules(
    val blockedExtensions: Set<String> = DEFAULT_BLOCKED_EXTENSIONS,
    val maxFileSizeBytes: Long? = DEFAULT_MAX_FILE_SIZE_BYTES,
    val minTextChars: Int? = null,
    val maxTextChars: Int? = DEFAULT_MAX_TEXT_CHARS,
    val excludedGroupIds: Set<Long> = emptySet(),
) {
    val hasActiveRule: Boolean
        get() = blockedExtensions.isNotEmpty() || maxFileSizeBytes != null ||
            minTextChars != null || maxTextChars != null || excludedGroupIds.isNotEmpty()

    companion object {
        /** 默认拒收可执行类后缀：与 ClipSyncProtocol 的内置拒收表同口径。 */
        val DEFAULT_BLOCKED_EXTENSIONS: Set<String> = setOf("exe", "apk", "bat", "sh", "so", "dex")
        const val DEFAULT_MAX_FILE_SIZE_BYTES: Long = 8L * 1024 * 1024
        const val DEFAULT_MAX_TEXT_CHARS: Int = 100_000
    }
}

object ClipSyncPrefs {
    private const val PREFS_NAME = "clipboard_sync"
    private const val KEY_BACKEND = "server_profile_type"
    private const val KEY_ADDRESS = "server_address"
    private const val KEY_USERNAME = "username"
    private const val KEY_PASSWORD = "password"
    private const val KEY_ALLOW_PLAINTEXT = "allow_plaintext"
    private const val KEY_QUICK_SYNC = "quick_sync"
    private const val KEY_ATTACHMENT_SYNC = "sync_images_files"
    private const val KEY_LAST_SYNC_AT = "last_sync_at"
    private const val KEY_LAST_REVISION = "last_revision"
    private const val KEY_LAST_HISTORY_CURSOR = "last_history_cursor"

    private const val KEY_BLOCKED_EXT = "filter_blocked_extensions"
    private const val KEY_MAX_FILE_SIZE = "filter_max_file_size"
    private const val KEY_MIN_TEXT = "filter_min_text_chars"
    private const val KEY_MAX_TEXT = "filter_max_text_chars"
    private const val KEY_EXCLUDED_GROUPS = "filter_excluded_groups"

    /**
     * 备份采集时剔除的键（F14）：口令只存本机 SharedPreferences，
     * 永不进备份文件——备份本身虽有口令加密，但口令跨设备还原
     * 即失控，与 AI 服务商 token 的处理同口径（见 AiBackupCodec）。
     * 采集与解析两端都按此表剔除，旧备份里已有的口令键还原时同样丢弃。
     * 口令落盘形态现为 Keystore 密文（见 [ClipSyncPasswordCodec]），
     * 此表与备份规则对偏好文件的排除同为双保险。
     */
    val backupExcludedKeys: Set<String> get() = setOf(KEY_PASSWORD)

    fun loadConfig(context: Context): ClipSyncServerConfig =
        loadConfig(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

    /**
     * 读侧：密文解密失败返回空（绝不把密文当口令发出去）；旧明文存量
     * 原样返回（不断现成配置，下次保存时加密回写）。
     */
    fun loadConfig(prefs: SharedPreferences): ClipSyncServerConfig {
        return ClipSyncServerConfig(
            backend = ClipSyncBackend.fromProfileType(
                prefs.getString(KEY_BACKEND, ClipSyncBackend.SYNC_CLIPBOARD.name),
            ),
            serverAddress = prefs.getString(KEY_ADDRESS, "").orEmpty().trim(),
            username = prefs.getString(KEY_USERNAME, "").orEmpty(),
            password = ClipSyncPasswordCodec.decryptFromStorage(
                prefs.getString(KEY_PASSWORD, "").orEmpty(),
            ),
            allowPlaintext = prefs.getBoolean(KEY_ALLOW_PLAINTEXT, false),
        )
    }

    fun saveConfig(context: Context, config: ClipSyncServerConfig) =
        saveConfig(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE), config)

    /**
     * 写侧：口令经 Keystore 加密后落盘；Keystore 不可用时保留已存值、
     * 绝不写明文（与 UserDictPrefs 的 WebDAV 口令同口径）；空口令清键。
     */
    fun saveConfig(prefs: SharedPreferences, config: ClipSyncServerConfig) {
        val storedPassword = ClipSyncPasswordCodec.encryptForStorage(config.password)
        prefs.edit {
            putString(KEY_BACKEND, config.backend.name.lowercase())
            putString(KEY_ADDRESS, config.serverAddress.trim())
            putString(KEY_USERNAME, config.username)
            when {
                config.password.isEmpty() -> remove(KEY_PASSWORD)
                storedPassword != null -> putString(KEY_PASSWORD, storedPassword)
                // Keystore 不可用：已存值原样保留，不写明文、不清键。
                else -> Unit
            }
            putBoolean(KEY_ALLOW_PLAINTEXT, config.allowPlaintext)
        }
    }

    fun loadFilterRules(context: Context): ClipSyncFilterRules {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val blocked = prefs.getString(KEY_BLOCKED_EXT, null)
            ?.split(',', ' ', ';')
            ?.map { it.trim().removePrefix(".").lowercase() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: ClipSyncFilterRules.DEFAULT_BLOCKED_EXTENSIONS
        return ClipSyncFilterRules(
            blockedExtensions = blocked,
            maxFileSizeBytes = if (prefs.contains(KEY_MAX_FILE_SIZE)) {
                prefs.getLong(KEY_MAX_FILE_SIZE, ClipSyncFilterRules.DEFAULT_MAX_FILE_SIZE_BYTES)
                    .takeIf { it > 0 }
            } else {
                ClipSyncFilterRules.DEFAULT_MAX_FILE_SIZE_BYTES
            },
            minTextChars = if (prefs.contains(KEY_MIN_TEXT)) {
                prefs.getInt(KEY_MIN_TEXT, 0).takeIf { it > 0 }
            } else {
                null
            },
            maxTextChars = if (prefs.contains(KEY_MAX_TEXT)) {
                prefs.getInt(KEY_MAX_TEXT, ClipSyncFilterRules.DEFAULT_MAX_TEXT_CHARS)
                    .takeIf { it > 0 }
            } else {
                ClipSyncFilterRules.DEFAULT_MAX_TEXT_CHARS
            },
            excludedGroupIds = prefs.getString(KEY_EXCLUDED_GROUPS, null)
                ?.split(',')
                ?.mapNotNull { it.trim().toLongOrNull() }
                ?.filter { it > 0 }
                ?.toSet()
                .orEmpty(),
        )
    }

    fun saveFilterRules(context: Context, rules: ClipSyncFilterRules) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_BLOCKED_EXT, rules.blockedExtensions.joinToString(","))
            if (rules.maxFileSizeBytes != null) putLong(KEY_MAX_FILE_SIZE, rules.maxFileSizeBytes)
            else remove(KEY_MAX_FILE_SIZE)
            if (rules.minTextChars != null) putInt(KEY_MIN_TEXT, rules.minTextChars)
            else remove(KEY_MIN_TEXT)
            if (rules.maxTextChars != null) putInt(KEY_MAX_TEXT, rules.maxTextChars)
            else remove(KEY_MAX_TEXT)
            if (rules.excludedGroupIds.isNotEmpty()) {
                putString(KEY_EXCLUDED_GROUPS, rules.excludedGroupIds.joinToString(","))
            } else {
                remove(KEY_EXCLUDED_GROUPS)
            }
        }
    }

    /** 快捷同步开关（QSTile 与设置页共用同一键）：开＝新复制内容自动触发一次同步。 */
    fun isQuickSyncEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_QUICK_SYNC, false)

    fun setQuickSyncEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_QUICK_SYNC, enabled)
        }
    }

    /**
     * B5(a)：图片/文件同步开关，默认关闭（独立开关；默认上传用户图片
     * 是隐私风险）。关时监听到的图片/文件只不同步，文本同步不受影响。
     */
    fun isAttachmentSyncEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ATTACHMENT_SYNC, false)

    fun setAttachmentSyncEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_ATTACHMENT_SYNC, enabled)
        }
    }

    fun lastSyncAt(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SYNC_AT, 0L)

    fun recordSync(context: Context, atMs: Long, revision: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putLong(KEY_LAST_SYNC_AT, atMs)
            if (revision != null) putString(KEY_LAST_REVISION, revision)
        }
    }

    fun lastRevision(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_REVISION, null)

    /**
     * SyncClipboard 历史游标（B4）：上轮拉到的最大 lastModified，
     * 下轮作 `modifiedAfter` 只拉更新部分；从未拉过历史时为 null（全量拉）。
     */
    fun lastHistoryCursor(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_HISTORY_CURSOR, null)

    fun recordHistoryCursor(context: Context, cursor: String?) {
        if (cursor.isNullOrBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_LAST_HISTORY_CURSOR, cursor)
        }
    }

    /** 条目类型推断（同步入库用）：链接正文识别为 LINK，其余按调用方给定类型。 */
    fun kindOf(text: String, hint: ClipKind = ClipKind.TEXT): ClipKind {
        if (hint != ClipKind.TEXT) return hint
        val t = text.trim()
        return if ((t.startsWith("http://") || t.startsWith("https://")) &&
            '\n' !in t && ' ' !in t
        ) {
            ClipKind.LINK
        } else {
            ClipKind.TEXT
        }
    }
}
