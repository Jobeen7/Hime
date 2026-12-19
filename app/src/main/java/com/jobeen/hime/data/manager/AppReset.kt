package com.jobeen.hime.data.manager

import android.content.Context
import android.content.Intent
import com.jobeen.hime.data.backup.BackupManager
import com.jobeen.hime.data.clipboard.sync.ClipSyncCoordinator
import com.jobeen.hime.data.database.AppDatabase
import com.jobeen.hime.data.database.ClipboardDatabase
import com.jobeen.hime.data.merge.ContactSuggestions
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.input.accessibility.ScreenshotHolder
import com.jobeen.hime.base.speech.cloud.PluginStore
import com.jobeen.hime.base.update.WanxiangUpdateManager
import com.jobeen.hime.data.App
import com.jobeen.hime.engine.rime.daemon.RimeDaemon
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.engine.rime.data.ExternalRimeDirStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 重置应用设置：回到默认安装状态（初始状态）。
 *
 * 锁死范围（Lee 2026-10-24 定，多目录模型下重定 2026-10-25）：
 * - 只有内置 Lite（tools/wanxiang-builtin/default.yaml schema_list 顺序）
 * - 所有设置回默认（白名单内 SharedPreferences 清空后重写启用表）
 * - 全部方案目录清掉（方案目录根的全部孩子：自装方案文件、登记、
 *   各目录学习词 LevelDB 全部随目录删除；当前目录指针随偏好清空
 *   回落初始目录，初始目录本身不预建——引擎在空目录上启动即回 Lite）
 * - WebDAV 绑定清掉（属偏好，随白名单清空而清；同步 UUID 随之作废，
 *   旧远端文件夹不自动删除，下次同步生成新 UUID）
 * - 学习词清零（各目录用户词库 LevelDB 随目录删除而清）
 * - 皮肤库清掉（skin_library 目录整树删除，与方案目录同序：删方案
 *   目录之后、清偏好之前，失败即中止、不动偏好）
 *
 * 刻意不动：shared/（内置 Lite 数据住在这里，删了就没兜底）、
 * filesDir 其余部分（语音纠错词对与语音模型不是方案设置，不在
 * 此列）、
 * cacheDir（临时文件）。顺序：先删方案目录根的孩子（失败即中止，
 * 不动偏好），再删皮肤库整树（失败即中止，不动偏好），再清偏好、写回启用表，最后重启引擎（新引擎在空初始目录上启动，shared 层
 * Lite 即为全部可用方案）。
 */
object AppReset {
    /** 内置 Lite 方案集，顺序与默认 default.yaml 的 schema_list 一致。 */
    val BUILTIN_LITE_IDS = listOf("wanxiang_t9", "wanxiang_lite", "wanxiang_english", "wanxiang_mixedcode", "wanxiang_14key", "wanxiang_15key", "wanxiang_17key")

    /**
     * 重置时清空的偏好文件名白名单（只列全树实际存在的，不凭空编造；
     * 公开常量直接引用，私有常量以字面值列出并注明归属对象）。
     * 不在白名单的文件不动。新增 SharedPreferences 文件时请检查是否要豁免：
     * 应随重置回默认的加进白名单，应在重置后保留的不要加。
     */
    val RESET_PREFS_NAMES: Set<String> = setOf(
        // 设置 / 方案目录 / 导入登记
        KeyboardManager.PREFS_NAME, // keyboard_settings
        SchemaManager.PREFS_NAME, // schema_settings
        SchemeDirs.PREFS_NAME, // scheme_dirs
        ExternalRimeDirStore.PREFS_NAME, // external_rime_dir：F21 外部根偏好随重置回默认
        SchemeDownload.PREFS_NAME, // scheme_download
        SchemePackageImport.PREFS_NAME, // scheme_import
        CandidateManager.PREFS_NAME, // candidate_settings
        RimeSyncPrefs.PREFS_NAME, // rime_sync：WebDAV 同步 UUID 与绑定
        WanxiangUpdateManager.PREFS_NAME, // wanxiang_update：方案更新本地记录
        "clipboard_settings", // ClipboardManager 私有 PREFS_NAME：剪贴板设置
        "clipboard_sync", // ClipSyncPrefs 私有 PREFS_NAME：同步服务器/账号/密文口令/过滤规则随重置清除
        "clipboard_extract", // 旧版提取规则偏好文件：重置时一并清除（功能已删，清残留）
        "phrase_prefs", // PhraseManager 私有 PREFS_NAME：常用语设置
        "deleted_words", // DeletedWordsStore 私有 PREFS_NAME：删词记录
        "speech_client", // SherpaSpeechClient 私有 PREFS_NAME：语音设置
        "speech_model_prefs", // ModelDownloader 私有 PREFS_NAME：语音模型
        "user_dict_sync", // UserDictPrefs 私有 PREFS_NAME：用户词同步绑定
        "db_maintenance", // AppDatabase 私有 MAINTENANCE_PREFS：数据库维护
        // 皮肤 / 外观 / 云端语音 / FAB（审查补齐：此前重置漏清，皮肤
        // 残留会导致重置后旧皮肤仍生效）
        "skin_library", // SkinLibraryPrefs 私有 PREFS_NAME：皮肤库偏好（字面值避包循环：同值公开常量在 SkinColorMode，而 SkinColorMode 引用 KeyboardManager）
        "appearance_settings", // AppAppearance 公开 PREFS_NAME：外观设置（字面值避包循环：AppAppearance 引用 KeyboardManager）
        "symbol_bar", // 旧版符号列偏好文件：重置时一并清除
        "skin_keyboard_type", // SkinTypePrefs 私有 PREFS_NAME：按皮肤隔离的键盘类型记忆
        PluginStore.PREFS_NAME, // cloud_voice：云端语音插件凭据与选择
        "hime_fab", // MainScreen 直写 getSharedPreferences("hime_fab")：FAB 位置与展开态（无 PREFS_NAME 常量）
        // 安全修复补齐的遗漏偏好（助手历史/AI 连接/学习/通讯录等，
        // 此前重置后仍生效，与“默认安装状态”承诺不符）
        "ai_prefs", "ai_edit_prefs", "assistant_connection", "assistant_history",
        "assistant_prefs", "asr_model", "contacts_suggest_settings", "dict_registry",
        "emoji_recent", "flag_emoji", "icon_theme", "keyboard_menu",
        "merge_prefs", "neural_rerank", "poetry_prompts_settings", "smart_learning",
        "speech_idle", "theme_binding", "voice_corrections", "voice_to_ai",
        "app_language", "notif_permission",
    )

    /** 重置时整树删除的 filesDir 子目录（还原日志/自定义布局/图标主题/学习数据）。 */
    val RESET_FILES_DIRS: Set<String> = setOf(
        "restore_journal", "hime-layouts", "icon_themes", "learning",
    )

    suspend fun resetToInitialState(context: Context): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                // 还原进行中重置会与还原写盘交错，入口直接拒绝。
                if (BackupManager.isRestoreRunning) {
                    throw IOException("备份还原进行中，重置已中止")
                }
                // 先停剪贴板实时同步监听，旧配置不得在重置途中再拉数据。
                ClipSyncCoordinator.stopOneClipLiveSync()
                // F21：外部根已配置时先断开外部根、回落内置根再清目录——
                // 重置绝不删用户外部目录里的内容（外部根只断开，不清空）；
                // 断不开（部署正占锁）即中止重置，不动任何状态。
                if (ExternalRimeDirStore.configuredRootPath(context) != null) {
                    val restored = ExternalRimeDirStore.restoreBuiltin(context)
                    if (restored != ExternalRimeDirStore.SwitchResult.Success) {
                        throw IOException("无法断开外部目录，重置已中止")
                    }
                }
                val root = DataManager.schemeDirsRoot
                val failures = mutableListOf<String>()
                // 方案目录恒 mkdirs，故 listFiles() 为 null 只可能是 IO 错误：
                // 此时不得静默跳过删目录又继续清偏好，直接中止。
                val children = root.listFiles()
                    ?: throw IOException("无法列出方案目录")
                children.forEach { child ->
                    if (!child.deleteRecursively()) failures += child.name
                }
                if (failures.isNotEmpty()) {
                    throw IOException("无法清除：${failures.joinToString("、")}")
                }
                // 皮肤库整树删除（删方案目录之后、清偏好之前，失败即中止）。
                if (App.skinLibraryDir.exists() && !App.skinLibraryDir.deleteRecursively()) {
                    throw IOException("无法清除皮肤库")
                }
                // 还原日志（明文快照可回滚重置）/自定义布局/图标主题/
                // 学习目录整树删除，失败即中止、不动偏好。
                for (name in RESET_FILES_DIRS) {
                    val dir = File(context.filesDir, name)
                    if (dir.exists() && !dir.deleteRecursively()) {
                        throw IOException("无法清除：$name")
                    }
                }
                val collocations = File(context.filesDir, "user_collocations.tsv")
                if (collocations.exists() && !collocations.delete()) {
                    throw IOException("无法清除：user_collocations.tsv")
                }
                val prefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
                // 偏好目录存在却列不出文件时不得静默照常清偏好：此时无法
                // 确认盘上偏好状态，直接失败（仍走原 Result 口径，不改
                // 签名、调用方不动）；目录本身不存在则无偏好可清，直接通过。
                if (prefsDir.exists() && prefsDir.listFiles() == null) {
                    throw IOException("无法列出偏好目录")
                }
                // 偏好清除返回值不得忽略（D-M11）：commit 失败即偏好未清，
                // 静默继续会让重置报成功、旧设置却还在——失败即中止，
                // 由 Result 失败口径上报调用方。
                val failedPrefs = mutableListOf<String>()
                for (name in RESET_PREFS_NAMES) {
                    val cleared = context.getSharedPreferences(name, Context.MODE_PRIVATE)
                        .edit().clear().commit()
                    if (!cleared) failedPrefs += name
                }
                if (failedPrefs.isNotEmpty()) {
                    throw IOException("偏好清除失败：${failedPrefs.joinToString("、")}")
                }
                // 删词内存缓存失效（D-M11）：偏好已清，不丢缓存的话
                // DeletedWordsStore 会继续按旧记录过滤候选、直到进程重启。
                DeletedWordsStore.invalidate()
                // 两 Room 库整表清空：剪贴板历史/AI 服务商与 token/
                // 常用语/选词偏好不得在重置后残留；内存副本一并失效。
                AppDatabase.getInstance(context).clearAllTables()
                ClipboardDatabase.getInstance(context).clearAllTables()
                CandidatePreferCache.invalidate()
                ClipboardManager.clearInMemoryState()
                // 通讯录索引与合并门控内存态按已清偏好复位。
                ContactSuggestions.clear()
                MergeWiring.syncFromPrefs(context)
                ScreenshotHolder.clear()
                // 释放全部 SAF 持久授权：重置后不得保留旧目录访问权。
                context.contentResolver.persistedUriPermissions.forEach { perm ->
                    var flags = 0
                    if (perm.isReadPermission) flags = flags or Intent.FLAG_GRANT_READ_URI_PERMISSION
                    if (perm.isWritePermission) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    if (flags != 0) {
                        runCatching {
                            context.contentResolver.releasePersistableUriPermission(perm.uri, flags)
                        }
                    }
                }
                // 偏好已清（白名单内）：当前目录回落初始目录；启用表写初始目录键 + 镜像。
                SchemeDirs.setCurrentDirName(context, SchemeDirs.INITIAL_DIR)
                val schemaPrefs = context.getSharedPreferences(
                    SchemaManager.PREFS_NAME,
                    Context.MODE_PRIVATE,
                )
                SchemaManager.saveEnabledIds(schemaPrefs, SchemeDirs.INITIAL_DIR, BUILTIN_LITE_IDS)
                RimeDaemon.restartRime()
            }
        }
}
