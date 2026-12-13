package com.jobeen.hime.data.backup

import android.content.Context
import android.os.Build
import com.jobeen.hime.R
import com.jobeen.hime.base.speech.cloud.AndroidBase64Codec
import com.jobeen.hime.base.speech.cloud.Base64Codec
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.base.util.appContext
import com.jobeen.hime.data.App
import com.jobeen.hime.data.ThemeStore
import com.jobeen.hime.data.ai.AiBackupCodec
import com.jobeen.hime.data.ai.AiBackupData
import com.jobeen.hime.data.clipboard.sync.ClipSyncPrefs
import com.jobeen.hime.data.database.AIConversation
import com.jobeen.hime.data.database.AIInstruction
import com.jobeen.hime.data.database.AIMessage
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.database.AIProviderModel
import com.jobeen.hime.data.database.AISystemPrompt
import com.jobeen.hime.data.database.AIUserPrompt
import com.jobeen.hime.data.database.AppDatabase
import com.jobeen.hime.data.database.CandidatePrefer
import com.jobeen.hime.data.database.CandidateSorting
import com.jobeen.hime.data.database.ClipboardDatabase
import com.jobeen.hime.data.database.ClipboardGroup
import com.jobeen.hime.data.database.ClipboardRecord
import com.jobeen.hime.data.database.dedupeClipboardByText
import com.jobeen.hime.data.database.PhraseRecord
import com.jobeen.hime.data.manager.CandidatePreferCache
import com.jobeen.hime.data.manager.ClipboardManager
import com.jobeen.hime.data.manager.PhraseManager
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergePrefs
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.pack.ThemePackStore
import com.jobeen.hime.skin.store.AtomicFiles
import com.jobeen.hime.skin.store.SkinCatalog
import com.jobeen.hime.skin.store.SkinSnapshotFactory
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import com.jobeen.hime.data.merge.KdfUtil
import com.jobeen.hime.engine.rime.daemon.RimeDaemon
import com.jobeen.hime.engine.rime.data.userdict.UserDictManager
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 备份与还原：本备份含设置、剪贴板历史、常用语、选词偏好、
 * 输入统计、布局主题与用户词库（逐库文本快照，见下）；不含已装
 * 方案文件（只备份当前方案选择）、语音模型、同步账号口令与
 * AI 服务商令牌。导出为单个口令加密文件（.jbk）。
 *
 * 用户词库段：备份时经引擎会话逐词库导出 `.userdb.txt` 文本快照
 * （直读运行中词库，合并还原是引擎原生行为：导入只增不减、逐条
 * 合并）；单库超 12MB、段合计超 32MB、导出失败或引擎未就绪时该
 * 库跳过、不阻塞整包，跳过明细见备份完成报告。还原时逐库导入合
 * 并；回滚不做词库反合并（导入只增不减，快照词库重导是无操作，
 * 见 [applyPayload]）。
 *
 * 加密格式：文件 = 头部 JSONObject 的 UTF-8 字节 + '\n' + 密文。头部含
 * format/version/kdf/iterations/salt/iv，明文可见但不含任何数据；头部
 * 字节同时作为 GCM 的 AAD 被认证（篡改头部参数同样导致解密失败）；
 * 密文为 AES-256-GCM（口令经 PBKDF2 派生），口令错误或文件被篡改时
 * GCM 校验失败，还原拒绝执行。KDF 算法随文件记录（新设备 SHA-256、
 * 低版本设备 SHA-1），跨设备可迁移。iterations 只接受合理区间，
 * 构造文件用极大迭代数拖死还原会被直接拒绝。原始字节载荷（加密
 * 清单）走同一头部格式，见 [encryptBytes]/[decryptBytes]，不另设格式。
 *
 * WebDAV 配置整表（user_dict_sync）按设备本地状态处理：导出照常整表
 * 采集（包本身有口令加密），还原时整表跳过回写——服务器地址、账号
 * 口令与同步时刻都是本机配置/状态，不随备份跨设备走（清点 S8 定论，
 * 替代原脱敏＋回填五层规则与密码专用迁移通道）。
 *
 * 皮肤库文件（index.json + skins/ + assets/）随包走、合并写回：
 * 只覆盖同路径文件，不删除备份中没有的现文件；空库不写该段、
 * 原始字节超 8MB 整段跳过只记日志（不阻塞整包）；旧备份无此段
 * 时还原不碰现皮肤。写回后重启进程，下次启动对账收敛索引。
 *
 * 还原严格分两段：先把解密后的内容完整解析为内存对象（此阶段零写
 * 入，任何结构/类型错误直接拒绝，不留半还原状态），再执行写入。
 * Room 四表是合并写回（D31）：备份与当前状态按“当前优先、备份补缺”
 * 取并集——备份后新学的内容留在当前表里，不会被整表覆盖丢掉；备份
 * 里有、当前已删的内容则补回来。prefs 随后逐文件同步提交（仍整表
 * 覆盖，设置还原即回到备份时点）。各管理器有内存缓存，因此 UI 层
 * 在还原成功后应引导重启应用使全部生效。
 *
 * 包内清单（D-M1，payload v2）：载荷末尾带 `manifest` 字段（版本＋
 * 各源计数／存在标记），恢复前逐项核对；外层头部 FORMAT_VERSION
 * 仍为 1（旧备份的解密通道不变），无 `manifest` 字段的旧备份跳过
 * 校验直接兼容，`manifest.payloadVersion` 不是 2 或清单损坏时明确
 * 报错（见 [BackupManifest]）。
 */
object BackupManager {

    const val FILE_EXTENSION = "jbk"
    private const val FORMAT = "hime-backup"
    private const val FORMAT_VERSION = 1
    private const val KDF_SHA256 = "PBKDF2WithHmacSHA256"
    private const val KDF_SHA1 = "PBKDF2WithHmacSHA1"
    // 新备份的迭代数取口令派生默认值；
    // 还原时迭代数读自文件头（区间已覆盖），旧版本备份仍可还原。
    // 迭代次数只活在常量与文件头里，界面文案不印该数字。
    internal const val DEFAULT_ITERATIONS = 600_000
    private const val SALT_BYTES = 32
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    /** 原始字节载荷（加密清单）明文上限：与旧加密清单口径一致。 */
    private const val MAX_PLAIN_BYTES = 8 * 1024 * 1024
    /** 加密头部上限：头部是 7 个字段的小 JSON 对象，超限即格式错。 */
    private const val MAX_HEADER_BYTES = 4 * 1024
    private const val WEBDAV_PREFS = "user_dict_sync"
    private const val INTERRUPTED_RESTORE_TTL_MS = 7L * 24 * 60 * 60 * 1000

    private val SKIN_SELECTION_KEYS = setOf(
        "active_pack_family", "active_icon_theme",
        "active_custom_layout", "merge_current_custom_layout",
    )
    private val SKIN_SELECTION_PREFS = listOf("skin_library", "keyboard_settings", "merge_prefs")

    /** 用户词库采集／还原的引擎会话等待上限：超时即整段跳过（采集）或失败（还原），不无限等引擎。 */
    private const val USERDB_SESSION_TIMEOUT_MS = 60_000L

    /**
     * 设备本地状态偏好，不随备份还原回写：内容是本机状态而非用户
     * 数据——模型/方案的下载记录（随备份来到新设备会与本机实际
     * 文件脱钩，检查误报「已最新」）、数据库维护的一次性标记
     * （db_maintenance 的 VACUUM 完成标记描述的是本机库文件的
     * 物理状态，还原到新设备会让新设备误以为已擦除而永不补跑）、
     * WebDAV 同步整表（服务器/账号/口令/同步时刻都是本机配置，
     * 清点 S8 定论）。导出端照常采集（无害），只在写入段按文件名
     * 跳过——这样用户手上已有的旧备份包还原时同样不会回写这些。
     */
    private val DEVICE_LOCAL_PREFS = setOf(
        "speech_model_prefs", "wanxiang_update", "db_maintenance", WEBDAV_PREFS,
        // 剪贴板同步整表：服务器/明文开关/自动同步都是本机授权状态，
        // 还原不得静默重新武装到备份里的服务器（口令本就不进备份）。
        "clipboard_sync",
        // 助手连接整表：含加密密钥与 host 批准，还原旧备份不得复活
        // 已清除的密钥与已撤销的端点信任。
        "assistant_connection",
        // 云语音整表：opt-in/首选/备选与插件密钥是本机同意状态，
        // 还原不得复活已退出的同意与选择。
        "cloud_voice",
    )

    /**
     * 永不进备份、旧备份里有也丢弃的密钥键：插件密钥（secret_ 前缀，
     * 含旧明文存量）与各同步口令。设备本地表整表另由
     * [DEVICE_LOCAL_PREFS] 在还原写入段跳过。
     */
    internal fun isBackupExcludedPrefKey(prefsName: String, key: String): Boolean =
        key.startsWith("secret_") ||
            (prefsName == BackupListF14.CLIP_SYNC_PREFS_NAME &&
                key in ClipSyncPrefs.backupExcludedKeys) ||
            (prefsName == WEBDAV_PREFS && key.contains("password", ignoreCase = true)) ||
            (prefsName == MergeWiring.PREFS_NAME && key == "merge_external_endpoint")

    open class BackupException(message: String) : Exception(message)

    /**
     * 载荷版本兼容（1.12）：只拒未来版。旧版备份（payloadVersion <
     * CURRENT）照常还原——清单校验只核对清单里有的键、缺失的新键
     * 不判不符（见 BackupManifestTest.legacy10KeyManifest）；未来
     * 版（> CURRENT）才拒绝：新版可能写了旧版读不懂的字段，强行
     * 还原会静默丢数据。纯函数，可单测。
     */
    internal fun isSupportedPayloadVersion(payloadVersion: Int): Boolean =
        payloadVersion <= BackupManifest.CURRENT_PAYLOAD_VERSION

    /**
     * 采集中途数据变了：逐文件改动检测（[BackupChangeGuard]）或
     * Room 快照读到一半失败时抛。消息直接面向用户（备份页 Toast
     * 原样显示），告诉用户重做一次即可。
     */
    class BackupDataChangedException(operation: String) :
        BackupException("${operation}中数据变了，请重试")

    // ---------------- 备份 ----------------

    /** 备份出包结果：文件字节＋完成报告（四项是否在内＋超限明细，备份页展示）。 */
    data class CreatedBackup(
        val bytes: ByteArray,
        val report: BackupListF14.BackupSectionReport,
    )

    /** 采集结果：载荷 JSON＋完成报告。 */
    private data class CollectedPayload(
        val json: JSONObject,
        val report: BackupListF14.BackupSectionReport,
    )

    /**
     * 备份门控（设置页开关）：关时打包在采集前即拒绝、不落盘；
     * 还原/回滚不受门控管（已有备份不能被开关困住）。
     */
    private fun requireBackupGateEnabled() {
        if (!MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.BACKUP)) {
            throw BackupException("备份未开启，请先在备份页打开备份开关")
        }
    }

    /** 采集当前数据并加密，返回完整备份文件字节（头部行 + 密文） */
    /** 还原/回滚是否在跑（应用重置等状态转换须据此避让）。 */
    val isRestoreRunning: Boolean get() = restoreRunning.get()

    suspend fun createBackup(password: CharArray): CreatedBackup {
        requireBackupGateEnabled()
        // 还原中途采集会把跨段混合状态加密成“有效”备份，直接拒绝。
        if (restoreRunning.get() || !stateTransitionRunning.compareAndSet(false, true)) {
            throw BackupException("还原进行中，请稍后再备份")
        }
        try {
            return createBackupLocked(password)
        } finally {
            stateTransitionRunning.set(false)
        }
    }

    private suspend fun createBackupLocked(password: CharArray): CreatedBackup {
        val collected = collectPayload("备份")
        return CreatedBackup(
            bytes = encryptPayload(collected.json, password),
            report = collected.report,
        )
    }

    /** 把已收集的载荷 JSON 加密为备份文件字节。头部组装（JSONObject）
     * 与 [encryptBytes] 的字符串拼装同格式、不同形状（org.json 在 JVM
     * 单测里是桩，见 [encryptBytes] 的 KDoc）；盐／IV 生成、KDF、
     * GCM＋AAD＋拼接走共享核 [encryptWithHeader]，只留头部字节构造在本地。 */
    private fun encryptPayload(payloadJson: JSONObject, password: CharArray): ByteArray {
        val payload = payloadJson.toString().toByteArray(Charsets.UTF_8)
        val kdf = kdfForSdk()
        val salt = randomBytes(SALT_BYTES)
        val iv = randomBytes(IV_BYTES)
        val header = JSONObject()
            .put("format", FORMAT)
            .put("version", FORMAT_VERSION)
            .put("createdAt", System.currentTimeMillis())
            .put("kdf", kdf)
            .put("iterations", DEFAULT_ITERATIONS)
            .put("salt", BackupListF14.b64Encode(salt))
            .put("iv", BackupListF14.b64Encode(iv))
        val headerBytes = header.toString().toByteArray(Charsets.UTF_8)
        return requireNotNull(
            encryptWithHeader(headerBytes, payload, password, salt, iv, kdf, DEFAULT_ITERATIONS),
        ) { "key derivation failed" }
    }

    private suspend fun collectPayload(operation: String = "备份"): CollectedPayload {
        val root = JSONObject()
        val guard = BackupChangeGuard()
        // —— SharedPreferences：枚举 shared_prefs 目录全部文件整表导出
        val prefsDir = File(appContext.applicationInfo.dataDir, "shared_prefs")
        val prefsJson = JSONObject()
        var prefsEntries = 0
        val names = prefsDir.listFiles { f -> f.extension == "xml" }
            ?.map { it.nameWithoutExtension }
            ?.sorted()
            .orEmpty()
        for (name in names) {
            val file = File(prefsDir, "$name.xml")
            // 枚举到但读前已消失 = 采集中途被删，整包失败，不静默丢一表。
            if (!file.isFile) throw BackupDataChangedException(operation)
            // 逐文件改动检测（D-M1）：读前取元数据，读后重验，变了即
            // 整个备份失败、不产残包（见 BackupChangeGuard）。
            // WO33 第 1 项：值从磁盘文件解析（PrefsXml），不读
            // SharedPreferences.all——all 是内存，守卫验的是磁盘，
            // 一次 apply() 在读时已改内存、落盘却在重验之后时，旧
            // 读法会把“未来的值”装进包而守卫看不出；磁盘读让值
            // 与守卫验的是同一份字节。文件损坏／形状异常才回落
            // 到 all 内存读（旧行为，见 PrefsXml 的 KDoc）。
            val entries = guard.guard(file, operation) {
                if (!file.isFile) throw BackupDataChangedException(operation)
                val bytes = try {
                    file.readBytes()
                } catch (e: Exception) {
                    // 读到一半文件消失／不可读 = 采集中途被改，按变了处理。
                    throw BackupDataChangedException(operation)
                }
                val all: Map<String, *> = try {
                    PrefsXml.parse(bytes)
                } catch (e: Exception) {
                    Timber.w(e, "prefs xml parse failed ($name), fallback to in-memory read")
                    appContext.getSharedPreferences(name, Context.MODE_PRIVATE).all
                }
                val entries = JSONObject()
                for ((key, value) in all) {
                    if (value == null) continue
                    // F14：剪贴板同步配置的口令键永不进备份（ClipSyncPrefs
                    // 自有规则，与 AI token 同口径）；其余表原样。
                    // 已删功能的旧端点键（含已加密 token）同样永不进备份。
                    if (isBackupExcludedPrefKey(name, key)) continue
                    entries.put(key, encodePrefValue(value))
                }
                entries
            }
            prefsEntries += entries.length()
            prefsJson.put(name, entries)
        }
        // WebDAV 整表照常采集进包（S8）：还原侧按设备本地表整表跳过，
        // 采集侧无脱敏——密码在 prefs 里本就是 Keystore 密文、包又有
        // 口令加密，不再需要剔键＋独立字段迁移通道
        root.put("prefs", prefsJson)

        // —— Room 五表：跨库一致快照（D-M1，上游 SqliteSnapshots 形状）——
        // 另开一条原生 SQLite 连接（RoomSnapshotReader），ATTACH 两库后
        // 在一个事务内读出五张表，事务外 PRAGMA quick_check(1) 校验；
        // 失败即备份失败，不回落旧的 DAO 逐表读（回落会掩盖系统性
        // SQL 错误）。旧实现是两库各一次 Room 事务（库内一致、跨库
        // 可取自不同时点），且与 prefs 之间无统一快照点；新实现里
        // 两库取自同一事务时点，prefs／文件类另由逐文件改动检测兜底
        // （见 BackupChangeGuard）。全局写锁／停写总闸仍无（写盘方
        // 散在数十处，造闸是跨组件架构活，记已知差距）。
        // WO33 第 1 项的缓解（全局写锁未做，原因见本函数末尾的结算
        // 注释）：① prefs 改磁盘读（上）；② 两库的 db 文件与 -wal
        // 文件在快照读前记标记、结算时重验——两库未显式设
        // journalMode，走 Room 默认（WAL 下写先落 -wal，主文件只在
        // checkpoint 时变；非 WAL 下写直接落主文件），两文件都盯
        // 即覆盖两种模式；-shm 只随连接开关变，不盯。③ 采集末尾
        // 一次结算重验（见下），三类源第一次有了统一复核点。
        // 先开库（迁移已跑完）再裸读：裸读旧版库文件会因缺列失败。
        val db = AppDatabase.getInstance(appContext)
        val clipDb = ClipboardDatabase.getInstance(appContext)
        // 拆库迁移本体已随清点 Q2 退场（现行设备早已迁完），采集直接
        // 读新库；原「迁移不成中止备份」的耦合随之解除

        // 遗留超限行先清理（D-S5）：限长前的超限行读出即抛
        // SQLiteBlobTooBigException，备份导出会被一行毒化整包。
        ClipboardManager.sanitizeOversizedOnce(appContext)

        val appDbFile = db.openHelper.writableDatabase.path?.let { File(it) }
            ?: throw BackupException(backupString(R.string.backup_read_db_failed_locate_main))
        val clipDbFile = clipDb.openHelper.writableDatabase.path?.let { File(it) }
            ?: throw BackupException(backupString(R.string.backup_read_db_failed_locate_clip))
        // 结算标记（WO33 第 1 项）：在清理之后、快照读之前取——
        // sanitizeOversizedOnce 自身的写是备份操作的一部分，不计入
        // “采集中途数据变了”；只读快照连接不改 db／-wal 文件
        // （只读恢复只重建 -shm），标记不会被本次读本身触发。
        // -wal 不存在时记 null 标记：采集中途出现即变了。
        guard.markForSettle(appDbFile)
        guard.markForSettle(File(appDbFile.path + "-wal"))
        guard.markForSettle(clipDbFile)
        guard.markForSettle(File(clipDbFile.path + "-wal"))
        val room = RoomSnapshotReader(appDbFile, clipDbFile).read()
        val clipRows = room.clipboard
        val groupRows = room.groups
        val clips = JSONArray()
        // 只导出有效行：历史软删除存量不进备份（删除已改物理删，此为存量兜底）
        for (r in clipRows) {
            val obj = JSONObject()
            for ((key, value) in clipboardRecordBackupFields(r)) obj.put(key, value)
            clips.put(obj)
        }
        root.put("clipboard", clips)

        // 自定义分组（H2-4）：与剪贴板行一起出包，还原时按名称合并、条目 groupId 重映射
        val groups = JSONArray()
        for (g in groupRows) {
            groups.put(
                JSONObject()
                    .put("id", g.id).put("name", g.name)
                    .put("sortOrder", g.sortOrder).put("createdAt", g.createdAt)
            )
        }
        root.put("clipboard_groups", groups)

        val phraseRows = room.phrases
        val preferRows = room.prefers
        val sortingRows = room.sortings
        val phrases = JSONArray()
        for (r in phraseRows) {
            phrases.put(
                JSONObject()
                    .put("id", r.id).put("text", r.text)
                    .put("label", r.label).put("createdAt", r.createdAt)
                    .put("sortOrder", r.sortOrder).put("pinned", r.pinned)
                    .put("shortcut", r.shortcut).put("category", r.category)
                    .put("tags", r.tags).put("variables", r.variables)
                    .put("lastUsedAt", r.lastUsedAt)
            )
        }
        root.put("phrases", phrases)

        val prefers = JSONArray()
        for (r in preferRows) {
            prefers.put(
                JSONObject()
                    .put("text", r.text).put("count", r.count).put("context", "")
                    .put("createdAt", r.createdAt).put("updatedAt", r.updatedAt)
            )
        }
        root.put("candidatePrefers", prefers)

        val sortings = JSONArray()
        for (r in sortingRows) {
            sortings.put(
                JSONObject()
                    .put("key", r.key)
                    .put("candidateIds", JSONArray(r.candidateIds))
            )
        }
        root.put("candidateSortings", sortings)

        // —— AI 七表（WO52 9.1）：经 AiBackupCodec 脱敏后出包——服务商
        // apiToken 一律清空，且 JSON 里**不写 `apiToken` 键**（token
        // 永不进备份文件；对端备份明文存 AI Token 是缺陷，不照搬）。
        // DAO 直读（导出在后台协程内；AI 表在备份窗口内几乎不动，
        // 与 prefs 段同口径，不走 RoomSnapshotReader 的快照读）。
        val aiDb = AppDatabase.getInstance(appContext)
        val aiExport = AiBackupCodec.forExport(
            AiBackupData(
                providers = aiDb.aiProviderDao().getAll(),
                models = aiDb.aiProviderModelDao().getAll(),
                systemPrompts = aiDb.aiSystemPromptDao().getAll(),
                userPrompts = aiDb.aiUserPromptDao().getAll(),
                instructions = aiDb.aiInstructionDao().getAll(),
                conversations = aiDb.aiConversationDao().getAll(),
                messages = aiDb.aiMessageDao().getAll(),
            ),
        )
        val aiProvidersJson = JSONArray()
        for (p in aiExport.providers) {
            val o = JSONObject()
                .put("id", p.id).put("name", p.name).put("type", p.type)
                .put("sort", p.sort).put("isDefault", p.isDefault)
                .put("isEnabled", p.isEnabled).put("isBuiltIn", p.isBuiltIn)
                .put("builtInCanBeDelete", p.builtInCanBeDelete)
                .put("baseURL", p.baseURL).put("apiPath", p.apiPath)
                .put("requestTimeout", p.requestTimeout)
                .put("maxOutputTokens", p.maxOutputTokens)
                .put("contextWindow", p.contextWindow)
            p.temperature?.let { o.put("temperature", it) }
            p.presencePenalty?.let { o.put("presencePenalty", it) }
            p.frequencyPenalty?.let { o.put("frequencyPenalty", it) }
            p.customParametersJSON?.let { o.put("customParametersJSON", it) }
            p.defaultModelId?.let { o.put("defaultModelId", it) }
            aiProvidersJson.put(o)
        }
        root.put("ai_providers", aiProvidersJson)
        val aiModelsJson = JSONArray()
        for (m in aiExport.models) {
            val o = JSONObject()
                .put("id", m.id).put("displayName", m.displayName)
                .put("modelID", m.modelID).put("sort", m.sort)
                .put("isEnabled", m.isEnabled)
            m.providerId?.let { o.put("providerId", it) }
            aiModelsJson.put(o)
        }
        root.put("ai_provider_models", aiModelsJson)
        val aiSysJson = JSONArray()
        for (p in aiExport.systemPrompts) {
            val o = JSONObject()
                .put("id", p.id).put("name", p.name).put("iconName", p.iconName)
                .put("purpose", p.purpose).put("body", p.body)
                .put("sort", p.sort).put("isDefault", p.isDefault)
                .put("isEnabled", p.isEnabled).put("isBuiltIn", p.isBuiltIn)
                .put("builtInCanBeDelete", p.builtInCanBeDelete)
            p.generationOverridesJSON?.let { o.put("generationOverridesJSON", it) }
            aiSysJson.put(o)
        }
        root.put("ai_system_prompts", aiSysJson)
        val aiUserJson = JSONArray()
        for (p in aiExport.userPrompts) {
            aiUserJson.put(
                JSONObject()
                    .put("id", p.id).put("name", p.name).put("iconName", p.iconName)
                    .put("purpose", p.purpose).put("templateBody", p.templateBody)
                    .put("sort", p.sort).put("isDefault", p.isDefault)
                    .put("isEnabled", p.isEnabled).put("isBuiltIn", p.isBuiltIn)
                    .put("builtInCanBeDelete", p.builtInCanBeDelete),
            )
        }
        root.put("ai_user_prompts", aiUserJson)
        val aiInsJson = JSONArray()
        for (i in aiExport.instructions) {
            val o = JSONObject()
                .put("id", i.id).put("name", i.name).put("detail", i.detail)
                .put("sort", i.sort)
            i.systemPromptID?.let { o.put("systemPromptID", it) }
            i.userPromptID?.let { o.put("userPromptID", it) }
            i.providerID?.let { o.put("providerID", it) }
            aiInsJson.put(o)
        }
        root.put("ai_instructions", aiInsJson)
        val aiConvJson = JSONArray()
        for (c in aiExport.conversations) {
            val o = JSONObject()
                .put("id", c.id).put("title", c.title)
                .put("createdAt", c.createdAt).put("updatedAt", c.updatedAt)
                .put("isTitleUserEdited", c.isTitleUserEdited)
            c.systemPromptID?.let { o.put("systemPromptID", it) }
            c.providerID?.let { o.put("providerID", it) }
            c.modelID?.let { o.put("modelID", it) }
            c.snapshotJSON?.let { o.put("snapshotJSON", it) }
            aiConvJson.put(o)
        }
        root.put("ai_conversations", aiConvJson)
        val aiMsgJson = JSONArray()
        for (m in aiExport.messages) {
            val o = JSONObject()
                .put("id", m.id).put("role", m.role).put("status", m.status)
                .put("sequence", m.sequence).put("createdAt", m.createdAt)
                .put("content", m.content).put("tokenEstimate", m.tokenEstimate)
                .put("isSuperseded", m.isSuperseded)
            m.conversationId?.let { o.put("conversationId", it) }
            m.originalInput?.let { o.put("originalInput", it) }
            m.renderedRequest?.let { o.put("renderedRequest", it) }
            m.userPromptName?.let { o.put("userPromptName", it) }
            m.usageJSON?.let { o.put("usageJSON", it) }
            m.errorCategory?.let { o.put("errorCategory", it) }
            m.requestID?.let { o.put("requestID", it) }
            m.regenerationOfID?.let { o.put("regenerationOfID", it) }
            m.configSnapshotJSON?.let { o.put("configSnapshotJSON", it) }
            aiMsgJson.put(o)
        }
        root.put("ai_messages", aiMsgJson)

        // —— 输入统计（2026-10-29 批量第 4 项）：文件型数据不进 prefs
        // 枚举，须显式采集；内容仅计数与时长、无输入内容（InputStats
        // 自身口径）。超 1MB 的异常文件跳过（不阻塞整包备份）。
        // 改动检测（见 BackupChangeGuard）：读前取元数据，读后重验，
        // 变了即整个备份失败、不产残包（统计文件在采集窗口内被改写时
        // 旧实现会无声地导出读到一半的 JSON）。旧实现直接 readBytes
        // 读整文件（统计文件只在写盘方写盘时可能被读到一半）。
        val statsFile = File(appContext.filesDir, "input_stats/stats.json")
        var inputStatsSkip: BackupListF14.SectionSkip? = null
        if (statsFile.isFile) {
            val bytes = guard.guard(statsFile, operation) {
                runCatching { statsFile.readBytes() }.getOrNull()
            }
            if (bytes != null) {
                if (bytes.size <= BackupListF14.MAX_INPUT_STATS_BYTES) {
                    root.put("input_stats_json", String(bytes, Charsets.UTF_8))
                } else {
                    Timber.w("input stats file too large, skipped in backup")
                    inputStatsSkip = BackupListF14.SectionSkip(
                        BackupListF14.SectionSkipReason.OVER_LIMIT,
                        actualBytes = bytes.size.toLong(),
                        limitBytes = BackupListF14.MAX_INPUT_STATS_BYTES.toLong(),
                    )
                }
            }
        }

        // —— 布局主题目录（F14，上游归档格式的外部段对齐）：旧主题
        // 目录 themes/、皮肤库 skin_library/ 与图标主题 icon_themes/ 三目录文件逐项进包
        // （相对路径＋校验和＋base64，见 BackupListF14）；段整体超
        // 8MB 时整段跳过只记日志、不阻塞整包（类 KDoc 口径）。
        // 每文件经 BackupChangeGuard 读（采集中途被改即整包失败）；
        // 采集窗口内新建的主题文件不在结算重枚举内（prefs 有 D-L2
        // 重枚举，主题目录无），属已知残余窗口。
        val themesResult = collectThemeSection(guard, operation)
        if (themesResult.encoded != null) root.put(BackupListF14.THEMES_SECTION, themesResult.encoded)
        // 段完整性随包记录：任一根被跳过即不完整。回滚快照不完整时
        // 不得做 orphan 清理（跳过根的原文件不在快照集里，删即丢数据），
        // 且覆盖判定须报 uncovered。旧包无此字段按不完整处理（保守）。
        root.put("themes_complete", themesResult.skips.isEmpty())

        // —— 用户词库段（B6 a）：逐库 `.userdb.txt` 文本快照；引擎
        // 未就绪／导出失败／超限时只跳过该库、不阻塞整包（跳过明细
        // 进完成报告）。引擎会话是独立会话，不扰动输入法会话。
        val userDbResult = collectUserDbSection()
        if (userDbResult.encoded != null) root.put(BackupListF14.USERDB_SECTION, userDbResult.encoded)
        root.put(
            "userdb_complete",
            userDbResult.skips.isEmpty() && !userDbResult.engineUnavailable,
        )

        // —— 结算重验（WO33 第 1 项，D-M1 残余窗口的缓解）——
        // 采集全部结束、清单附上之前，把本次读过的全部文件（prefs
        // 各表、Room 两库 db＋-wal、统计文件、皮肤库文件）
        // 在同一个点上再验一遍：任一文件自其读前标记之后变了，
        // 即整个备份失败、不产残包。这是三类源第一次有统一复核点，
        // 残余窗口由“整个采集时长”缩到“结算点之后”。
        // 结算点之后才落盘的写不属于本次快照（快照语义上正确排除）；
        // 单源写晚落盘只是合法的更早快照，不撕裂。WO36（D-P2）已把
        // 全仓唯一的真 Room＋prefs 配对写逐个收口，不再留“配对撕裂”
        // 的逃逸情形：PhraseManager.ensureSeeded 改同步 commit()
        // （IO 线程，无 ANR 风险；失败留 seeded=false 自愈），
        // ClipboardManager.setMaxEntries 的 prefs 侧改同步 commit()
        // （小文件；库内裁剪仍异步，备份多带的只是裁剪前合法存量，
        // 下次新增即收敛）。其余配对写不存在（WO34 已核实）。
        // 全局写锁／停写总闸仍未做：写盘方约 130 处 prefs 编辑点
        // （39 处 .edit(＋91 处 edit{}，17＋ 文件）＋157 处 DAO 写
        // 调用（43 文件）＋60 处文件直写（AtomicFiles 16＋
        // writeText／writeBytes 44），无单一收口（190 处
        // getSharedPreferences 直取实例）；造闸须全数改走持锁
        // 写，跨组件架构活，非一批可做。且锁本身有风险：主线程
        // 的设置开关 apply() 会被采集全程阻塞（皮肤段 8MB 时可
        // 达秒级，ANR 线 5 秒）；采集持 Room 快照事务等写锁、写
        // 方持 Room 写事务等闸锁即构成死锁环。彻底消除仍是已知差距。
        // —— 结算点重枚举 prefs 目录（D-L2）：采集中途新建的 prefs
        // 文件不在跟踪表里，reverifyAll 无从比对；新文件出现即整包
        // 失败（与“枚举到但读前消失”的口径对称）。不纳入本次备份：
        // 新文件的内容未经守卫在一致点上验过，收入包会把一次可能
        // 撕裂的读装进快照；失败即 loud 失败，用户重做一次即可。
        // 删文件不走这里：被删的已跟踪文件由 reverifyAll 抓住。
        val newPrefsFiles = newPrefsFilesSince(names.toSet(), prefsDir)
        if (newPrefsFiles.isNotEmpty()) throw BackupDataChangedException(operation)
        guard.reverifyAll(operation)

        // —— 包内清单（D-M1，上游清单 v2 形状）：各源计数／存在标记，
        // 恢复前 [parsePayload] 逐项核对；旧备份无此字段，解析时跳过
        // 校验直接兼容（外层 FORMAT_VERSION 仍为 1，见类 KDoc）。
        // F14：四项标志按载荷实际内容算（见 BackupListF14），此前
        // 三项是占位（剪贴板恒真、语音预设与布局主题恒假）。
        val listFlags = BackupListF14.flagsFor(
            prefsNames = names.toSet(),
            hasInputStats = root.has("input_stats_json"),
            hasThemesSection = root.has(BackupListF14.THEMES_SECTION),
        )
        val manifest = BackupManifest(
            payloadVersion = BackupManifest.CURRENT_PAYLOAD_VERSION,
            counts = manifestCounts(
                prefsFiles = prefsJson.length(),
                prefsEntries = prefsEntries,
                clipboardCount = clipRows.size,
                clipboardGroupsCount = groupRows.size,
                phrasesCount = phraseRows.size,
                prefersCount = preferRows.size,
                sortingsCount = sortingRows.size,
                aiProvidersCount = aiExport.providers.size,
                aiInstructionsCount = aiExport.instructions.size,
                aiConversationsCount = aiExport.conversations.size,
                aiMessagesCount = aiExport.messages.size,
                inputStatsPresent = listFlags.inputStatsPresent,
                clipSyncConfigPresent = listFlags.clipSyncConfigPresent,
                voicePresetsPresent = listFlags.voicePresetsPresent,
                themesDirsPresent = listFlags.themesDirsPresent,
                userdbDictCount = userDbResult.snapshots.size,
            ),
        )
        // —— 完成报告（S24）：四项清单标志是否在内＋超限明细，采集
        // 侧按实际内容算出、随 CreatedBackup 交备份页展示；超限段
        // 不再只记日志（静默丢段的反面参照见对照研究 S24）。
        val report = BackupListF14.buildSectionReport(
            flags = listFlags,
            inputStatsSkip = inputStatsSkip,
            themesSkips = themesResult.skips,
            userDbIncludedCount = userDbResult.snapshots.size,
            userDbSkips = userDbResult.skips,
            userDbEngineUnavailable = userDbResult.engineUnavailable,
        )
        root.put("manifest", manifest.toJsonObject())
        return CollectedPayload(root, report)
    }


    /** F14：三主题目录的根（相对路径前缀 → 磁盘目录）。 */
    private fun themeRoots(): List<Pair<String, File>> = listOf(
        BackupListF14.THEME_ROOT_THEMES to App.themesDir,
        BackupListF14.THEME_ROOT_SKIN_LIBRARY to App.skinLibraryDir,
        // M-I12：图标主题目录同进备份（还原／回滚／孤儿清理共用本表）。
        BackupListF14.THEME_ROOT_ICON_THEMES to IconThemeStore.dir(appContext),
    )

    /** F14：三主题目录下全部文件（相对路径 → 文件），供采集与回滚对账共用；符号链接逃逸出目录的跳过。 */
    private fun listThemeFiles(): List<Pair<String, File>> {
        val out = ArrayList<Pair<String, File>>()
        for ((rootName, dir) in themeRoots()) {
            if (!dir.isDirectory) continue
            val canonicalBase = runCatching { dir.canonicalFile }.getOrNull() ?: continue
            val listed = dir.walkTopDown().filter { it.isFile }.sortedBy { it.path }.toList()
            for (file in listed) {
                val canonical = runCatching { file.canonicalFile }.getOrNull() ?: continue
                if (!canonical.path.startsWith(canonicalBase.path + File.separator)) continue
                val rel = rootName + "/" +
                    file.relativeTo(dir).path.replace(File.separatorChar, '/')
                if (BackupListF14.isSafeThemePath(rel)) out += rel to file
            }
        }
        return out
    }

    /**
     * F14：采集三主题目录为皮肤段字符串；段整体超 8MB 时整段跳过
     * 返回 null 编码＋超限明细（只记日志，不阻塞整包；明细进完成
     * 报告）。每文件经守卫读，采集中途被改或消失即整包失败；
     * 读不到的单个文件同样按变了处理。
     * M-I12 分段：超限按根取舍（整根跳过、其余根照常采集），
     * 跳过明细逐根带根名；段总上限仍为 8MB（整包明文上限同为
     * 8MB，分段不放大总预算）。
     */
    internal data class ThemeSectionResult(
        val encoded: String?,
        val totalBytes: Long,
        val skips: List<BackupListF14.SectionSkip>,
    )

    private fun collectThemeSection(guard: BackupChangeGuard, operation: String): ThemeSectionResult =
        collectThemeSection(guard, operation, listThemeFiles())

    /**
     * 皮肤段采集（文件列表版，供主机单测注入；生产走 [listThemeFiles]）。
     * 单文件超限预判在读文件之前（G5-P3-2）：单文件已超上限即整段
     * 注定超限，不读文件直接返回跳过；读后总量复核仍在（见下）。
     * codec 供主机单测注入 JDK 实现（默认 Android 实现在 JVM 单测里是桩）。
     */
    internal fun collectThemeSection(
        guard: BackupChangeGuard,
        operation: String,
        files: List<Pair<String, File>>,
        codec: Base64Codec = AndroidBase64Codec,
    ): ThemeSectionResult {
        // M-I12 分段：按根分段采集，段总上限仍为 8MB。每根整根取舍：
        // 本根超限（单文件超限、或本根加入后总量超限、或读中途总量
        // 超限）即整根跳过并记明细（带根名），其余根照常采集——旧口径
        // “任一超限即整段丢弃”会让一个超限根拖垮全部皮肤备份。
        val byRoot = files.groupBy { it.first.substringBefore('/') }
        // M-I12：根顺序用常量表，不调 themeRoots()——后者读 App.themesDir／
        // IconThemeStore.dir(appContext)，纯 JVM 单测无 Application 会在
        // App 静态初始化里抛 IllegalStateException（BackupThemeSectionTest
        // 的 ExceptionInInitializerError 即此）；顺序与 themeRoots() 一致。
        val rootOrder = listOf(
            BackupListF14.THEME_ROOT_THEMES,
            BackupListF14.THEME_ROOT_SKIN_LIBRARY,
            BackupListF14.THEME_ROOT_ICON_THEMES,
        )
        val orderedRoots = byRoot.keys.sortedWith(
            compareBy(
                { rootOrder.indexOf(it).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE },
                { it },
            ),
        )
        val themeFiles = ArrayList<BackupListF14.ThemeFile>()
        val skips = ArrayList<BackupListF14.SectionSkip>()
        var total = 0L
        for (rootName in orderedRoots) {
            val rootFiles = byRoot.getValue(rootName)
            // 先查长再读：单文件已超上限即本根注定超限，不读文件直接跳过
            // （皮肤文件最大 256 MiB，整读进内存再判是纯浪费）。
            val overFile = rootFiles.firstOrNull {
                it.second.length() > BackupListF14.MAX_THEMES_BYTES
            }
            if (overFile != null) {
                Timber.w("theme file over 8MB, root skipped without reading: %s", overFile.first)
                skips += BackupListF14.SectionSkip(
                    BackupListF14.SectionSkipReason.OVER_LIMIT,
                    actualBytes = total + overFile.second.length(),
                    limitBytes = BackupListF14.MAX_THEMES_BYTES.toLong(),
                    section = rootName,
                )
                continue
            }
            val rootTotal = rootFiles.sumOf { it.second.length() }
            if (total + rootTotal > BackupListF14.MAX_THEMES_BYTES) {
                Timber.w("theme root over 8MB, skipped in backup: %s", rootName)
                skips += BackupListF14.SectionSkip(
                    BackupListF14.SectionSkipReason.OVER_LIMIT,
                    actualBytes = total + rootTotal,
                    limitBytes = BackupListF14.MAX_THEMES_BYTES.toLong(),
                    section = rootName,
                )
                continue
            }
            val rootStartIndex = themeFiles.size
            val rootStartTotal = total
            var rootOverflow = false
            for ((rel, file) in rootFiles) {
                val bytes = guard.guard(file, operation) {
                    runCatching { file.readBytes() }.getOrNull()
                        ?: throw BackupDataChangedException(operation)
                }
                total += bytes.size
                if (total > BackupListF14.MAX_THEMES_BYTES) {
                    // 读中途总量超限（文件在查长后长大）：整根回退。
                    rootOverflow = true
                    break
                }
                themeFiles += BackupListF14.ThemeFile(rel, bytes)
            }
            if (rootOverflow) {
                themeFiles.subList(rootStartIndex, themeFiles.size).clear()
                total = rootStartTotal
                Timber.w("theme root over 8MB during read, skipped in backup: %s", rootName)
                skips += BackupListF14.SectionSkip(
                    BackupListF14.SectionSkipReason.OVER_LIMIT,
                    actualBytes = total + rootTotal,
                    limitBytes = BackupListF14.MAX_THEMES_BYTES.toLong(),
                    section = rootName,
                )
            }
        }
        // 全根跳过时段不存在（还原口径：无段 = 不碰现皮肤）；有根采到
        // （哪怕空根）时段在场，编码为空字符串。
        val encoded = if (themeFiles.isEmpty() && skips.isNotEmpty()) {
            null
        } else {
            BackupListF14.encodeThemeFiles(themeFiles, codec)
        }
        return ThemeSectionResult(
            encoded = encoded,
            totalBytes = total,
            skips = if (encoded == null && themeFiles.isNotEmpty()) {
                skips + BackupListF14.SectionSkip(BackupListF14.SectionSkipReason.EXPORT_FAILED)
            } else {
                skips
            },
        )
    }

    /**
     * 用户词库采集结果：段字符串（引擎未就绪时为 null，即无段，还原
     * 不碰现词库）＋已采快照＋逐库跳过明细。采集失败永不抛错（调用
     * 方只记跳过），取消除外——取消必须原样上抛，不吞成跳过。
     */
    private data class UserDbCollectResult(
        val encoded: String?,
        val snapshots: List<BackupListF14.UserDbSnapshot>,
        val skips: List<BackupListF14.UserDbSkip>,
        val engineUnavailable: Boolean,
    )

    /**
     * 逐词库导出 `.userdb.txt` 文本快照：独立引擎会话上逐库调 live
     * 导出（直读运行中词库，无需停引擎）；每库先验文件大小再读，
     * 单库超限／合计超限／导出失败只跳过该库。引擎未就绪或整步超时
     * 时整段无段（不在包内留空段，还原按旧备份处理）。
     */
    private suspend fun collectUserDbSection(): UserDbCollectResult {
        val unavailable =
            UserDbCollectResult(null, emptyList(), emptyList(), engineUnavailable = true)
        val sessionName = "backup-userdb"
        return try {
            withTimeoutOrNull(USERDB_SESSION_TIMEOUT_MS) {
                val session = RimeDaemon.createSession(sessionName)
                try {
                    val names = session.runOnReady { getUserDictList() }
                    val snapshots = ArrayList<BackupListF14.UserDbSnapshot>()
                    val skips = ArrayList<BackupListF14.UserDbSkip>()
                    var total = 0L
                    for ((index, dict) in names.withIndex()) {
                        if (!BackupListF14.isSafeUserDbDictName(dict)) {
                            skips += BackupListF14.UserDbSkip(
                                dict, BackupListF14.SectionSkipReason.EXPORT_FAILED,
                            )
                            continue
                        }
                        val tmp = File(appContext.cacheDir, "backup-userdb-$index.txt")
                        try {
                            val count = session.runOnReady {
                                exportUserDictLive(dict, tmp.absolutePath)
                            }
                            if (count < 0 || !tmp.isFile) {
                                skips += BackupListF14.UserDbSkip(
                                    dict, BackupListF14.SectionSkipReason.EXPORT_FAILED,
                                )
                                continue
                            }
                            val bytes = tmp.length()
                            if (bytes > BackupListF14.MAX_USERDB_DICT_BYTES) {
                                skips += BackupListF14.UserDbSkip(
                                    dict, BackupListF14.SectionSkipReason.OVER_LIMIT,
                                    actualBytes = bytes,
                                    limitBytes = BackupListF14.MAX_USERDB_DICT_BYTES.toLong(),
                                )
                                continue
                            }
                            if (total + bytes > BackupListF14.MAX_USERDB_TOTAL_BYTES) {
                                skips += BackupListF14.UserDbSkip(
                                    dict, BackupListF14.SectionSkipReason.OVER_LIMIT,
                                    actualBytes = bytes,
                                    limitBytes = BackupListF14.MAX_USERDB_TOTAL_BYTES.toLong(),
                                )
                                continue
                            }
                            total += bytes
                            snapshots += BackupListF14.UserDbSnapshot(
                                dict, tmp.readText(Charsets.UTF_8),
                            )
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.w(e, "user dict export failed ($dict), skipped in backup")
                            skips += BackupListF14.UserDbSkip(
                                dict, BackupListF14.SectionSkipReason.EXPORT_FAILED,
                            )
                        } finally {
                            runCatching { tmp.delete() }
                        }
                    }
                    UserDbCollectResult(
                        encoded = BackupListF14.encodeUserDbSnapshots(snapshots),
                        snapshots = snapshots,
                        skips = skips,
                        engineUnavailable = false,
                    )
                } finally {
                    runCatching { RimeDaemon.destroySession(sessionName) }
                }
            } ?: unavailable
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "user dict snapshot failed, skipped in backup")
            unavailable
        }
    }

    private fun encodePrefValue(value: Any): JSONObject {
        val obj = JSONObject()
        when (value) {
            is String -> obj.put("t", "s").put("v", value)
            is Int -> obj.put("t", "i").put("v", value)
            is Long -> obj.put("t", "l").put("v", value)
            is Float -> obj.put("t", "f").put("v", value.toDouble())
            is Boolean -> obj.put("t", "b").put("v", value)
            is Set<*> -> obj.put("t", "ss").put("v", JSONArray(value.map { it.toString() }))
            else -> obj.put("t", "s").put("v", value.toString())
        }
        return obj
    }

    // ---------------- 还原 ----------------

    /**
     * 解密并还原。Room 五表合并写回（见类 KDoc 的 D31 口径）。
     * 口令错误/文件损坏/结构非法抛 [BackupException]，且解密与完整
     * 结构解析全部通过后才开始写任何数据（不会半还原）。写入前先采
     * 一份当前状态的内存快照：写入阶段任一步失败都用它整体回滚，
     * 绝不留下新旧混杂的半还原状态。快照落盘的第二层曾随清点 S7
     * 退场（进程被杀的还原中断无自动恢复，用户重导备份即可）；
     * WO28 已推翻该定论——还原前把当前状态快照＋journal 落盘
     * （见 [RestoreJournal]），启动时 AppStartup.recoverInterruptedRestore
     * 对账：完成／尚未写盘即清理，中断则备份页提示用户重导或回滚。
     * 快照是明文 JSON（见 RestoreJournal 的 KDoc：进程死后备份口令
     * 已不在内存，加密快照无法解密；应用沙箱私有权＋云备份排除，
     * 保护级别与现库／prefs 同级）。
     */
    /**
     * 回滚快照内存 token 补丁（L-31）：快照解析后 provider token
     * 已被强制清空，用现库 token 直接 patch（重构整个 ParsedBackup
     * 对象，只用于内存回滚；落盘 journal 快照仍不含 token）。
     * 磁盘回滚路径读 journal 文件，不动，靠 applyPayload 的保留
     * 逻辑兜底。
     */
    private suspend fun patchSnapshotTokens(snapshot: ParsedBackup): ParsedBackup {
        val ai = snapshot.ai ?: return snapshot
        val localProviders = AppDatabase.getInstance(appContext)
            .aiProviderDao().getAll().associateBy { it.id }
        if (localProviders.isEmpty()) return snapshot
        // 快照同走端点门控：快照被篡改改指向时 token 不跟随。
        val patched = ai.copy(
            providers = ai.providers.map { provider ->
                AiBackupCodec.providerForRestore(provider, localProviders[provider.id])
            },
        )
        return ParsedBackup(
            prefs = snapshot.prefs,
            clipboard = snapshot.clipboard,
            clipboardGroups = snapshot.clipboardGroups,
            phrases = snapshot.phrases,
            prefers = snapshot.prefers,
            sortings = snapshot.sortings,
            inputStatsJson = snapshot.inputStatsJson,
            themes = snapshot.themes,
            userdb = snapshot.userdb,
            ai = patched,
            themesComplete = snapshot.themesComplete,
            userdbComplete = snapshot.userdbComplete,
        )
    }

    /**
     * 还原流程主调（解密→解析→快照→合并→写回→回滚兜底）。
     * 返回还原计数报告（孤儿 AI 消息跳过数＋剪贴板截断／去重数）。
     */
    suspend fun restoreBackup(bytes: ByteArray, password: CharArray): RestoreCounts {
        if (!stateTransitionRunning.compareAndSet(false, true)) {
            throw BackupException("备份或还原进行中，请稍后再试")
        }
        try {
            return restoreBackupLocked(bytes, password)
        } finally {
            stateTransitionRunning.set(false)
        }
    }

    private suspend fun restoreBackupLocked(bytes: ByteArray, password: CharArray): RestoreCounts {
        val payload = decryptPayload(bytes, password)
        val parsed = parsePayload(payload)
        // 快照解析结构直接取自当前状态的采集结果——回滚回放是把我们
        // 自己的完整状态写回去；也不再对快照二次解密重解析（省掉一
        // 轮口令派生）。采集本身可能因采集中途数据变了而失败
        // （BackupDataChangedException），此时尚未写任何数据，直接失败。
        val snapshotJson = collectPayload("还原")
        val snapshotParsed = patchSnapshotTokens(parsePayload(snapshotJson.json))
        // 合并语义（D31）：四表先取“当前 ∪ 备份”（当前优先），再整表
        // 写回合并结果——备份后新学的内容保留，备份里有、当前已删的
        // 内容补回来。合并只发生在还原入口这一处，applyPayload 本体
        // 仍是整表替换，因此失败回滚仍用快照原样写回，回滚口径不变。
        val merged = mergeForRestore(snapshotParsed, parsed)
        // 失败还原新建的偏好文件（在备份包里、不在还原前快照里）：
        // 回滚时删掉，否则还原后多出失败还原写入的设置文件（D-M2）。
        // 整表跳过的文件（设备本地表、scheme_dirs）从不被回写，不在此列。
        val rollbackExtraPrefsFiles = (merged.prefs.keys - snapshotParsed.prefs.keys)
            .filter { !isSkippedPrefsFile(it) }.toSet()

        // —— 还原 journal（D-S2，上游 journal 形状）：快照落盘＋
        // STAGING journal 写在一切写盘之前；写盘中途被杀，下次启动
        // 凭 journal 对账（见 reconcileInterruptedRestore）。
        // 顺序：先写快照文件（新 token 名，不与旧快照冲突），再原子
        // 覆盖 journal（AtomicFiles 写失败时旧 journal 原样保留），
        // 最后清掉旧 token 的孤儿快照——旧 journal 只在新 journal
        // 成功落盘后才被取代。
        val journalDir = RestoreJournal.dir(appContext.filesDir)
        val token = UUID.randomUUID().toString()
        val snapshotFile = RestoreJournal.snapshotFile(journalDir, token)
        try {
            AtomicFiles.write(
                snapshotFile,
                snapshotJson.json.toString().toByteArray(Charsets.UTF_8),
            )
        } catch (e: Exception) {
            throw BackupException(backupString(R.string.backup_restore_prepare_snapshot_failed, e.message ?: backupString(R.string.backup_disk_write_failed)))
        }
        val journalEntry = RestoreJournal.Entry(
            token = token,
            phase = RestoreJournal.Phase.STAGING,
            startedAt = System.currentTimeMillis(),
            backupFingerprint = DigestUtil.sha256Hex(bytes),
            snapshotFile = snapshotFile.name,
            completedSections = emptySet(),
        )
        try {
            RestoreJournal.write(journalDir, journalEntry)
        } catch (e: Exception) {
            runCatching { snapshotFile.delete() }
            throw BackupException(backupString(R.string.backup_restore_prepare_journal_failed, e.message ?: backupString(R.string.backup_disk_write_failed)))
        }
        RestoreJournal.sweepOrphanSnapshots(journalDir, token)
        var counts = RestoreCounts()
        try {
            // REPLACING 是强制推进：journal 推进不了就不开始写盘——
            // 没有 journal 兜底的写盘，中断后无从对账。
            RestoreJournal.write(journalDir, journalEntry.copy(phase = RestoreJournal.Phase.REPLACING))
            // 写入与回滚都不可取消：调用方协程被取消（界面销毁等）时
            // 半途而废比继续写完更糟——半还原状态正是快照机制要防的
            withContext(NonCancellable) {
                counts = applyPayload(
                    merged,
                    onSectionStart = { section ->
                        // 段开始标记是强制落盘：journal 写不了就不写该段——
                        // 半写段无标记时回滚覆盖判定会谎报全覆盖。
                        val current = RestoreJournal.read(journalDir)
                            ?: journalEntry.copy(phase = RestoreJournal.Phase.REPLACING)
                        try {
                            RestoreJournal.write(
                                journalDir,
                                current.markSectionStarted(section),
                            )
                        } catch (e: Exception) {
                            throw BackupException(
                                backupString(
                                    R.string.backup_restore_prepare_journal_failed,
                                    e.message ?: backupString(R.string.backup_disk_write_failed),
                                ),
                            )
                        }
                    },
                    onSectionDone = { section ->
                        // 段完成记录是尽力而为：journal 写失败不阻断
                        // 还原本体（开始标记已强制落盘，段仍记在
                        // inProgress 里，覆盖判定按已触碰计，保守不谎报）。
                        // 失败只记日志（失败改 Timber.e 大声上报，不再静默 w）。
                        runCatching {
                            val current = RestoreJournal.read(journalDir)
                                ?: journalEntry.copy(phase = RestoreJournal.Phase.REPLACING)
                            RestoreJournal.write(
                                journalDir,
                                current.markSectionDone(section),
                            )
                        }.onFailure { Timber.e(it, "restore journal progress update failed") }
                    },
                )
            }
            // 成功：先记 COMMITTED（给“写完数据、未及删 journal 就被
            // 杀”的窗口留标记），再删 journal＋快照；COMMITTED 写失败
            // 也不阻断——删 journal 本就是目标，删不掉时 COMMITTED 标
            // 记让启动直接清理、不误报。
            runCatching {
                RestoreJournal.write(
                    journalDir,
                    journalEntry.copy(phase = RestoreJournal.Phase.COMMITTED),
                )
            }
            RestoreJournal.clear(
                journalDir,
                journalEntry.copy(phase = RestoreJournal.Phase.COMMITTED),
            )
        } catch (e: Exception) {
            val replayed = runCatching {
                withContext(NonCancellable) {
                    applyPayload(
                        snapshotParsed,
                        forRollback = true,
                        rollbackExtraPrefsFiles,
                    )
                }
            }.isSuccess
            // 回放成功且快照覆盖全部已触碰段才算回滚成功：部分快照
            // （主题/词库有跳过）回放后仍有段回不来，不得谎报已恢复、
            // 不得清 journal。
            val journalNow = RestoreJournal.read(journalDir)
            val uncovered = if (journalNow == null) {
                emptyList()
            } else {
                uncoveredSectionsForRollback(
                    completedSections = journalNow.completedSections,
                    snapshotHasInputStats = snapshotParsed.inputStatsJson != null,
                    snapshotHasThemes = snapshotParsed.themes != null,
                    snapshotHasUserDb = snapshotParsed.userdb != null,
                    inProgressSections = journalNow.inProgressSections,
                    snapshotThemesComplete = snapshotParsed.themesComplete,
                    snapshotUserDbComplete = snapshotParsed.userdbComplete,
                )
            }
            val rolledBack = replayed && uncovered.isEmpty()
            if (rolledBack) {
                // 内存回滚已把状态恢复到还原前：中断记录不再有意义，
                // 清掉，下次启动不提示。
                RestoreJournal.clear(journalDir, journalEntry)
            }
            // 回滚未成功时 journal 保留（仍是 REPLACING）：下次启动
            // 提示用户重导／回滚，快照仍在、可走磁盘回滚。
            if (e is kotlinx.coroutines.CancellationException) throw e
            throw BackupException(
                if (rolledBack) backupString(R.string.backup_restore_failed_rolled_back, e.message ?: backupString(R.string.backup_unknown_error))
                else backupString(R.string.backup_restore_failed_rollback_failed, e.message ?: backupString(R.string.backup_unknown_error))
            )
        }
        return counts
    }

    // —— 应用级还原执行（不随界面销毁取消） ——

    /** 还原计数报告：孤儿 AI 消息跳过数＋剪贴板超长截断数＋截断后去重数。 */
    data class RestoreCounts(
        val skippedAiMessages: Int = 0,
        val truncatedClipboard: Int = 0,
        val dedupedClipboard: Int = 0,
    )

    /** 还原进度状态：由备份页观察，界面重建（旋转等）不影响执行本体。 */
    sealed interface RestoreState {
        data object Idle : RestoreState
        data object Running : RestoreState
        /** skippedAiMessages：还原时跳过的孤儿 AI 消息条数（L-33）。 */
        data class Done(
            val skippedAiMessages: Int = 0,
            val truncatedClipboard: Int = 0,
            val dedupedClipboard: Int = 0,
        ) : RestoreState
        data class Failed(val message: String) : RestoreState
    }

    private val restoreScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _restoreState =
        kotlinx.coroutines.flow.MutableStateFlow<RestoreState>(RestoreState.Idle)
    val restoreState: kotlinx.coroutines.flow.StateFlow<RestoreState> = _restoreState

    /**
     * 中断的还原（启动对账检出）：备份页据此提示用户重导／回滚。
     * snapshotAvailable=false 时回滚入口禁用，只能重导备份文件。
     */
    data class InterruptedRestoreInfo(
        val token: String,
        val startedAt: Long,
        val completedSections: Set<String>,
        val snapshotAvailable: Boolean,
        val journalCorrupt: Boolean = false,
    )

    private val _interruptedRestore =
        kotlinx.coroutines.flow.MutableStateFlow<InterruptedRestoreInfo?>(null)
    val interruptedRestore: kotlinx.coroutines.flow.StateFlow<InterruptedRestoreInfo?> =
        _interruptedRestore

    /** 还原互斥：check-then-set 靠状态值判断不是原子操作，用 CAS 守门。 */
    private val restoreRunning =
        java.util.concurrent.atomic.AtomicBoolean(false)

    /** 备份采集与还原写盘互斥（还原本体另有 restoreRunning 守启动）。 */
    private val stateTransitionRunning =
        java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * 还原代次（D-M12）：每次 startRestore 自增。延迟杀进程只杀本代次
     * 的还原完成后的进程——600ms 内若用户又发起一次还原（代次已变），
     * 旧的延迟杀进程必须作废，否则会杀掉正在进行的新还原。
     */
    private val restoreGeneration = java.util.concurrent.atomic.AtomicInteger(0)

    /**
     * 在应用级作用域启动还原：旋转/退出备份页都不会取消它（旧实现挂在
     * 界面作用域上，旋转即取消，还原会遭腰斩）。重复启动忽略。
     */
    fun startRestore(bytes: ByteArray, password: CharArray) {
        if (!restoreRunning.compareAndSet(false, true)) {
            password.fill(' ')
            return
        }
        val generation = restoreGeneration.incrementAndGet()
        _restoreState.value = RestoreState.Running
        restoreScope.launch {
            try {
                val counts = restoreBackup(bytes, password)
                _restoreState.value = RestoreState.Done(
                    skippedAiMessages = counts.skippedAiMessages,
                    truncatedClipboard = counts.truncatedClipboard,
                    dedupedClipboard = counts.dedupedClipboard,
                )
                // 正常还原成功：旧的中断记录已随新 journal 被取代／清掉，
                // 提示随之消失。
                _interruptedRestore.value = null
                scheduleProcessRestart(generation)
            } catch (e: Exception) {
                Timber.w(e, "Restore failed")
                _restoreState.value =
                    RestoreState.Failed(e.message ?: backupString(R.string.backup_unknown_error))
                // 失败还原若留下了 REPLACING journal（回滚未成功），
                // 立即刷新中断提示，不必等下次启动才出现。
                reconcileInterruptedRestore()
            } finally {
                password.fill(' ')
                restoreRunning.set(false)
            }
        }
    }

    /**
     * 还原完成后由执行本体安排进程重启，让各处内存缓存整体失效。
     * 旧实现把杀进程挂在备份页的 Done 观察者上：用户中途离开页面
     * 就无人触发，旧缓存继续运行、还可能把旧数据回写覆盖已还原的
     * 结果。延迟 600ms 与旧行为一致（给完成提示留显示时间）。
     * 杀进程前核对代次与还原状态（D-M12）：代次已变（600ms 内又
     * 起一次还原）或正有还原在跑时不杀，双重守门。
     */
    private fun scheduleProcessRestart(generation: Int) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (restoreGeneration.get() == generation && !restoreRunning.get()) {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }, 600)
    }

    /** 备份页消费掉终态后复位，避免下次打开页面重复处理。 */
    fun consumeRestoreState() {
        if (_restoreState.value != RestoreState.Running) {
            _restoreState.value = RestoreState.Idle
        }
    }

    // ---------------- 中断还原对账（D-S2） ----------------

    /**
     * 启动对账（AppStartup.recoverInterruptedRestore 调用）：
     * STAGING／COMMITTED 自动清理（前者尚未写盘，后者已写完）；
     * REPLACING 留 journal，置 [interruptedRestore] 供备份页提示。
     * 启动从不自动回滚（回滚是用户发起的动作）。
     * 自身不抛错：journal 文件不存在即无记录；journal 损坏（文件
     * 在、解析失败）按疑似中断还原处理（D-L1）——快照全部保留、
     * 不清扫，备份页提示用户（回滚不可用，只能重导／忽略），不得
     * 按“无 journal”静默清扫损坏 journal 对应的还原前快照。
     */
    /** 明文回滚快照保留上限：超期自动清理，不无限期留在磁盘。 */
    internal fun isStaleInterruptedRestore(startedAtMs: Long, nowMs: Long): Boolean =
        startedAtMs > 0 && nowMs - startedAtMs > INTERRUPTED_RESTORE_TTL_MS

    fun reconcileInterruptedRestore() {
        val dir = RestoreJournal.dir(appContext.filesDir)
        val entry = runCatching { RestoreJournal.read(dir) }.getOrNull()
        // 超期未处置的中断记录：明文快照到期删除（回滚能力随之失效，
        // 与用户点“忽略”同口径），不让整份明文状态无限期留盘。
        val journalMtime = runCatching {
            RestoreJournal.journalFile(dir).lastModified()
        }.getOrDefault(0L)
        val startedAt = entry?.startedAt ?: journalMtime
        if (isStaleInterruptedRestore(startedAt, System.currentTimeMillis()) &&
            (entry != null || journalMtime > 0)
        ) {
            if (entry != null) RestoreJournal.clear(dir, entry)
            else runCatching { RestoreJournal.journalFile(dir).delete() }
            RestoreJournal.sweepOrphanSnapshots(dir, null)
            _interruptedRestore.value = null
            Timber.w("stale interrupted restore snapshot expired and cleared")
            return
        }
        val journalCorrupt = entry == null && runCatching {
            RestoreJournal.isCorrupt(dir)
        }.getOrDefault(false)
        val action = RestoreJournal.decide(
            entry,
            entry?.let { RestoreJournal.snapshotExists(dir, it) } ?: false,
            journalCorrupt = journalCorrupt,
        )
        when (action) {
            RestoreJournal.RecoveryAction.NONE -> {
                RestoreJournal.sweepOrphanSnapshots(dir, null)
                _interruptedRestore.value = null
            }
            RestoreJournal.RecoveryAction.PROMPT_CORRUPT -> {
                // 损坏 journal 对应的还原前快照无法归属到任一 token，
                // 全部保留、不清扫；损坏文件本身留待下次成功还原覆盖
                // 或用户点“忽略”时删掉。下次启动仍走同一分支，直到
                // 用户处置为止——不静默、不丢失回滚能力。
                _interruptedRestore.value = InterruptedRestoreInfo(
                    token = "",
                    // 横幅按 startedAt 展示日期：损坏 journal 无可信
                    // 的 startedAt，取 journal 文件最后写盘时间。
                    startedAt = RestoreJournal.journalFile(dir).lastModified(),
                    completedSections = emptySet(),
                    snapshotAvailable = false,
                    journalCorrupt = true,
                )
                Timber.e(
                    "Restore journal is corrupt, keeping all snapshots " +
                        "and prompting user (rollback unavailable)",
                )
            }
            RestoreJournal.RecoveryAction.CLEANUP_COMPLETED,
            RestoreJournal.RecoveryAction.CLEANUP_STAGING -> {
                if (entry != null) RestoreJournal.clear(dir, entry)
                RestoreJournal.sweepOrphanSnapshots(dir, null)
                _interruptedRestore.value = null
                Timber.i("Interrupted restore cleaned up: phase=${entry?.phase}")
            }
            RestoreJournal.RecoveryAction.PROMPT_USER -> {
                if (entry != null) {
                    _interruptedRestore.value = InterruptedRestoreInfo(
                        token = entry.token,
                        startedAt = entry.startedAt,
                        completedSections = entry.completedSections,
                        snapshotAvailable = RestoreJournal.snapshotExists(dir, entry),
                    )
                    RestoreJournal.sweepOrphanSnapshots(dir, entry.token)
                    Timber.w(
                        "Interrupted restore detected: token=${entry.token} " +
                            "completed=${entry.completedSections}",
                    )
                }
            }
        }
    }

    /** 用户在备份页点“忽略”：删 journal＋快照，接受当前状态。 */
    fun dismissInterruptedRestore() {
        val dir = RestoreJournal.dir(appContext.filesDir)
        val entry = runCatching { RestoreJournal.read(dir) }.getOrNull()
        if (entry != null) {
            RestoreJournal.clear(dir, entry)
        } else {
            // D-L1：损坏 journal 读不出 entry，clear 无从删文件；用户
            // 已明确点“忽略”，此处删掉损坏的 journal 文件本身，否则
            // 下次启动仍走 PROMPT_CORRUPT、横幅永不消失。
            runCatching { RestoreJournal.journalFile(dir).delete() }
        }
        RestoreJournal.sweepOrphanSnapshots(dir, null)
        _interruptedRestore.value = null
    }

    /** 磁盘回滚结果（见 [startRollbackInterruptedRestore]）。 */
    sealed interface DiskRollbackResult {
        data object NoJournal : DiskRollbackResult
        data object SnapshotMissing : DiskRollbackResult
        data class RolledBack(val uncoveredSections: List<String>) : DiskRollbackResult
        data class Failed(val message: String) : DiskRollbackResult
    }

    /**
     * 从备份页发起磁盘回滚：读 journal＋快照，把还原前状态写回。
     * 与 [startRestore] 同一套应用级执行（restoreRunning 互斥、
     * restoreState 回报、成功后 600ms 杀进程重启）。
     * 回滚覆盖判定：快照里缺段、且 journal 显示该段已被失败还原
     * 写过（含皮肤库已开始未完成的半写段，D-P1）的，列入 uncovered——
     * 回滚成功但 uncovered 非空时按失败报（journal 保留，用户重导
     * 才是正解），不谎报“已恢复”。快照无皮肤段且还原前本就无皮肤时
     * 回滚清掉失败还原新增的孤儿皮肤文件，全覆盖、不列入。
     */
    fun startRollbackInterruptedRestore() {
        if (!restoreRunning.compareAndSet(false, true)) return
        val generation = restoreGeneration.incrementAndGet()
        _restoreState.value = RestoreState.Running
        restoreScope.launch {
            try {
                when (val result = rollbackInterruptedRestore()) {
                    is DiskRollbackResult.RolledBack -> {
                        if (result.uncoveredSections.isEmpty()) {
                            _interruptedRestore.value = null
                            _restoreState.value = RestoreState.Done()
                            scheduleProcessRestart(generation)
                        } else {
                            throw BackupException(
                                backupString(
                                    R.string.backup_rollback_partial,
                                    result.uncoveredSections.joinToString("、") {
                                        sectionDisplayName(it)
                                    },
                                ),
                            )
                        }
                    }
                    DiskRollbackResult.NoJournal -> throw BackupException(backupString(R.string.backup_no_interrupted_restore))
                    DiskRollbackResult.SnapshotMissing ->
                        throw BackupException(backupString(R.string.backup_snapshot_missing))
                    is DiskRollbackResult.Failed -> throw BackupException(result.message)
                }
            } catch (e: Exception) {
                Timber.w(e, "Disk rollback failed")
                _restoreState.value = RestoreState.Failed(e.message ?: backupString(R.string.backup_unknown_error))
            } finally {
                restoreRunning.set(false)
            }
        }
    }

    private suspend fun rollbackInterruptedRestore(): DiskRollbackResult {
        val dir = RestoreJournal.dir(appContext.filesDir)
        val entry = RestoreJournal.read(dir) ?: return DiskRollbackResult.NoJournal
        if (entry.phase != RestoreJournal.Phase.REPLACING) {
            // STAGING/COMMITTED 的 journal 不应走到这里（启动对账已清
            // 理）；撞上即清掉、按无记录处理。
            RestoreJournal.clear(dir, entry)
            return DiskRollbackResult.NoJournal
        }
        if (!RestoreJournal.isValidSnapshotFileName(entry.snapshotFile)) {
            return DiskRollbackResult.SnapshotMissing
        }
        val snapshotFile = File(dir, entry.snapshotFile)
        if (!snapshotFile.isFile) {
            return DiskRollbackResult.SnapshotMissing
        }
        val snapshotJson = try {
            JSONObject(snapshotFile.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            return DiskRollbackResult.Failed(backupString(R.string.backup_snapshot_corrupt, e.message ?: backupString(R.string.backup_read_failed)))
        }
        val snapshotParsed = try {
            parsePayload(snapshotJson)
        } catch (e: Exception) {
            return DiskRollbackResult.Failed(backupString(R.string.backup_snapshot_parse_failed, e.message ?: backupString(R.string.backup_parse_failed)))
        }
        val uncovered = uncoveredSectionsForRollback(
            entry.completedSections,
            snapshotHasInputStats = snapshotParsed.inputStatsJson != null,
            snapshotHasThemes = snapshotParsed.themes != null,
            snapshotHasUserDb = snapshotParsed.userdb != null,
            inProgressSections = entry.inProgressSections,
            snapshotThemesComplete = snapshotParsed.themesComplete,
            snapshotUserDbComplete = snapshotParsed.userdbComplete,
        )
        // 失败还原新建的偏好文件：以当前 shared_prefs 目录为准（磁盘
        // 回滚没有内存里的 merged 目标可比）。
        val rollbackExtraPrefsFiles = currentPrefsFilesNotInSnapshot(snapshotParsed)
        // D-P1：clearSkins 与内存回滚取同一判定（快照无皮肤段且还原前
        // 本就无皮肤 → 快照即空库，清掉失败还原新增的孤儿皮肤文件）；
        // 还原前确有皮肤时绝不清——快照里没有它们可恢复，清了即丢数据。
        return try {
            withContext(NonCancellable) {
                applyPayload(
                    snapshotParsed,
                    forRollback = true,
                    rollbackExtraPrefsFiles = rollbackExtraPrefsFiles,
                )
            }
            // 全覆盖才清 journal；uncovered 非空时 journal 保留，
            // 提示继续存在，用户重导或忽略。
            if (uncovered.isEmpty()) RestoreJournal.clear(dir, entry)
            DiskRollbackResult.RolledBack(uncovered)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            DiskRollbackResult.Failed(backupString(R.string.backup_rollback_failed, e.message ?: backupString(R.string.backup_unknown_error)))
        }
    }

    /** 磁盘回滚用：当前 shared_prefs 里有、快照里没有、且非跳过文件的偏好文件（失败还原新建的）。 */
    private fun currentPrefsFilesNotInSnapshot(snapshotParsed: ParsedBackup): Set<String> {
        val prefsDir = File(appContext.applicationInfo.dataDir, "shared_prefs")
        val live = prefsDir.listFiles { f -> f.extension == "xml" }
            ?.map { it.nameWithoutExtension }?.toSet().orEmpty()
        return (live - snapshotParsed.prefs.keys).filter { !isSkippedPrefsFile(it) }.toSet()
    }

    /**
     * 结算点重枚举（D-L2，纯函数）：shared_prefs 目录当前文件集减去采集
     * 开始时的文件集，即采集中途新建的 prefs 文件。新建文件不在守卫
     * 跟踪表里，[BackupChangeGuard.reverifyAll] 抓不到；调用方见非空
     * 即整包失败。只认 `.xml` 文件，与采集枚举的过滤口径一致。
     */
    internal fun newPrefsFilesSince(initialNames: Set<String>, prefsDir: File): Set<String> {
        val current = prefsDir.listFiles { f -> f.extension == "xml" }
            ?.map { it.nameWithoutExtension }?.toSet().orEmpty()
        return current - initialNames
    }

    /**
     * 磁盘回滚覆盖判定（纯函数）：快照里缺段、且失败还原写过该段的，列入 uncovered。
     * Room 两库与 prefs 在快照里恒有（collectPayload 必写），永不缺段；
     * 输入统计段、皮肤段与用户词库段是条件段，缺段且被写过即 uncovered。
     * “写过”含两类（D-P1）：journal 已记的完成段（completedSections），
     * 与已开始未完成的段（inProgressSections）。
     * 其余段的原子性（输入统计单文件 tmp＋rename）
     * 使“开始过”只可能来自未来才加的段开始标记，统一按写过计亦保守。
     */
    internal fun uncoveredSectionsForRollback(
        completedSections: Set<String>,
        snapshotHasInputStats: Boolean,
        snapshotHasThemes: Boolean = false,
        snapshotHasUserDb: Boolean = false,
        inProgressSections: Set<String> = emptySet(),
        snapshotThemesComplete: Boolean = true,
        snapshotUserDbComplete: Boolean = true,
    ): List<String> {
        val uncovered = ArrayList<String>()
        val touched = { section: String ->
            section in completedSections || section in inProgressSections
        }
        if (touched(RestoreJournal.SECTION_INPUT_STATS) && !snapshotHasInputStats) {
            uncovered += RestoreJournal.SECTION_INPUT_STATS
        }
        // F14：皮肤段是条件段，缺段且被写过即 uncovered（旧快照无段，
        // 失败还原写过的皮肤回滚不回来，只能重导）。
        // 部分快照（有根被跳过）同样 uncovered：被跳过根里被失败还原
        // 覆盖的文件回滚不回来。
        if (touched(RestoreJournal.SECTION_THEMES) &&
            (!snapshotHasThemes || !snapshotThemesComplete)
        ) {
            uncovered += RestoreJournal.SECTION_THEMES
        }
        // B6 a：用户词库段同理——快照无段（旧快照或采集时引擎未就
        // 绪）且失败还原写过词库时，合并导入的词条回滚不回来。
        if (touched(RestoreJournal.SECTION_USERDB) &&
            (!snapshotHasUserDb || !snapshotUserDbComplete)
        ) {
            uncovered += RestoreJournal.SECTION_USERDB
        }
        return uncovered
    }


    private fun sectionDisplayName(section: String): String = when (section) {
        RestoreJournal.SECTION_INPUT_STATS -> backupString(R.string.backup_section_input_stats)
        RestoreJournal.SECTION_THEMES -> backupString(R.string.backup_section_themes)
        RestoreJournal.SECTION_USERDB -> backupString(R.string.backup_section_userdb)
        else -> section
    }

    private fun decryptPayload(bytes: ByteArray, password: CharArray): JSONObject {
        val nl = bytes.indexOf('\n'.code.toByte())
        if (nl <= 0 || nl > MAX_HEADER_BYTES) throw BackupException(backupString(R.string.backup_file_bad_format))
        val headerBytes = bytes.copyOfRange(0, nl)
        val header = try {
            JSONObject(String(headerBytes, Charsets.UTF_8))
        } catch (e: Exception) {
            throw BackupException(backupString(R.string.backup_file_bad_format))
        }
        if (header.optString("format") != FORMAT) throw BackupException(backupString(R.string.backup_not_hime_file))
        if (header.optInt("version", -1) != FORMAT_VERSION) {
            throw BackupException(backupString(R.string.backup_version_unsupported))
        }
        val kdf = header.optString("kdf")
        if (kdf != KDF_SHA256 && kdf != KDF_SHA1) throw BackupException(backupString(R.string.backup_kdf_unsupported))
        // iterations 完全来自文件头，必须钳制：极大值会让 PBKDF2 长时间挂死
        val iterations = header.optInt("iterations", DEFAULT_ITERATIONS)
        if (iterations !in KdfUtil.MIN_ITERATIONS..KdfUtil.MAX_ITERATIONS) {
            throw BackupException(backupString(R.string.backup_kdf_unsupported))
        }
        val salt = BackupListF14.b64Decode(header.optString("salt"))
        val iv = BackupListF14.b64Decode(header.optString("iv"))
        // salt/iv 只判非空会把超大值放进 PBKDF2/GCM 参数：写入侧恒为
        // 32 字节 salt、12 字节 iv（见 SALT_BYTES/IV_BYTES），不符即格式错。
        if (salt == null || iv == null || salt.size != SALT_BYTES || iv.size != IV_BYTES) {
            throw BackupException(backupString(R.string.backup_file_bad_format))
        }
        val key = requireNotNull(
            KdfUtil.deriveKey(password, salt, iterations, kdf, KdfUtil.MIN_ITERATIONS, KdfUtil.MAX_ITERATIONS),
        ) { "key derivation failed" }
        val cipherText = bytes.copyOfRange(nl + 1, bytes.size)
        // 只认带 AAD（头部作附加数据）的现行包：无 AAD 旧包兼容解密已
        // 随清点 D19 退场（997 版为一年前内部版本，存量旧包已清）。
        // GCM 校验失败：口令错误与文件篡改在加密上不可区分，统一提示
        val plain = decryptGcm(key, iv, cipherText, headerBytes)
            ?: throw BackupException(backupString(R.string.backup_password_or_corrupt))
        return try {
            JSONObject(String(plain, Charsets.UTF_8))
        } catch (e: Exception) {
            throw BackupException(backupString(R.string.backup_content_parse_failed))
        }
    }

    private fun decryptGcm(
        key: SecretKeySpec,
        iv: ByteArray,
        cipherText: ByteArray,
        aad: ByteArray?,
    ): ByteArray? = try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null) cipher.updateAAD(aad)
        cipher.doFinal(cipherText)
    } catch (e: Exception) {
        null
    }

    /** 解析完成、等待写入的还原数据（解析阶段零写入） */
    private class ParsedBackup(
        val prefs: Map<String, Map<String, Any>>,
        val clipboard: List<ClipboardRecord>,
        /** 自定义分组（H2-4；旧备份无此段时为空列表，还原不碰现分组） */
        val clipboardGroups: List<ClipboardGroup>,
        val phrases: List<PhraseRecord>,
        val prefers: List<CandidatePrefer>,
        val sortings: List<CandidateSorting>,
        /** 输入统计文件内容（null = 旧备份无此字段，还原时不碰现文件） */
        val inputStatsJson: String?,
        /** 布局主题目录文件（null = 旧备份无此段，还原时不碰现皮肤；空列表 = 备份时库为空，还原不写） */
        val themes: List<BackupListF14.ThemeFile>?,
        /** 用户词库文本快照（null = 旧备份或引擎未就绪无段，还原不碰现词库；空列表 = 备份时无词库，还原不写） */
        val userdb: List<BackupListF14.UserDbSnapshot>?,
        /** AI 七表（null = 旧备份无此段，还原不碰现 AI 表；有段即整表替换，见 applyPayload） */
        val ai: AiBackupData?,
        /** 皮肤段是否完整采集（有根被跳过或旧包无标记时为 false，见 collectPayload）。 */
        val themesComplete: Boolean = false,
        /** 用户词库段是否完整采集（有库被跳过/引擎未就绪/旧包无标记时为 false）。 */
        val userdbComplete: Boolean = false,
    )

    /**
     * 把解密后的 JSON 完整解析为内存对象。任何结构/类型错误抛
     * [BackupException]，此时尚未写入任何数据。
     */
    /** 段在场时类型必须正确：类型错误整包拒绝，不回落空段静默清空。 */
    private fun requireSectionArray(root: JSONObject, name: String): JSONArray? {
        if (!root.has(name)) return null
        return root.optJSONArray(name)
            ?: throw BackupException(backupString(R.string.backup_content_parse_failed))
    }

    private fun requireSectionObject(root: JSONObject, name: String): JSONObject? {
        if (!root.has(name)) return null
        return root.optJSONObject(name)
            ?: throw BackupException(backupString(R.string.backup_content_parse_failed))
    }

    /**
     * 解析上限（防百万小记录/超大字段把库撑爆）：总节点与单字符串
     * 先行校验，段数组再逐项限数；皮肤/词库段是编码字符串另有
     * 8MB 上限，不在此列。超限整包拒绝，此时尚未写任何数据。
     */
    internal fun requirePayloadWithinCaps(root: JSONObject) {
        val sectionCaps = mapOf(
            "clipboard" to 20_000, "clipboard_groups" to 1_000,
            "phrases" to 20_000, "candidatePrefers" to 20_000,
            "candidateSortings" to 20_000, "ai_providers" to 500,
            "ai_provider_models" to 5_000, "ai_system_prompts" to 5_000,
            "ai_user_prompts" to 5_000, "ai_instructions" to 5_000,
            "ai_conversations" to 10_000, "ai_messages" to 100_000,
        )
        for ((name, cap) in sectionCaps) {
            val arr = root.optJSONArray(name) ?: continue
            if (arr.length() > cap) {
                throw BackupException(backupString(R.string.backup_content_parse_failed))
            }
        }
        val prefs = root.optJSONObject("prefs")
        if (prefs != null) {
            if (prefs.length() > 200) {
                throw BackupException(backupString(R.string.backup_content_parse_failed))
            }
            val names = prefs.keys()
            while (names.hasNext()) {
                val entries = prefs.optJSONObject(names.next()) ?: continue
                if (entries.length() > 5_000) {
                    throw BackupException(backupString(R.string.backup_content_parse_failed))
                }
            }
        }
        var nodes = 0
        fun walk(value: Any?, depth: Int) {
            if (++nodes > 500_000 || depth > 32) {
                throw BackupException(backupString(R.string.backup_content_parse_failed))
            }
            when (value) {
                is JSONObject -> {
                    val keys = value.keys()
                    while (keys.hasNext()) walk(value.opt(keys.next()), depth + 1)
                }
                is JSONArray -> for (i in 0 until value.length()) walk(value.opt(i), depth + 1)
                is String -> if (value.length > 1_000_000) {
                    throw BackupException(backupString(R.string.backup_content_parse_failed))
                }
            }
        }
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            // 编码段（皮肤/词库/输入统计）自带上限，跳过通用字符串上限。
            if (key == BackupListF14.THEMES_SECTION || key == BackupListF14.USERDB_SECTION ||
                key == "input_stats_json"
            ) continue
            walk(root.opt(key), 0)
        }
    }

    private fun parsePayload(root: JSONObject): ParsedBackup {
        try {
            requirePayloadWithinCaps(root)
            val prefs = LinkedHashMap<String, Map<String, Any>>()
            val prefsJson = requireSectionObject(root, "prefs") ?: JSONObject()
            val names = prefsJson.keys()
            while (names.hasNext()) {
                val name = names.next()
                // 还原时 name 直接成为 getSharedPreferences 的文件名
                // （shared_prefs/<name>.xml）：含路径分隔符的名字会穿越出
                // shared_prefs 目录写到任意位置，解析阶段先按白名单拒绝。
                // 本应用的 prefs 名均为字母/数字/下划线/点/连字符，兼容不受影响
                if (!isValidPrefsName(name)) {
                    throw BackupException(backupString(R.string.backup_illegal_prefs_name))
                }
                val entries = prefsJson.getJSONObject(name)
                val map = LinkedHashMap<String, Any>()
                val keys = entries.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    // F14：旧备份里已有的剪贴板同步口令键还原时丢弃
                    // （口令永不进备份，与 AI token 同口径）。
                    if (isBackupExcludedPrefKey(name, key)) continue
                    map[key] = parsePrefValue(entries.getJSONObject(key))
                }
                prefs[name] = map
            }
            // WebDAV 整表不在解析段做任何过滤：写入段按设备本地表
            // 整表跳过（见 applyPayload 与 DEVICE_LOCAL_PREFS，S8）——
            // 原脱敏＋本机现值回填五层规则随之退场，旧备份里的
            // webdavPassword 专用字段也不再有人读（忽略即可）

            val clips = requireSectionArray(root, "clipboard") ?: JSONArray()
            val clipList = ArrayList<ClipboardRecord>(clips.length())
            for (i in 0 until clips.length()) {
                val o = clips.getJSONObject(i)
                // 软删行不写回：导出侧只导有效行，此为旧备份/异常包的兜底——
                // 已删除内容还原回库只会重新成为墓碑行，不应复活也不应占位
                if (o.optBoolean("deleted")) continue
                val fields = HashMap<String, Any?>()
                val fieldKeys = o.keys()
                while (fieldKeys.hasNext()) {
                    val key = fieldKeys.next()
                    fields[key] = o.opt(key)
                }
                clipList += clipboardRecordFromBackupFields(fields)
            }

            // 自定义分组（H2-4）：旧备份无此段时为空列表，还原不碰现分组
            val groupList = ArrayList<ClipboardGroup>()
            val groupsJson = requireSectionArray(root, "clipboard_groups") ?: JSONArray()
            for (i in 0 until groupsJson.length()) {
                val o = groupsJson.getJSONObject(i)
                val name = o.optString("name").trim()
                if (name.isEmpty()) continue
                groupList += ClipboardGroup(
                    id = o.optLong("id", 0),
                    name = name.take(ClipboardManager.MAX_GROUP_NAME_LENGTH),
                    sortOrder = o.optLong("sortOrder"),
                    createdAt = o.optLong("createdAt"),
                )
            }

            // 分组主键/名称重复在解析阶段拒绝，不等写库时才冲突。
            if (groupList.map { it.id }.filter { it != 0L }.distinct().size !=
                groupList.count { it.id != 0L } ||
                groupList.map { it.name }.distinct().size != groupList.size
            ) {
                throw BackupException(backupString(R.string.backup_content_parse_failed))
            }

            val phrases = requireSectionArray(root, "phrases") ?: JSONArray()
            val phraseList = ArrayList<PhraseRecord>(phrases.length())
            for (i in 0 until phrases.length()) {
                val o = phrases.getJSONObject(i)
                phraseList += PhraseRecord(
                    id = o.optLong("id", 0),
                    text = o.optString("text"),
                    label = o.optString("label"),
                    createdAt = o.optLong("createdAt"),
                    sortOrder = if (o.has("sortOrder")) o.optLong("sortOrder")
                    else -o.optLong("createdAt"),
                    // 旧备份无此字段，按未置顶还原
                    pinned = o.optBoolean("pinned"),
                    // 旧备份无此字段，按空／0 还原
                    shortcut = o.optString("shortcut"),
                    category = o.optString("category"),
                    tags = o.optString("tags"),
                    variables = o.optString("variables"),
                    lastUsedAt = o.optLong("lastUsedAt"),
                )
            }

            val prefers = requireSectionArray(root, "candidatePrefers") ?: JSONArray()
            val preferList = ArrayList<CandidatePrefer>(prefers.length())
            for (i in 0 until prefers.length()) {
                val o = prefers.getJSONObject(i)
                preferList += CandidatePrefer(
                    text = o.optString("text"),
                    count = o.optInt("count", 1),
                    // 旧备份可能带有输入片段：还原时一律丢弃
                    context = "",
                    createdAt = o.optLong("createdAt"),
                    updatedAt = o.optLong("updatedAt"),
                )
            }

            val sortings = requireSectionArray(root, "candidateSortings") ?: JSONArray()
            val sortingList = ArrayList<CandidateSorting>(sortings.length())
            for (i in 0 until sortings.length()) {
                val o = sortings.getJSONObject(i)
                val ids = requireSectionArray(o, "candidateIds") ?: JSONArray()
                sortingList += CandidateSorting(
                    key = o.optString("key"),
                    candidateIds = (0 until ids.length()).map { ids.optInt(it) },
                )
            }

            // AI 七表（WO52 9.1）：无 ai_providers 段 = 旧备份，还原
            // 不碰现 AI 表；有段即整表替换（空数组 = 备份时表就是空的）。
            // 服务商还原时强制 apiToken = ""（AiBackupCodec 规则：外来
            // 备份带 token 也丢弃，还原后由使用者重新自填）。
            val ai = if (!root.has("ai_providers")) {
                null
            } else {
                val providersJson = requireSectionArray(root, "ai_providers") ?: JSONArray()
                val providerList = ArrayList<AIProvider>(providersJson.length())
                for (i in 0 until providersJson.length()) {
                    val o = providersJson.getJSONObject(i)
                    providerList += AiBackupCodec.providerForRestore(
                        AIProvider(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            type = o.optString("type", "openai"),
                            sort = o.optInt("sort"),
                            isDefault = o.optBoolean("isDefault"),
                            isEnabled = o.optBoolean("isEnabled", true),
                            isBuiltIn = o.optBoolean("isBuiltIn"),
                            builtInCanBeDelete = o.optBoolean("builtInCanBeDelete", true),
                            baseURL = o.optString("baseURL"),
                            apiPath = o.optString("apiPath"),
                            apiToken = "",
                            requestTimeout = o.optDouble("requestTimeout", 60.0),
                            maxOutputTokens = o.optInt("maxOutputTokens"),
                            contextWindow = o.optInt("contextWindow"),
                            temperature = if (o.has("temperature")) o.optDouble("temperature") else null,
                            presencePenalty = if (o.has("presencePenalty")) o.optDouble("presencePenalty") else null,
                            frequencyPenalty = if (o.has("frequencyPenalty")) o.optDouble("frequencyPenalty") else null,
                            customParametersJSON = if (o.has("customParametersJSON")) o.optString("customParametersJSON") else null,
                            defaultModelId = if (o.has("defaultModelId")) o.optString("defaultModelId") else null,
                        ),
                    )
                }
                val modelsJson = requireSectionArray(root, "ai_provider_models") ?: JSONArray()
                val modelList = ArrayList<AIProviderModel>(modelsJson.length())
                for (i in 0 until modelsJson.length()) {
                    val o = modelsJson.getJSONObject(i)
                    modelList += AIProviderModel(
                        id = o.optString("id"),
                        providerId = if (o.has("providerId")) o.optString("providerId") else null,
                        displayName = o.optString("displayName"),
                        modelID = o.optString("modelID"),
                        sort = o.optInt("sort"),
                        isEnabled = o.optBoolean("isEnabled", true),
                    )
                }
                val sysJson = requireSectionArray(root, "ai_system_prompts") ?: JSONArray()
                val sysList = ArrayList<AISystemPrompt>(sysJson.length())
                for (i in 0 until sysJson.length()) {
                    val o = sysJson.getJSONObject(i)
                    sysList += AISystemPrompt(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        iconName = o.optString("iconName"),
                        purpose = o.optString("purpose"),
                        body = o.optString("body"),
                        generationOverridesJSON = if (o.has("generationOverridesJSON")) o.optString("generationOverridesJSON") else null,
                        sort = o.optInt("sort"),
                        isDefault = o.optBoolean("isDefault"),
                        isEnabled = o.optBoolean("isEnabled", true),
                        isBuiltIn = o.optBoolean("isBuiltIn"),
                        builtInCanBeDelete = o.optBoolean("builtInCanBeDelete", true),
                    )
                }
                val userJson = requireSectionArray(root, "ai_user_prompts") ?: JSONArray()
                val userList = ArrayList<AIUserPrompt>(userJson.length())
                for (i in 0 until userJson.length()) {
                    val o = userJson.getJSONObject(i)
                    userList += AIUserPrompt(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        iconName = o.optString("iconName"),
                        purpose = o.optString("purpose"),
                        templateBody = o.optString("templateBody", "{{input}}"),
                        sort = o.optInt("sort"),
                        isDefault = o.optBoolean("isDefault"),
                        isEnabled = o.optBoolean("isEnabled", true),
                        isBuiltIn = o.optBoolean("isBuiltIn"),
                        builtInCanBeDelete = o.optBoolean("builtInCanBeDelete", true),
                    )
                }
                val insJson = requireSectionArray(root, "ai_instructions") ?: JSONArray()
                val insList = ArrayList<AIInstruction>(insJson.length())
                for (i in 0 until insJson.length()) {
                    val o = insJson.getJSONObject(i)
                    insList += AIInstruction(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        detail = o.optString("detail"),
                        systemPromptID = if (o.has("systemPromptID")) o.optString("systemPromptID") else null,
                        userPromptID = if (o.has("userPromptID")) o.optString("userPromptID") else null,
                        providerID = if (o.has("providerID")) o.optString("providerID") else null,
                        sort = o.optInt("sort"),
                    )
                }
                val convJson = requireSectionArray(root, "ai_conversations") ?: JSONArray()
                val convList = ArrayList<AIConversation>(convJson.length())
                for (i in 0 until convJson.length()) {
                    val o = convJson.getJSONObject(i)
                    convList += AIConversation(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        createdAt = o.optLong("createdAt"),
                        updatedAt = o.optLong("updatedAt"),
                        isTitleUserEdited = o.optBoolean("isTitleUserEdited"),
                        systemPromptID = if (o.has("systemPromptID")) o.optString("systemPromptID") else null,
                        providerID = if (o.has("providerID")) o.optString("providerID") else null,
                        modelID = if (o.has("modelID")) o.optString("modelID") else null,
                        snapshotJSON = if (o.has("snapshotJSON")) o.optString("snapshotJSON") else null,
                    )
                }
                val msgJson = requireSectionArray(root, "ai_messages") ?: JSONArray()
                val msgList = ArrayList<AIMessage>(msgJson.length())
                for (i in 0 until msgJson.length()) {
                    val o = msgJson.getJSONObject(i)
                    msgList += AIMessage(
                        id = o.optString("id"),
                        conversationId = if (o.has("conversationId")) o.optString("conversationId") else null,
                        role = o.optString("role"),
                        status = o.optString("status"),
                        sequence = o.optInt("sequence"),
                        createdAt = o.optLong("createdAt"),
                        originalInput = if (o.has("originalInput")) o.optString("originalInput") else null,
                        renderedRequest = if (o.has("renderedRequest")) o.optString("renderedRequest") else null,
                        userPromptName = if (o.has("userPromptName")) o.optString("userPromptName") else null,
                        content = o.optString("content"),
                        tokenEstimate = o.optInt("tokenEstimate"),
                        usageJSON = if (o.has("usageJSON")) o.optString("usageJSON") else null,
                        errorCategory = if (o.has("errorCategory")) o.optString("errorCategory") else null,
                        requestID = if (o.has("requestID")) o.optString("requestID") else null,
                        regenerationOfID = if (o.has("regenerationOfID")) o.optString("regenerationOfID") else null,
                        isSuperseded = o.optBoolean("isSuperseded"),
                        configSnapshotJSON = if (o.has("configSnapshotJSON")) o.optString("configSnapshotJSON") else null,
                    )
                }
                // 服务商主键/唯一名称重复在解析阶段拒绝，避免整表替换时才冲突。
                if (providerList.map { it.id }.filter { it.isNotBlank() }.distinct().size !=
                    providerList.count { it.id.isNotBlank() } ||
                    providerList.map { it.name }.filter { it.isNotBlank() }.distinct().size !=
                    providerList.count { it.name.isNotBlank() }
                ) {
                    throw BackupException(backupString(R.string.backup_content_parse_failed))
                }
                AiBackupData(
                    providers = providerList,
                    models = modelList,
                    systemPrompts = sysList,
                    userPrompts = userList,
                    instructions = insList,
                    conversations = convList,
                    messages = msgList,
                )
            }

            // 包内清单校验（D-M1，payload v2）：清单在场时逐项核对
            // 计数与存在性，任一不符整包判失败（解析阶段拦截，不写
            // 脏数据）；旧备份无清单字段时跳过（兼容 v1）。注意计数
            // 以载荷原始数组长度为准（剪贴板去重前——清单记的是采集
            // 时的原始行数）。
            if (root.has("manifest")) {
                val manifestJson = try {
                    root.getJSONObject("manifest")
                } catch (e: Exception) {
                    throw BackupException(backupString(R.string.backup_manifest_corrupt))
                }
                val manifest = BackupManifest.fromJsonObject(manifestJson)
                    ?: throw BackupException(backupString(R.string.backup_manifest_corrupt))
                if (!isSupportedPayloadVersion(manifest.payloadVersion)) {
                    throw BackupException(backupString(R.string.backup_version_unsupported))
                }
                val mismatches = manifest.validate(countsFromPayload(root))
                if (mismatches.isNotEmpty()) {
                    Timber.w("backup manifest mismatch: ${mismatches.joinToString("; ")}")
                    throw BackupException(backupString(R.string.backup_manifest_mismatch))
                }
            }

            return ParsedBackup(
                prefs = prefs,
                // 剪贴板表 text 唯一（ClipboardDatabase v4 起）：备份内
                // 同 text 多行（旧版本应用层唯一性约定失效时期的产物）
                // 直插会撞唯一索引、整表事务回滚让还原全灭。解析阶段
                // 先按统一口径去重（pinned 优先、timestamp 最新、
                // id 最大，与库内迁移去重一致）
                clipboard = dedupeClipboardByText(
                    normalizeClipboardGroupRefs(
                        clipList,
                        if (root.has("clipboard_groups")) {
                            groupList.mapTo(HashSet()) { it.id }
                        } else {
                            null
                        },
                    ),
                ),
                clipboardGroups = groupList,
                phrases = phraseList,
                prefers = preferList,
                sortings = sortingList,
                // 输入统计文件：有字段时必须是合法 JSON 对象，否则整包判失败
                // （解析阶段拦截，不写脏文件；无字段 = 旧备份，不碰现文件）
                inputStatsJson = if (!root.has("input_stats_json")) {
                    null
                } else {
                    val raw = root.optString("input_stats_json")
                    try {
                        JSONObject(raw)
                    } catch (e: Exception) {
                        throw BackupException(backupString(R.string.backup_input_stats_not_json))
                    }
                    raw
                },
                // 布局主题目录（F14）：有段时逐项验路径／字节数／校验和，
                // 任一不符整包判失败（解析阶段拦截，不写脏文件）；
                // 无段 = 旧备份，不碰现皮肤。
                themes = if (!root.has(BackupListF14.THEMES_SECTION)) {
                    null
                } else {
                    val raw = root.opt(BackupListF14.THEMES_SECTION)
                    if (raw !is String) {
                        throw BackupException(backupString(R.string.backup_content_parse_failed))
                    }
                    BackupListF14.decodeThemeFiles(raw)
                        ?: throw BackupException(backupString(R.string.backup_content_parse_failed))
                },
                // 用户词库段：有段时逐项验词库名／字节数／校验和，
                // 任一不符整包判失败（解析阶段拦截，不写脏数据）；
                // 无段 = 旧备份或引擎未就绪，不碰现词库。
                userdb = if (!root.has(BackupListF14.USERDB_SECTION)) {
                    null
                } else {
                    val raw = root.opt(BackupListF14.USERDB_SECTION)
                    if (raw !is String) {
                        throw BackupException(backupString(R.string.backup_content_parse_failed))
                    }
                    BackupListF14.decodeUserDbSnapshots(raw)
                        ?: throw BackupException(backupString(R.string.backup_content_parse_failed))
                },
                ai = ai,
                themesComplete = root.optBoolean("themes_complete", false),
                userdbComplete = root.optBoolean("userdb_complete", false),
            )
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            throw BackupException(backupString(R.string.backup_content_parse_failed))
        }
    }

    /**
     * 从解密后的载荷 JSON 读实际计数（清单校验用；纯 JSONObject
     * 长度统计，与采集侧 [BackupManifest] 的计数口径逐项对应：
     * prefs 条目数 = 各表对象长度之和，行数 = 原始数组长度）。
     */
    private fun countsFromPayload(root: JSONObject): Map<String, Any> {
        val prefsJson = root.optJSONObject("prefs") ?: JSONObject()
        var prefsEntries = 0
        val prefsNames = HashSet<String>()
        val keys = prefsJson.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            prefsNames += name
            prefsEntries += prefsJson.optJSONObject(name)?.length() ?: 0
        }
        // F14：与采集侧同一口径（见 BackupListF14），清单校验的
        // 实际计数以载荷原始内容为准（口令键等剔除只发生在解析段，
        // 不影响此处；旧备份的清单本就按旧口径计入，与原始内容一致）。
        val listFlags = BackupListF14.flagsFor(
            prefsNames = prefsNames,
            hasInputStats = root.has("input_stats_json"),
            hasThemesSection = root.has(BackupListF14.THEMES_SECTION),
        )
        return manifestCounts(
            prefsFiles = prefsJson.length(),
            prefsEntries = prefsEntries,
            clipboardCount = root.optJSONArray("clipboard")?.length() ?: 0,
            clipboardGroupsCount = root.optJSONArray("clipboard_groups")?.length() ?: 0,
            phrasesCount = root.optJSONArray("phrases")?.length() ?: 0,
            prefersCount = root.optJSONArray("candidatePrefers")?.length() ?: 0,
            sortingsCount = root.optJSONArray("candidateSortings")?.length() ?: 0,
            aiProvidersCount = root.optJSONArray("ai_providers")?.length() ?: 0,
            aiInstructionsCount = root.optJSONArray("ai_instructions")?.length() ?: 0,
            aiConversationsCount = root.optJSONArray("ai_conversations")?.length() ?: 0,
            aiMessagesCount = root.optJSONArray("ai_messages")?.length() ?: 0,
            inputStatsPresent = listFlags.inputStatsPresent,
            clipSyncConfigPresent = listFlags.clipSyncConfigPresent,
            voicePresetsPresent = listFlags.voicePresetsPresent,
            themesDirsPresent = listFlags.themesDirsPresent,
            userdbDictCount = if (!root.has(BackupListF14.USERDB_SECTION)) 0
            else BackupListF14.decodeUserDbSnapshots(
                root.optString(BackupListF14.USERDB_SECTION),
            )?.size ?: 0,
        )
    }

    // prefs 名白名单：字母/数字/点/下划线/连字符，且不许是 "." / ".."
    // 这类纯相对路径段（点本身在字符白名单内，必须单独排除）
    private val PREFS_NAME_PATTERN = Regex("[A-Za-z0-9._-]+")

    private fun isValidPrefsName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." &&
            PREFS_NAME_PATTERN.matches(name)


    /** 严格解析单个 prefs 值：未知类型标签或类型不符直接抛错（解析阶段拦截） */
    private fun parsePrefValue(obj: JSONObject): Any = when (obj.optString("t")) {
        "s" -> obj.getString("v")
        "i" -> obj.getInt("v")
        "l" -> obj.getLong("v")
        "f" -> obj.getDouble("v").toFloat()
        "b" -> obj.getBoolean("v")
        "ss" -> {
            val arr = obj.getJSONArray("v")
            (0 until arr.length()).map { arr.getString(it) }.toSet()
        }
        else -> throw BackupException(backupString(R.string.backup_content_parse_failed))
    }

    /**
     * 判定偏好条目是否属于旧多目录状态残留，命中则不还原。
     * 只有 prefsName 为 scheme_dirs 时为 true——该文件整表已由
     * [isSkippedPrefsFile] 在创建 editor 之前跳过，此处是第二道 guard。
     * 注意：schema_settings 里的分目录键 enabled_schema_ids_<目录>
     * 不是残留，而是现行模型的一部分（SchemaManager.saveEnabledIds 双写
     * 分目录键＋全局镜像键；重置与迁移路径读写初始目录的分目录键），必须
     * 写回。旧实现把分目录键当残留跳过，又因还原先 editor.clear()，
     * 导致已迁移设备还原后各目录自定义顺序丢失、回落目录方案表顺序，
     * 且全局镜像键兜不了底：各目录顺序只存在各自的分目录键里，而
     * scheme_dirs 整表不还原、目标机 current_dir 未必等于备份时目录，
     * 镜像又只含备份时当前目录一家的顺序。
     * （表名取备份载荷里的字面名，不跟随代码常量改名：旧备份里的
     * scheme_dirs 表无论现常量为何值，都必须跳过。）
     */
    internal fun isLegacyMultiDirPref(prefsName: String, key: String): Boolean {
        return prefsName == "scheme_dirs"
    }

    /**
     * 整表跳过回写的文件：设备本地表（见 DEVICE_LOCAL_PREFS）与
     * 现行多目录状态文件 scheme_dirs。调用方必须在循环开头、
     * 创建 editor 之前判断——一旦 editor.clear() 执行，跳过已无意义。
     * （字面名 scheme_dirs，不跟随常量改名，与 isLegacyMultiDirPref 同口径。）
     */
    internal fun isSkippedPrefsFile(name: String): Boolean =
        name in DEVICE_LOCAL_PREFS || name == "scheme_dirs"

    /** 剪贴板行备份投影：全部字段含 F13 四字段（kind/localUri/remoteSource/sourceDevice）。 */
    internal fun clipboardRecordBackupFields(r: ClipboardRecord): Map<String, Any> = linkedMapOf(
        "id" to r.id,
        "text" to r.text,
        "timestamp" to r.timestamp,
        "cloud" to r.cloud,
        "deleted" to r.deleted,
        "deletedAt" to r.deletedAt,
        "pinned" to r.pinned,
        "sortOrder" to r.sortOrder,
        "groupId" to r.groupId,
        "isFavorite" to r.isFavorite,
        "kind" to r.kind,
        "localUri" to r.localUri,
        "remoteSource" to r.remoteSource,
        "sourceDevice" to r.sourceDevice,
    )

    /** 备份投影还原为剪贴板行：旧包缺字段走默认（kind=TEXT、其余空/false）。 */
    internal fun clipboardRecordFromBackupFields(fields: Map<String, Any?>): ClipboardRecord {
        fun long(key: String): Long = (fields[key] as? Number)?.toLong() ?: 0L
        fun bool(key: String): Boolean = fields[key] as? Boolean ?: false
        fun str(key: String): String = fields[key] as? String ?: ""
        val timestamp = long("timestamp")
        return ClipboardRecord(
            id = long("id"),
            text = str("text"),
            timestamp = timestamp,
            cloud = bool("cloud"),
            deleted = bool("deleted"),
            deletedAt = long("deletedAt"),
            pinned = bool("pinned"),
            groupId = long("groupId"),
            isFavorite = bool("isFavorite"),
            // 旧备份无排序序号：用 -timestamp 派生，保持备份内的时间倒序
            sortOrder = if (fields.containsKey("sortOrder")) long("sortOrder") else -timestamp,
            kind = str("kind").takeIf { it.isNotBlank() } ?: "TEXT",
            localUri = str("localUri"),
            remoteSource = bool("remoteSource"),
            sourceDevice = str("sourceDevice"),
        )
    }

    /**
     * 悬空 groupId 回落未分组：分组段在场时，指向不存在分组的行
     * groupId 置 0；无分组段（旧包）时原样保留（合并阶段再重映射）。
     */
    internal fun normalizeClipboardGroupRefs(
        records: List<ClipboardRecord>,
        groupIds: Set<Long>?,
    ): List<ClipboardRecord> {
        if (groupIds == null) return records
        return records.map { r ->
            if (r.groupId != 0L && r.groupId !in groupIds) r.copy(groupId = 0L) else r
        }
    }

    /**
     * 还原一段的执行接缝：写前先记开始（journal inProgress 落盘），
     * 写完再记完成；中途失败/被杀时开始标记留在 journal 里，
     * 回滚覆盖判定据此把半写段算作已触碰。
     */
    internal suspend fun runRestoreSection(
        section: String,
        onSectionStart: ((String) -> Unit)?,
        onSectionDone: ((String) -> Unit)?,
        block: suspend () -> Unit,
    ) {
        onSectionStart?.invoke(section)
        block()
        onSectionDone?.invoke(section)
    }

    /**
     * 还原合并语义（D31）：四表“当前优先、备份补缺”取并集。冲突键
     * 以当前行为准（备份后新学／新改的内容不被备份时点的旧行覆盖）；
     * 只在备份里有的行补进来（备份后删掉的内容还原时回来）。prefs、
     * 输入统计不在此列：prefs 整表覆盖是设置还原的本意，统计只是计数。
     * 分组（H2-4）同口径按名称合并；补入的剪贴板行按分组重映射
     * 改 groupId，当前行 groupId 不动。
     */
    private fun mergeForRestore(current: ParsedBackup, backup: ParsedBackup): ParsedBackup {
        val (mergedGroups, groupRemap) =
            mergeGroupsForRestore(current.clipboardGroups, backup.clipboardGroups)
        val currentTexts = current.clipboard.mapTo(HashSet()) { it.text }
        return ParsedBackup(
            prefs = backup.prefs,
            clipboard = remapBackupRecordGroups(
                mergeClipboardForRestore(current.clipboard, backup.clipboard),
                currentTexts,
                groupRemap,
            ),
            clipboardGroups = mergedGroups,
            phrases = mergePhrasesForRestore(current.phrases, backup.phrases),
            prefers = mergePrefersForRestore(current.prefers, backup.prefers),
            sortings = mergeSortingsForRestore(current.sortings, backup.sortings),
            inputStatsJson = backup.inputStatsJson,
            // 布局主题目录（F14）：合并写回口径（只覆盖同路径文件），
            // 备份段原样透传；缺段（null）时下游 applyPayload 不碰现皮肤。
            themes = backup.themes,
            // 用户词库（B6 a）：合并还原口径（导入只增不减），备份段
            // 原样透传；缺段（null）时下游 applyPayload 不碰现词库。
            userdb = backup.userdb,
            // AI 七表是整表替换口径（备份原样透传；缺段时
            // 为 null，下游 applyPayload 不碰现表）
            ai = backup.ai,
            themesComplete = backup.themesComplete,
            userdbComplete = backup.userdbComplete,
        )
    }

    /**
     * 分组合并（H2-4）：名称是合并键，当前组优先；备份独有的组补进来，
     * id 重排（自增 id 是本机代次，跨设备直插会撞主键——与剪贴板行同理）。
     * @return 合并后的分组表＋备份组 id 到合并后 id 的重映射（id 不变的组不在映射里）。
     */
    internal fun mergeGroupsForRestore(
        current: List<ClipboardGroup>,
        backup: List<ClipboardGroup>,
    ): Pair<List<ClipboardGroup>, Map<Long, Long>> {
        if (backup.isEmpty()) return current to emptyMap()
        val out = current.toMutableList()
        val remap = HashMap<Long, Long>()
        var nextId = (current.maxOfOrNull { it.id } ?: 0L) + 1L
        for (g in backup) {
            val existing = out.firstOrNull { it.name == g.name }
            if (existing != null) {
                // 同名：当前组优先，备份 id 映射到当前组 id
                if (g.id != existing.id) remap[g.id] = existing.id
            } else {
                val newId = nextId++
                out += g.copy(id = newId)
                if (g.id != newId) remap[g.id] = newId
            }
        }
        return out to remap
    }

    /**
     * 补入的剪贴板行按分组重映射（H2-4）：只有备份来源的行（text 不在
     * 当前表里）才改 groupId；当前行 groupId 不动。映射不到的组
     * （备份组在合并表里不存在）回落未分组。
     */
    internal fun remapBackupRecordGroups(
        records: List<ClipboardRecord>,
        currentTexts: Set<String>,
        groupRemap: Map<Long, Long>,
    ): List<ClipboardRecord> {
        if (groupRemap.isEmpty()) return records
        return records.map { r ->
            if (r.text in currentTexts || r.groupId == 0L) r
            else r.copy(groupId = groupRemap[r.groupId] ?: 0L)
        }
    }

    /**
     * 剪贴板合并：text 是唯一键（v4 起唯一索引），当前行优先；备份
     * 独有的行补进来，id 清零重排——自增 id 是本机代次，跨设备还原
     * 时备份 id 可能撞当前行 id，直插会触发主键冲突、整事务回滚。
     */
    internal fun mergeClipboardForRestore(
        current: List<ClipboardRecord>,
        backup: List<ClipboardRecord>,
    ): List<ClipboardRecord> {
        if (backup.isEmpty()) return current
        val seen = current.mapTo(HashSet(current.size + backup.size)) { it.text }
        val out = current.toMutableList()
        for (r in backup) {
            if (seen.add(r.text)) out += r.copy(id = 0)
        }
        return out
    }

    /**
     * 常用语合并：text 上无唯一约束，同文不同 label 是合法的两条，
     * 故合并键取（text, label）；当前行优先，备份独有行补进来，
     * id 清零重排（与剪贴板同理，防跨设备 id 碰撞）。
     */
    internal fun mergePhrasesForRestore(
        current: List<PhraseRecord>,
        backup: List<PhraseRecord>,
    ): List<PhraseRecord> {
        if (backup.isEmpty()) return current
        val seen = current.mapTo(HashSet(current.size + backup.size)) { it.text to it.label }
        val out = current.toMutableList()
        for (r in backup) {
            if (seen.add(r.text to r.label)) out += r.copy(id = 0)
        }
        return out
    }

    /** 选词偏好合并：text 是主键，当前行优先，备份独有行补进来。 */
    internal fun mergePrefersForRestore(
        current: List<CandidatePrefer>,
        backup: List<CandidatePrefer>,
    ): List<CandidatePrefer> {
        if (backup.isEmpty()) return current
        val seen = current.mapTo(HashSet(current.size + backup.size)) { it.text }
        val out = current.toMutableList()
        for (r in backup) {
            if (seen.add(r.text)) out += r
        }
        return out
    }

    /** 候选排序合并：key 是主键，当前行优先，备份独有行补进来。 */
    internal fun mergeSortingsForRestore(
        current: List<CandidateSorting>,
        backup: List<CandidateSorting>,
    ): List<CandidateSorting> {
        if (backup.isEmpty()) return current
        val seen = current.mapTo(HashSet(current.size + backup.size)) { it.key }
        val out = current.toMutableList()
        for (r in backup) {
            if (seen.add(r.key)) out += r
        }
        return out
    }

    /**
     * 写入段：输入已在解析阶段全量校验，此处只做落盘，不再有解析错误。
     * @param forRollback 回滚回放：快照即还原前状态，分组恒整表替换、
     *   失败还原新建的偏好文件删掉；正常还原走合并写回口径，不碰快照里没有的现数据。
     */
    /**
     * 把解析后的备份写回各存储。失败时由调用方用快照回放整体回滚。
     * [onSectionDone]：每写完一段（剪贴板库／主库／prefs／输入统计）
     * 回调一次，供还原 journal 记段进度；条件段
     * （输入统计）只在真实写盘后才回调，跳过的段
     * 不记（见 [uncoveredSectionsForRollback] 的 KDoc）。回滚回放
     * 不传回调（journal 正在被处置，不记进度）。
     */
    /**
     * 将解析后的备份内容写回各存储（主调）。返回还原计数报告
     * （孤儿 AI 消息跳过数＋剪贴板截断／去重数）。
     */
    /**
     * 本机 token 只保留给端点未变的同 id 服务商：备份把 baseURL/apiPath
     * 改指向别处时 token 不跟随，避免密钥被发到备份指定的端点。
     */
    internal fun retainedLocalToken(restored: AIProvider, local: AIProvider?): String =
        AiBackupCodec.retainedToken(restored, local)

    private suspend fun applyPayload(
        parsed: ParsedBackup,
        forRollback: Boolean = false,
        rollbackExtraPrefsFiles: Set<String> = emptySet(),
        onSectionStart: ((String) -> Unit)? = null,
        onSectionDone: ((String) -> Unit)? = null,
    ): RestoreCounts {
        val db = AppDatabase.getInstance(appContext)
        val clipDb = ClipboardDatabase.getInstance(appContext)
        // 跳过的孤儿 AI 消息条数（L-33；AI 段有段时才写，其余为 0）。
        var skippedAiMessages = 0
        // 剪贴板超长截断／去重条数（还原报告用，不再静默截断）。
        var truncatedClipboard = 0
        var dedupedClipboard = 0
        // 拆库迁移本体已随清点 Q2 退场（现行设备早已迁完）：原「迁移
        // 不成中止还原」的耦合随之解除，直接整表替换

        // —— Room 五表：各自单事务内整表替换，中途失败整表回滚
        runRestoreSection(RestoreJournal.SECTION_CLIPBOARD, onSectionStart, onSectionDone) {
            clipDb.withTransaction {
                clipDb.clipboardDao().deleteAllRaw()
                if (parsed.clipboard.isNotEmpty()) {
                    // 还原入口同样限长：旧备份里的超限文本不能把毒化行带回库里。
                    // 截断会新造重复（两条长文前 MAX_TEXT_LENGTH 字相同），
                    // 解析阶段的去重防不住这一格，插入前按同一口径再去重
                    // 一次，避免撞 text 唯一索引整表回滚
                    truncatedClipboard = parsed.clipboard.count {
                        it.text.length > ClipboardManager.MAX_TEXT_LENGTH
                    }
                    val clipped = dedupeClipboardByText(
                        parsed.clipboard.map { r ->
                            if (r.text.length > ClipboardManager.MAX_TEXT_LENGTH) {
                                r.copy(text = r.text.take(ClipboardManager.MAX_TEXT_LENGTH))
                            } else r
                        }
                    )
                    dedupedClipboard = parsed.clipboard.size - clipped.size
                    clipDb.clipboardDao().insertAll(clipped)
                }
                // 自定义分组（H2-4）：与剪贴板行同一事务整表替换；
                // 旧备份无此段时 parsed.clipboardGroups 为空列表，还原
                // 不碰现分组（见 parsePayload）；groupId 已在合并阶段
                // 按合并后的分组表重映射（见 mergeForRestore）。回滚
                // 模式下恒替换：快照里的分组表就是还原前状态，空表即
                // “还原前无分组”，必须把失败还原新建的分组清掉，而
                // 不是只在非空时才替换（D-M2 的分组残留）。
                if (forRollback || parsed.clipboardGroups.isNotEmpty()) {
                    clipDb.clipboardDao().deleteAllGroups()
                    clipDb.clipboardDao().insertGroups(parsed.clipboardGroups)
                }
            }
        }
        runRestoreSection(RestoreJournal.SECTION_APPDB, onSectionStart, onSectionDone) {
            db.withTransaction {
                db.phraseDao().deleteAll()
                if (parsed.phrases.isNotEmpty()) db.phraseDao().insertAll(parsed.phrases)
                db.candidatePreferDao().deleteAll()
                if (parsed.prefers.isNotEmpty()) db.candidatePreferDao().insertAll(parsed.prefers)
                db.candidateSortingDao().deleteAll()
                if (parsed.sortings.isNotEmpty()) db.candidateSortingDao().insertAll(parsed.sortings)
                // —— AI 七表（WO52 9.1）：有段即整表替换（与导出段对应；
                // 旧备份无段时 parsed.ai 为 null，不碰现 AI 表）。同一事务
                // 内先清后写；provider↔model 外键为 DEFERRABLE，提交时才
                // 校验，清／写顺序不限。服务商 token 在解析段已强制清空，
                // 还原无 token 时保留本机 token（L-31：导出文件永不含
                // token，实际效果恒为保留本机；回滚快照经内存补丁带真
                // token 时同样不被空 token 盖回）。
                parsed.ai?.let { ai ->
                    val localProviders = db.aiProviderDao().getAll().associateBy { it.id }
                    db.aiProviderModelDao().deleteAll()
                    db.aiProviderDao().deleteAll()
                    db.aiSystemPromptDao().deleteAll()
                    db.aiUserPromptDao().deleteAll()
                    db.aiInstructionDao().deleteAll()
                    db.aiMessageDao().deleteAll()
                    db.aiConversationDao().deleteAll()
                    if (ai.providers.isNotEmpty()) {
                        db.aiProviderDao().insertAll(
                            ai.providers.map { provider ->
                                provider.copy(
                                    apiToken = provider.apiToken.ifEmpty {
                                        retainedLocalToken(provider, localProviders[provider.id])
                                    },
                                )
                            },
                        )
                    }
                    if (ai.models.isNotEmpty()) db.aiProviderModelDao().insertAll(ai.models)
                    if (ai.systemPrompts.isNotEmpty()) db.aiSystemPromptDao().insertAll(ai.systemPrompts)
                    if (ai.userPrompts.isNotEmpty()) db.aiUserPromptDao().insertAll(ai.userPrompts)
                    if (ai.instructions.isNotEmpty()) db.aiInstructionDao().insertAll(ai.instructions)
                    if (ai.conversations.isNotEmpty()) db.aiConversationDao().insertAll(ai.conversations)
                    // 孤儿消息（L-33）：conversationId 不在恢复会话集内
                    // 的跳过（null conversationId 是合法值，FK 不约束
                    // NULL，保留）；跳过数由调用方提示用户。
                    val (keptMessages, skippedMessages) = filterOrphanMessages(
                        ai.messages,
                        ai.conversations.mapTo(HashSet()) { it.id },
                    )
                    skippedAiMessages = skippedMessages
                    if (keptMessages.isNotEmpty()) db.aiMessageDao().insertAll(keptMessages)
                }
            }
        }

        // —— prefs 整表覆盖（先清后写，与备份时点的一致状态）
        runRestoreSection(RestoreJournal.SECTION_PREFS, onSectionStart, onSectionDone) {
            for ((name, entries) in parsed.prefs) {
                // 整表跳过的文件根本不碰：循环开头 continue，绝不走到
                // 下面的 editor.clear()。scheme_dirs 是现行多目录状态
                // （current_dir / migrated_to_dirs），不是旧残留——先
                // clear 再逐条跳过会把它清空，且回滚回放走同一路径
                // 同样救不回来；与 DEVICE_LOCAL_PREFS 的“整表跳过
                // 不碰”口径一致。
                if (isSkippedPrefsFile(name)) continue
                val editor = appContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
                editor.clear()
                for ((key, value) in entries) {
                    // 还原的皮肤只安装不激活：生效选择键不随备份回来，
                    // 用户走正常激活流程再启用（回滚恢复原状，不在此列）。
                    if (!forRollback && key in SKIN_SELECTION_KEYS) continue
                    // 旧多目录状态文件条目不还原（见 isLegacyMultiDirPref；
                    // scheme_dirs 整表已在循环开头跳过，此处是第二道 guard）。
                    // schema_settings 的分目录键是现行模型，必须写回，
                    // 不再按旧口径跳过。
                    if (isLegacyMultiDirPref(name, key)) continue
                    putPrefValue(editor, key, value)
                }
                // prefs 回写必须同步落盘：随后可能马上重启进程，异步 apply 有丢失窗口；
                // 同步提交失败必须让整个还原判失败（触发快照回滚），只记日志继续
                // 会留下数据库是新数据、偏好是旧数据的混杂状态
                if (!editor.commit()) throw BackupException(backupString(R.string.backup_prefs_write_failed, name))
            }
            if (!forRollback) {
                // 备份里没有对应 prefs 表时本地选择键也要清掉，
                // 否则旧选择会指向刚还原进来的皮肤文件。
                for (name in SKIN_SELECTION_PREFS) {
                    val editor = appContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
                    SKIN_SELECTION_KEYS.forEach { editor.remove(it) }
                    editor.commit()
                }
            }
            // 回滚模式：删掉失败还原新建的偏好文件（D-M2 的偏好残留）。
            // deleteSharedPreferences 同时清内存缓存实例（API 24+，minSdk 24）；
            // 残留的 .bak 一并清掉。
            if (forRollback) {
                val prefsDir = File(appContext.applicationInfo.dataDir, "shared_prefs")
                for (name in rollbackExtraPrefsFiles) {
                    appContext.deleteSharedPreferences(name)
                    File(prefsDir, "$name.xml.bak").delete()
                }
            }
        }

        // 引擎侧候选偏好有内存快照，还原后显式失效，不依赖随后的杀进程重启
        CandidatePreferCache.invalidate()

        // 常用语输入码查询同样有内存缓存（P1-2）：还原直接写 phrase 表、
        // 绕开 PhraseManager 写路径，此处不失效则还原后的常用语在进程
        // 重启前一直按旧表出候选。
        PhraseManager.invalidateShortcutCache()

        // —— 输入统计文件：写回后还原流程末尾重启进程，InputStats
        // 下次启动读回新文件；无字段（旧备份）时不碰现文件。
        // 临时文件＋改名：中途失败不留半截 stats.json（启动侧损坏
        // 本就容错为空，但能不脏就不脏）
        parsed.inputStatsJson?.let { json ->
            runRestoreSection(RestoreJournal.SECTION_INPUT_STATS, onSectionStart, onSectionDone) {
                try {
                    AtomicFiles.write(
                        File(File(appContext.filesDir, "input_stats"), "stats.json"),
                        json.toByteArray(Charsets.UTF_8),
                    )
                } catch (e: java.io.IOException) {
                    throw BackupException(backupString(R.string.backup_input_stats_write_failed))
                }
            }
        }

        // —— 布局主题目录（F14）：有段且非空时合并写回（只覆盖同路径
        // 文件，不删包里没有的现文件）；空段不写；旧备份无段不碰现皮肤。
        // 回滚模式另清掉失败还原新增的孤儿主题文件（快照里没有的相对
        // 路径），与 prefs 的 rollbackExtraPrefsFiles 同口径；快照无段
        // （旧快照）时不碰——无从判定孤儿，见 uncovered 判定。
        parsed.themes?.let { files ->
            if (files.isNotEmpty()) {
                runRestoreSection(RestoreJournal.SECTION_THEMES, onSectionStart, onSectionDone) {
                    writeThemeFiles(files, stripActivation = !forRollback)
                    // M-I13：写盘后立即失效皮肤内存态。进程重启（600ms 后）
                    // 是兜底，但重启前键盘可能已按偏好监听刷新（偏好段先于
                    // 皮肤段写盘），缓存的旧快照／旧包清单会让同 id 新内容
                    // 继续显示旧外观；先失效再让重启兜底。快照失效含
                    // SkinImageStore 世代失效（见 SkinSnapshotFactory）。
                    SkinSnapshotFactory.invalidateAll()
                    ThemeStore.refresh()
                    ThemePackStore.invalidate()
                    // F-24：同上，显式失效登记表缓存——还原直接写盘（含
                    // skins.json），绕过 SkinCatalog.save；600ms 重启窗口内
                    // 的并发读不再读 stale。
                    SkinCatalog.invalidate(App.skinLibraryDir)
                }
            }
            // 部分快照禁 orphan 清理：被跳过根的原文件不在快照集里，
            // 清理会把还原前就存在的文件当孤儿删掉。
            if (forRollback && parsed.themesComplete) {
                clearOrphanThemeFiles(files.map { it.relPath }.toSet())
                SkinCatalog.invalidate(App.skinLibraryDir)
            }
        }

        // —— 用户词库段（B6 a）：有段且非空时逐库导入合并（引擎原生
        // 合并，只增不减；旧备份无段不碰现词库）。回滚不做反合并——
        // 导入只增不减，快照词库重导是无操作，故 forRollback 时跳过
        // 本段（失败还原已并入的词条回滚不回来，见 uncovered 判定）。
        if (!forRollback) {
            parsed.userdb?.let { snapshots ->
                if (snapshots.isNotEmpty()) {
                    runRestoreSection(RestoreJournal.SECTION_USERDB, onSectionStart, onSectionDone) {
                        applyUserDbSnapshots(snapshots)
                    }
                }
            }
        }

        return RestoreCounts(skippedAiMessages, truncatedClipboard, dedupedClipboard)
    }

    /**
     * 用户词库段合并写回：逐库把快照文本落临时文件后调 live 导入
     * （引擎原生合并，只增不减）；大库按行切块逐块导入（见
     * [UserDictManager.importUserDictInChunks]）。任一库返回负数或
     * 引擎会话超时即整段失败抛错（调用方整体回滚；已并入的词条
     * 回滚不回来，见 applyPayload 的回滚注释）。取消原样上抛。
     */
    private suspend fun applyUserDbSnapshots(snapshots: List<BackupListF14.UserDbSnapshot>) {
        val sessionName = "backup-userdb"
        val ok = try {
            withTimeoutOrNull(USERDB_SESSION_TIMEOUT_MS) {
                val session = RimeDaemon.createSession(sessionName)
                try {
                    for ((index, snap) in snapshots.withIndex()) {
                        val tmp = File(appContext.cacheDir, "backup-userdb-restore-$index.txt")
                        try {
                            tmp.writeText(snap.text, Charsets.UTF_8)
                            val imported = UserDictManager.importUserDictInChunks(tmp) { file ->
                                session.runOnReady {
                                    importUserDictLive(snap.dictName, file.absolutePath)
                                }
                            }
                            if (imported < 0) {
                                throw BackupException(
                                    backupString(R.string.backup_userdb_write_failed),
                                )
                            }
                        } finally {
                            runCatching { tmp.delete() }
                        }
                    }
                    true
                } finally {
                    runCatching { RimeDaemon.destroySession(sessionName) }
                }
            } ?: false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "user dict restore failed")
            false
        }
        if (!ok) throw BackupException(backupString(R.string.backup_userdb_write_failed))
    }

    /**
     * F14：皮肤段合并写回。路径已在解析段验过，此处再验一次规范路径
     * （防御解析后被改的 ParsedBackup）；写盘用 AtomicFiles
     * （临时文件＋改名），中途失败不留半截文件。
     */
    /**
     * 还原写入前剥掉 skins.json 的 activated 标记：备份里的皮肤只
     * 安装、不直接成为生效布局（敏感键动作须经正常激活流程）。
     * 回滚写快照时不剥，恢复还原前原状。
     */
    internal fun stripSkinActivation(relPath: String, bytes: ByteArray): ByteArray {
        if (!relPath.endsWith("/skins.json") && relPath != "skins.json") return bytes
        val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull() ?: return bytes
        if (!text.contains("\"activated\"")) return bytes
        return text.replace(Regex("\"activated\"\\s*:\\s*true"), "\"activated\":false")
            .toByteArray(Charsets.UTF_8)
    }

    private fun writeThemeFiles(
        files: List<BackupListF14.ThemeFile>,
        stripActivation: Boolean = false,
    ) {
        for (f in files) {
            if (!BackupListF14.isSafeThemePath(f.relPath)) {
                throw BackupException(backupString(R.string.backup_content_parse_failed))
            }
            val target = themeTargetFile(f.relPath)
                ?: throw BackupException(backupString(R.string.backup_content_parse_failed))
            try {
                target.parentFile?.mkdirs()
                AtomicFiles.write(
                    target,
                    if (stripActivation) stripSkinActivation(f.relPath, f.bytes) else f.bytes,
                )
            } catch (e: java.io.IOException) {
                throw BackupException(backupString(R.string.backup_themes_write_failed))
            }
        }
    }

    /** F14：相对路径 → 磁盘目标文件；规范路径逃逸出三目录的返回 null。 */
    private fun themeTargetFile(relPath: String): File? {
        val rootName = relPath.substringBefore('/')
        val base = themeRoots().firstOrNull { it.first == rootName }?.second ?: return null
        val target = File(base, relPath.substringAfter('/'))
        val canonicalBase = runCatching { base.canonicalFile }.getOrNull() ?: return null
        val canonicalTarget = runCatching { target.canonicalFile }.getOrNull() ?: return null
        if (canonicalTarget == canonicalBase) return null
        if (!canonicalTarget.path.startsWith(canonicalBase.path + File.separator)) return null
        return target
    }

    /** F14：删掉不在快照里的当前主题文件（失败还原新增的孤儿文件）；删失败只记日志，不阻断回滚。 */
    private fun clearOrphanThemeFiles(snapshotPaths: Set<String>) {
        val current = listThemeFiles().map { it.first }.toSet()
        for (rel in BackupListF14.orphanThemePaths(current, snapshotPaths)) {
            val target = themeTargetFile(rel) ?: continue
            runCatching { target.delete() }
                .onFailure { Timber.w(it, "failed to delete orphan theme file ($rel)") }
        }
    }

    private fun putPrefValue(
        editor: android.content.SharedPreferences.Editor,
        key: String,
        value: Any,
    ) {
        when (value) {
            is String -> editor.putString(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Set<*> -> editor.putStringSet(key, value.map { it.toString() }.toSet())
        }
    }

    // ---------------- 加密原语 ----------------

    /**
     * 两套加密头部组装的共享核（C9）：KDF 派生＋GCM 加密（头部字节作
     * AAD：iterations/kdf 等参数被篡改时解密直接失败）＋头部行＋密文
     * 拼接。[encryptPayload]（JSONObject 组头）与 [encryptBytes]
     * （字符串拼头）只保留各自的头部字节构造，其余三段（盐／IV 生成、
     * KDF 选择、派生＋加密＋拼接）不再各写一份。派生失败或加密失败
     * 返回 null，由调用方按各自口径处理（encryptPayload 抛错、
     * encryptBytes 返回 null）。
     */
    private fun encryptWithHeader(
        headerBytes: ByteArray,
        plain: ByteArray,
        password: CharArray,
        salt: ByteArray,
        iv: ByteArray,
        kdf: String,
        iterations: Int,
    ): ByteArray? {
        val key = KdfUtil.deriveKey(
            password, salt, iterations, kdf, KdfUtil.MIN_ITERATIONS, KdfUtil.MAX_ITERATIONS,
        ) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(headerBytes)
            headerBytes + byteArrayOf('\n'.code.toByte()) + cipher.doFinal(plain)
        } catch (e: Exception) {
            null
        }
    }

    /** KDF 选择与两处加密入口同口径：新设备 SHA-256、低版本设备 SHA-1。 */
    private fun kdfForSdk(): String =
        if (Build.VERSION.SDK_INT >= 26) KDF_SHA256 else KDF_SHA1

    private fun randomBytes(size: Int): ByteArray =
        ByteArray(size).also { SecureRandom().nextBytes(it) }

    internal fun validIterations(iterations: Int): Boolean =
        iterations in KdfUtil.MIN_ITERATIONS..KdfUtil.MAX_ITERATIONS

    /**
     * 原始字节载荷的口令加解密（加密清单用）：与 [encryptPayload] /
     * [decryptPayload] 同一套 JSON 头部格式（format/version/createdAt/
     * kdf/iterations/salt/iv，头部字节作 GCM AAD），只差载荷是原始
     * 字节而非 JSONObject。org.json 在 JVM 单测里是桩、minSdk 24 又
     * 无 java.util.Base64，故头部用字符串拼装、base64 走 [BackupListF14]
     * 的共享 [Base64Codec] 接线（生产默认 Android 实现；JVM 单测传
     * JDK 实现）；头部各值只含固定常量、数字与 base64 字符，无需转义。
     * 口令为空、迭代数越界或明文超限返回 null。
     */
    internal fun encryptBytes(
        plain: ByteArray,
        password: CharArray,
        iterations: Int = DEFAULT_ITERATIONS,
        codec: Base64Codec = AndroidBase64Codec,
    ): ByteArray? {
        if (plain.size > MAX_PLAIN_BYTES || !validIterations(iterations) || password.isEmpty()) return null
        val kdf = kdfForSdk()
        val salt = randomBytes(SALT_BYTES)
        val iv = randomBytes(IV_BYTES)
        val header = "{\"format\":\"" + FORMAT + "\",\"version\":" + FORMAT_VERSION +
            ",\"createdAt\":" + System.currentTimeMillis() +
            ",\"kdf\":\"" + kdf + "\",\"iterations\":" + iterations +
            ",\"salt\":\"" + BackupListF14.b64Encode(salt, codec) +
            "\",\"iv\":\"" + BackupListF14.b64Encode(iv, codec) + "\"}"
        val headerBytes = header.toByteArray(Charsets.UTF_8)
        return encryptWithHeader(headerBytes, plain, password, salt, iv, kdf, iterations)
    }

    /** [encryptBytes] 的逆向：任一头部字段非法、口令错误或篡改均返回 null。 */
    internal fun decryptBytes(
        blob: ByteArray,
        password: CharArray,
        codec: Base64Codec = AndroidBase64Codec,
    ): ByteArray? {
        if (password.isEmpty()) return null
        val nl = blob.indexOf('\n'.code.toByte())
        if (nl <= 0 || nl > MAX_HEADER_BYTES) return null
        val headerBytes = blob.copyOfRange(0, nl)
        val header = String(headerBytes, Charsets.UTF_8)
        if (headerStringField(header, "format") != FORMAT) return null
        if (headerLongField(header, "version") != FORMAT_VERSION.toLong()) return null
        val kdf = headerStringField(header, "kdf")
        if (kdf != KDF_SHA256 && kdf != KDF_SHA1) return null
        val iterations = headerLongField(header, "iterations") ?: return null
        if (iterations < KdfUtil.MIN_ITERATIONS || iterations > KdfUtil.MAX_ITERATIONS) return null
        val salt = headerStringField(header, "salt")?.let { BackupListF14.b64Decode(it, codec) }
        val iv = headerStringField(header, "iv")?.let { BackupListF14.b64Decode(it, codec) }
        if (salt == null || iv == null || salt.size != SALT_BYTES || iv.size != IV_BYTES) return null
        val key = KdfUtil.deriveKey(password, salt, iterations.toInt(), kdf, KdfUtil.MIN_ITERATIONS, KdfUtil.MAX_ITERATIONS)
            ?: return null
        return decryptGcm(key, iv, blob.copyOfRange(nl + 1, blob.size), headerBytes)
    }

    // 头部只含固定键：字符串值取 `"key":"..."`、数值取 `"key":123`。
    private fun headerStringField(header: String, key: String): String? {
        val needle = "\"" + key + "\":\""
        val start = header.indexOf(needle)
        if (start < 0) return null
        val valueStart = start + needle.length
        val end = header.indexOf('"', valueStart)
        if (end < 0) return null
        return header.substring(valueStart, end)
    }

    private fun headerLongField(header: String, key: String): Long? {
        val needle = "\"" + key + "\":"
        val start = header.indexOf(needle)
        if (start < 0) return null
        val valueStart = start + needle.length
        var end = valueStart
        while (end < header.length && (header[end].isDigit() || header[end] == '-')) end++
        if (end == valueStart) return null
        return header.substring(valueStart, end).toLongOrNull()
    }
}

/** 备份文件的硬上限：备份只含设置与小型数据库，超过 64MiB 视为异常文件 */
internal const val MAX_BACKUP_BYTES = 64 * 1024 * 1024

/**
 * 带硬上限的流式读取：累计字节一旦超过 [maxBytes] 立即抛错中止，
 * 不会把超大（或恶意）文件先全量读入内存、等读完才被大小检查拦下。
 */
internal fun readBackupBytes(
    input: java.io.InputStream,
    maxBytes: Int = MAX_BACKUP_BYTES,
): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(32 * 1024)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        if (total > maxBytes) throw BackupManager.BackupException("备份文件过大")
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}

/**
 * 孤儿 AI 消息过滤（L-33，纯函数）：conversationId 不在恢复会话
 * id 集内的消息跳过（外键约束会整表回滚）；null conversationId
 * 是合法值（FK 不约束 NULL），保留。返回（保留的消息，跳过条数）。
 */
internal fun filterOrphanMessages(
    messages: List<com.jobeen.hime.data.database.AIMessage>,
    conversationIds: Set<String>,
): Pair<List<com.jobeen.hime.data.database.AIMessage>, Int> {
    val kept = ArrayList<com.jobeen.hime.data.database.AIMessage>(messages.size)
    var skipped = 0
    for (message in messages) {
        val conversationId = message.conversationId
        if (conversationId != null && conversationId !in conversationIds) {
            skipped++
        } else {
            kept += message
        }
    }
    return kept to skipped
}
