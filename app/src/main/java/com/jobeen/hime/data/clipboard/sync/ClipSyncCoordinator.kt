// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import android.content.Context
import android.net.Uri
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.base.util.appScope
import com.jobeen.hime.data.clipboard.sync.ClipKind
import com.jobeen.hime.data.clipboard.sync.ClipSyncItem
import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.ClipCascadeClient
import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.OneClipClient
import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.SyncClipboardClient
import com.jobeen.hime.data.database.ClipboardDatabase
import com.jobeen.hime.data.database.ClipboardRecord
import com.jobeen.hime.data.manager.ClipboardManager
import com.jobeen.hime.data.merge.MergeFeatureGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * F13 跨设备同步协调器（显式触发，不常驻）：
 *
 * - 拉取：按后端取远端条目 → 过滤规则 → 与本地 Room 快照做
 *   [ClipSyncProtocol.diff] → 新条目经 [ClipboardManager.addRemoteEntry]
 *   入库（remoteSource＝1、来源设备＝服务端档案地址）；
 * - 推送：把本地最新一条文本条目推上服务端（SyncClipboard/OneClip；
 *   ClipCascade 走一次 STOMP 会话发送后关闭）；
 * - 未配置服务端时直接返回 [SyncResult.NotConfigured]，不发起任何网络调用；
 *   全部网络错误收敛为 [SyncResult.Failed]，不抛到调用方。
 *
 * 门控：设置页「剪贴板同步」开关（MergeFeatureGate.CLIPBOARD_SYNC）
 * 关时 [syncNow]/[maybeAutoSync]/常驻监听全断，不联网。
 * 快捷同步（[maybeAutoSync]）：仅在用户开启 quick_sync 且已配置时，
 * 在新复制入库后触发一次 [syncNow]；5 秒内节流一次，避免连续复制
 * 打爆服务端。同步本身不在键盘热路径上跑（IO 线程＋显式触发）。
 * OneClip 例外：同步成功后挂常驻 SSE 监听（[startOneClipLiveSync]），
 * 服务端有更新即再拉一次；后端切走时停（[stopOneClipLiveSync]）。
 */
object ClipSyncCoordinator {

    sealed interface SyncResult {
        data object NotConfigured : SyncResult
        data object GateDisabled : SyncResult
        data class Succeeded(
            val pulled: Int,
            val pushed: Int,
            val rejected: Int,
            /** 本轮拉取的附件中服务端未给哈希、只验了尺寸或未校验的数量。 */
            val unverifiedAttachments: Int = 0,
        ) : SyncResult
        data class Failed(val reason: String) : SyncResult
    }

    private val syncMutex = Mutex()
    private val lastAutoSyncAt = AtomicLong(0L)
    private const val AUTO_SYNC_MIN_INTERVAL_MS = 5_000L
    /** B4(a)：历史分页上限（服务端每页约 50 条，20 页即约 1000 条封顶，防失控循环）。 */
    private const val MAX_HISTORY_PAGES = 20
    /** 历史总条数封顶（跨页累计，与 20 页×约 50 条同口径）。 */
    internal const val MAX_HISTORY_RECORDS = 1000
    /** ClipCascade 单会话入站条数封顶（与差分上限同口径）。 */
    internal const val MAX_CASCADE_INBOUND = 256

    /** OneClip SSE 常驻监听（单例）：断开后 5 秒退避重连；后端切走或反配置时退出。 */
    private val liveWatchLock = Any()
    private var liveWatchJob: Job? = null
    private var liveWatchClient: OneClipClient? = null
    private var liveWatchConfigKey: String? = null
    /** SSE 事件合并：同一时刻至多一个排队同步，事件洪泛不堆协程。 */
    private val sseSyncQueued = AtomicBoolean(false)
    private val lastSseSyncAt = AtomicLong(0L)

    private fun configKey(config: ClipSyncServerConfig): String =
        "${config.backend}|${config.serverAddress}|${config.username}|${config.allowPlaintext}"

    /**
     * ClipCascade 入站闸（纯逻辑，供单测）：过滤规则＋会话内去重＋
     * 条数封顶，与拉取路径同一口径；超限/被拒/重复返回 null。
     */
    internal class ClipCascadeInboundGate(
        private val rules: ClipSyncFilterRules,
        private val maxItems: Int = MAX_CASCADE_INBOUND,
    ) {
        private val seenIds = HashSet<String>()
        private var accepted = 0

        @Synchronized
        fun accept(text: String): ClipSyncItem? {
            if (text.isBlank() || accepted >= maxItems) return null
            val item = ClipSyncItem(
                id = "cc" + ClipSyncWire.sha256Hex16(text.toByteArray(Charsets.UTF_8)),
                kind = ClipKind.TEXT,
                text = text,
                sourceDevice = "clipcascade",
            )
            if (!seenIds.add(item.id)) return null
            if (ClipSyncFilter.rejectReason(item, rules) != null) return null
            val filtered = ClipSyncProtocol.filter(item) ?: return null
            accepted++
            return filtered
        }
    }

    fun isConfigured(context: Context): Boolean =
        ClipSyncPrefs.loadConfig(context.applicationContext).isConfigured

    /** 剪贴板同步门控（设置页开关）：关时真同步链全断（手动/自动/常驻监听）。 */
    private fun gateEnabled(): Boolean =
        MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.CLIPBOARD_SYNC)

    /** 新复制入库后的快捷同步钩子（ClipboardManager.addEntry 成功后调用）。 */
    fun maybeAutoSync(context: Context) {
        if (!gateEnabled()) {
            stopOneClipLiveSync()
            return
        }
        val app = context.applicationContext
        if (!ClipSyncPrefs.isQuickSyncEnabled(app)) return
        if (!isConfigured(app)) return
        val now = System.currentTimeMillis()
        if (now - lastAutoSyncAt.get() < AUTO_SYNC_MIN_INTERVAL_MS) return
        lastAutoSyncAt.set(now)
        appScope.launch(Dispatchers.IO) {
            when (val r = syncNow(app)) {
                is SyncResult.Failed -> Timber.w("clipboard quick-sync failed: ${r.reason}")
                else -> Unit
            }
        }
    }

    /** 一次完整同步（拉＋推），调用方在 IO 线程或协程内调用。 */
    suspend fun syncNow(context: Context): SyncResult {
        // 门控关：不读配置、不联网、停常驻监听，如实回报门控关。
        if (!gateEnabled()) {
            stopOneClipLiveSync()
            return SyncResult.GateDisabled
        }
        val app = context.applicationContext
        val config = ClipSyncPrefs.loadConfig(app)
        if (!config.isConfigured) return SyncResult.NotConfigured
        val result = syncMutex.withLock {
            try {
                syncLocked(app, config)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "clipboard sync failed")
                SyncResult.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
        // OneClip 同步成功后挂常驻 SSE 监听：服务端有新剪贴即拉一次；
        // 其余后端不挂（SyncClipboard 靠轮询/手动，ClipCascade 靠会话订阅）。
        if (result is SyncResult.Succeeded && config.backend == ClipSyncBackend.ONE_CLIP) {
            startOneClipLiveSync(app)
        }
        return result
    }

    /**
     * OneClip SSE 常驻监听（精简反向接通，原 [OneClipClient.watchEvents]
     * 写好未调用）：`GET /api/events` 收到更新事件即 [syncNow] 拉一次；
     * 服务端断开或异常后 5 秒退避重连；后端切走或反配置时循环退出。
     * 已在跑时直接返回，不重复挂监听；[stopOneClipLiveSync] 可停。
     */
    fun startOneClipLiveSync(context: Context) {
        if (!gateEnabled()) return
        val app = context.applicationContext
        val currentKey = configKey(ClipSyncPrefs.loadConfig(app))
        synchronized(liveWatchLock) {
            if (liveWatchJob?.isActive == true) {
                if (liveWatchConfigKey == currentKey) return
                // 配置已变：旧监听连的是旧服务器，必须换掉，不能因
                // 已有 job 就让旧服务器继续触发同步。
                liveWatchJob?.cancel()
                liveWatchClient?.stopEvents()
                liveWatchClient = null
            }
            liveWatchConfigKey = currentKey
            liveWatchJob = appScope.launch(Dispatchers.IO) {
                while (isActive) {
                    if (!gateEnabled()) return@launch
                    val config = ClipSyncPrefs.loadConfig(app)
                    if (!config.isConfigured || config.backend != ClipSyncBackend.ONE_CLIP) return@launch
                    if (configKey(config) != currentKey) return@launch
                    val client = OneClipClient(config)
                    synchronized(liveWatchLock) { liveWatchClient = client }
                    try {
                        client.watchEvents {
                            // 配置中途变更/清空：旧服务器事件不再触发同步。
                            val nowConfig = ClipSyncPrefs.loadConfig(app)
                            if (!nowConfig.isConfigured ||
                                configKey(nowConfig) != currentKey
                            ) {
                                stopOneClipLiveSync()
                                return@watchEvents
                            }
                            // 合并＋节流：洪泛事件至多排一个延迟同步，
                            // 且与快捷同步同 5 秒最小间隔。
                            if (sseSyncQueued.compareAndSet(false, true)) {
                                appScope.launch(Dispatchers.IO) {
                                    try {
                                        val wait = AUTO_SYNC_MIN_INTERVAL_MS -
                                            (System.currentTimeMillis() - lastSseSyncAt.get())
                                        if (wait > 0) delay(wait)
                                        lastSseSyncAt.set(System.currentTimeMillis())
                                        syncNow(app)
                                    } finally {
                                        sseSyncQueued.set(false)
                                    }
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "oneclip live sync interrupted")
                    } finally {
                        synchronized(liveWatchLock) {
                            if (liveWatchClient === client) liveWatchClient = null
                        }
                    }
                    delay(5_000)
                }
            }
        }
    }

    /** 停 OneClip SSE 常驻监听（后端切走时由设置页调用；下次同步成功再挂）。 */
    fun stopOneClipLiveSync() {
        synchronized(liveWatchLock) {
            liveWatchJob?.cancel()
            liveWatchJob = null
            liveWatchClient?.stopEvents()
            liveWatchClient = null
            liveWatchConfigKey = null
        }
    }

    private suspend fun syncLocked(app: Context, config: ClipSyncServerConfig): SyncResult {
        val rules = ClipSyncPrefs.loadFilterRules(app)
        val local = loadLocalItems(app)
        val remote = pullRemote(app, config, ClipSyncPrefs.lastRevision(app))
        val filtered = ClipSyncFilter.applyRules(remote.items, rules)
        val incoming = ClipSyncProtocol.diff(local, filtered.accepted)
        var pulled = 0
        for (item in incoming) {
            if (ClipboardManager.addRemoteEntry(app, item)) pulled++
        }
        val pushed = pushLocal(app, config, local, remote.revision)
        ClipSyncPrefs.recordSync(app, System.currentTimeMillis(), remote.revision)
        if (remote.historyCursor != null) {
            ClipSyncPrefs.recordHistoryCursor(app, remote.historyCursor)
        }
        return SyncResult.Succeeded(
            pulled, pushed, filtered.rejected.size, remote.unverifiedAttachments,
        )
    }

    private data class RemoteSnapshot(
        val items: List<ClipSyncItem>,
        val revision: String?,
        val historyCursor: String? = null,
        val unverifiedAttachments: Int = 0,
    )

    private suspend fun pullRemote(
        app: Context,
        config: ClipSyncServerConfig,
        lastRevision: String?,
    ): RemoteSnapshot = withContext(Dispatchers.IO) {
        when (config.backend) {
            ClipSyncBackend.SYNC_CLIPBOARD -> {
                val client = SyncClipboardClient(config)
                // B4(a)：历史分页拉取——modifiedAfter 游标只拉更新部分，
                // seenIds 跨页去重、已删跳过（见 ClipSyncWire.mergeHistoryRecords）；
                // 服务端无历史接口（404/405）或首轮异常时回落到只拉最新一条。
                val cursor = ClipSyncPrefs.lastHistoryCursor(app)
                val seenIds = LinkedHashSet<String>()
                val historyItems = ArrayList<ClipSyncItem>()
                var newCursor: String? = null
                // 任一页拉取失败（网络/鉴权/解析）整轮中止：已拉部分
                // 不得当完整结果、游标不得推进（未拉旧页会因
                // modifiedAfter 永远漏拉）。仅 404/405（接口不存在，
                // queryHistoryPage 返回 null）回落 current。
                val historyPages = fetchHistoryPages(MAX_HISTORY_PAGES) { page ->
                    client.queryHistoryPage(page, cursor)
                }
                val historySupported = historyPages != null
                for (pageRecords in historyPages.orEmpty()) {
                    val merged = ClipSyncWire.mergeHistoryRecords(pageRecords)
                    if (merged.maxLastModified != null &&
                        (newCursor == null || ClipSyncWire.compareModified(merged.maxLastModified, newCursor) > 0)
                    ) {
                        newCursor = merged.maxLastModified
                    }
                    for (record in merged.records) {
                        // B5(a)：历史接口无文件引用，图片/文件行下不到本体，
                        // 不展示（最新附件走 current，带 hasData/dataName）。
                        if (record.type.equals("image", ignoreCase = true) ||
                            record.type.equals("file", ignoreCase = true)
                        ) {
                            continue
                        }
                        val item = ClipSyncItem(
                            id = record.hash.ifEmpty {
                                "h" + ClipSyncWire.sha256Hex16(record.text.toByteArray(Charsets.UTF_8))
                            },
                            kind = ClipSyncPrefs.kindOf(record.text),
                            text = record.text,
                            sourceDevice = "syncclipboard",
                            version = record.version,
                        )
                        if (seenIds.add(item.id)) historyItems.add(item)
                    }
                }
                if (historySupported) {
                    // current 拉取失败整轮中止，不拿历史部分冒充完整结果推进游标。
                    val current = client.fetchCurrent(lastRevision)
                    val revision = current.revision ?: lastRevision
                    val (currentItem, unverified) = current.item?.let { item ->
                        resolveCurrentAttachment(app, client, item)
                    } ?: (null to false)
                    val currentItems = currentItem?.let { listOf(it) }.orEmpty()
                    val merged = (historyItems + currentItems).distinctBy { it.id }
                    return@withContext RemoteSnapshot(
                        merged, revision, newCursor,
                        unverifiedAttachments = if (unverified) 1 else 0,
                    )
                }
                val current = client.fetchCurrent(lastRevision)
                val (item, unverified) = current.item?.let { item ->
                    resolveCurrentAttachment(app, client, item)
                } ?: (null to false)
                val items = item?.let { listOf(it) }.orEmpty()
                RemoteSnapshot(
                    items, current.revision,
                    unverifiedAttachments = if (unverified) 1 else 0,
                )
            }
            ClipSyncBackend.ONE_CLIP -> {
                val client = OneClipClient(config)
                val current = client.fetchCurrent()
                val (item, unverified) = current?.let { item ->
                    resolveOneClipCurrent(app, client, item)
                } ?: (null to false)
                val items = item?.let { listOf(it) }.orEmpty()
                RemoteSnapshot(
                    items, current?.hash?.takeIf { it.isNotEmpty() },
                    unverifiedAttachments = if (unverified) 1 else 0,
                )
            }
            ClipSyncBackend.CLIP_CASCADE -> {
                // ClipCascade 是推送型协议：拉取靠 WebSocket 订阅回调，本次
                // 一次性同步只做推送；远端条目由会话内的回调另外入库。
                RemoteSnapshot(emptyList(), lastRevision)
            }
        }
    }

    private suspend fun pushLocal(
        app: Context,
        config: ClipSyncServerConfig,
        local: List<ClipSyncItem>,
        remoteRevision: String?,
    ): Int {
        val rules = ClipSyncPrefs.loadFilterRules(app)
        // 推送候选：只推本机文本／链接；远端拉回的条目不重推（防回环），
        // 再过一遍过滤规则＋敏感检查（敏感内容不上传）。
        val latest = ClipSyncFilter.applyRules(
            local.filter {
                (it.kind == ClipKind.TEXT || it.kind == ClipKind.LINK) && it.sourceDevice.isEmpty()
            },
            rules,
            checkSensitive = true,
        ).accepted.maxByOrNull { it.version } ?: return 0
        return when (config.backend) {
            ClipSyncBackend.SYNC_CLIPBOARD -> {
                val client = SyncClipboardClient(config)
                val item = ClipSyncWire.SyncClipboardItem(
                    id = latest.id,
                    type = "Text",
                    text = latest.text,
                    hash = ClipSyncWire.sha256Hex16(latest.text.toByteArray(Charsets.UTF_8)),
                    hasData = false,
                    dataName = "",
                    size = latest.text.toByteArray(Charsets.UTF_8).size.toLong(),
                )
                try {
                    // 拉取失败整轮中止、绝不盲推；确认为空（404）才无
                    // If-Match 推送。412 即远端在拉取后又被另一设备改过：
                    // 让远端新写者胜出（本机条目下次同步先拉取合并后再推）。
                    pushSyncClipboardText(
                        latestText = latest.text,
                        fetchCurrent = { client.fetchCurrent(remoteRevision) },
                        putCurrent = { revision -> client.putCurrent(item, revision) },
                    )
                } catch (e: SyncClipboardClient.PreconditionFailedException) {
                    Timber.w("clipboard push skipped after 412: remote changed since fetch")
                    0
                }
            }
            ClipSyncBackend.ONE_CLIP -> {
                val client = OneClipClient(config)
                // 拉取失败整轮中止、绝不盲推；404 确认为空才推送。
                pushOneClipText(
                    latestText = latest.text,
                    fetchCurrent = { client.fetchCurrent() },
                    uploadText = { client.uploadText(it) },
                )
            }
            ClipSyncBackend.CLIP_CASCADE -> {
                val client = ClipCascadeClient(config)
                val inbound = ClipCascadeInboundGate(rules)
                try {
                    client.connect { payload ->
                        if (payload.type == "text") {
                            val item = inbound.accept(payload.payload)
                            if (item != null) {
                                appScope.launch(Dispatchers.IO) {
                                    ClipboardManager.addRemoteEntry(app, item)
                                }
                            }
                        }
                    }
                    client.sendClip(
                        ClipSyncWire.ClipCascadePayload(payload = latest.text, type = "text"),
                    )
                    1
                } finally {
                    client.close()
                }
            }
        }
    }

    /**
     * B5(a) 附件推送（监听 uri 分支调用）：uri → 流式 staging（32 MiB 硬上限）
     * → 按后端上传本体。SyncClipboard：PUT `file/<name>` ＋ PUT JSON 档案
     * （type 按 MIME 分 Image/File，hasData=true，SHA-256 内容哈希）；
     * OneClip：`POST /api/upload-image`（Base64；OneClip 不支持 file 类型，
     * 文件行不推）；ClipCascade：STOMP 帧（image / file_eager）。
     * 本地历史不存图片行：本函数只上传，不进 Room。
     */
    suspend fun pushAttachment(app: Context, uri: Uri): Boolean {
        // 与 syncNow 同门控：剪贴板同步关时附件也不得上传。
        if (!gateEnabled()) return false
        val context = app.applicationContext
        val config = ClipSyncPrefs.loadConfig(context)
        if (!config.isConfigured || !ClipSyncPrefs.isAttachmentSyncEnabled(context)) return false
        return runCatching {
            val staged = ClipAttachmentTransfer.stageContentUri(
                context.contentResolver, uri, context.cacheDir,
            ) ?: return false
            // 用户过滤规则同样适用：禁用后缀、文件体积上限。
            val rules = ClipSyncPrefs.loadFilterRules(context)
            val ext = staged.fileName.substringAfterLast('.', "").lowercase()
            if (ext in rules.blockedExtensions) return false
            if (rules.maxFileSizeBytes != null && staged.sizeBytes > rules.maxFileSizeBytes) {
                return false
            }
            when (config.backend) {
                ClipSyncBackend.SYNC_CLIPBOARD -> {
                    val client = SyncClipboardClient(config)
                    // 先拉 current 再上传：拉取失败中止本次附件推送，
                    // 不盲目覆盖；确认为空（404）才无 If-Match 推送。
                    val current = client.fetchCurrent(null)
                    client.uploadFile(
                        staged.fileName, staged.file,
                        staged.mimeType ?: "application/octet-stream",
                    )
                    // P2-4：附件推 current 带拉取到的 ETag 做 If-Match；
                    // 412 即并发改写，只丢弃本次 current 覆盖。
                    try {
                        client.putCurrent(
                            ClipSyncWire.SyncClipboardItem(
                                id = "f" + staged.sha256Hex,
                                type = if (staged.kind == ClipKind.IMAGE) "Image" else "File",
                                text = staged.fileName,
                                hash = staged.sha256Hex,
                                hasData = true,
                                dataName = staged.fileName,
                                size = staged.sizeBytes,
                            ),
                            current.revision,
                        )
                    } catch (e: SyncClipboardClient.PreconditionFailedException) {
                        Timber.w("clipboard attachment push skipped after 412")
                        return false
                    }
                }
                ClipSyncBackend.ONE_CLIP -> {
                    if (staged.kind != ClipKind.IMAGE) return false
                    val client = OneClipClient(config)
                    // 流式 Base64 分块上传：不整读文件、不拼大串（见 uploadImageFile）。
                    client.uploadImageFile(staged.file)
                }
                ClipSyncBackend.CLIP_CASCADE -> {
                    val client = ClipCascadeClient(config)
                    try {
                        client.connect { }
                        // 分块流式编码：不整读文件（峰值只剩结果串本身，STOMP 帧
                        // 仍须整串发送，见 ClipCascadeCrypto 加密口径）。
                        val base64 = ClipAttachmentTransfer.base64EncodeFile(staged.file)
                        client.sendClip(
                            ClipSyncWire.ClipCascadePayload(
                                payload = base64,
                                type = if (staged.kind == ClipKind.IMAGE) "image" else "file_eager",
                                filename = staged.fileName,
                            ),
                        )
                    } finally {
                        client.close()
                    }
                }
            }
            true
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            Timber.w(e, "clipboard attachment upload failed")
            false
        }
    }

    /**
     * B5(a)：SyncClipboard 最新条带本体时下载落盘——先按声明 size 拒，
     * 再流式落临时文件；SHA-256 声明为 64 位 hex 时验内容哈希，不符丢弃；
     * 哈希缺失时记日志、计入未校验（调用方在同步结果里标“未校验”）。
     * 落盘按内容哈希命名（见 [ClipAttachmentTransfer.receivedFileForName]），
     * 同名不同内容不再互相覆盖。下不到或校验不过的行直接丢弃，
     * 不展示点不开的远端图片行。
     * 返回（条目，未校验？）。
     */
    /** 下载前先过用户过滤规则（禁用后缀/体积上限）：被拒附件不下载、不落盘。 */
    private fun attachmentRejectedByRules(
        app: Context,
        base: ClipSyncItem,
        dataName: String,
        declaredSize: Long,
    ): Boolean {
        val rules = ClipSyncPrefs.loadFilterRules(app)
        val probe = base.copy(
            kind = if (base.kind == ClipKind.IMAGE) ClipKind.IMAGE else ClipKind.FILE,
            localUri = dataName,
            sizeBytes = declaredSize.coerceAtLeast(0),
        )
        return ClipSyncFilter.rejectReason(probe, rules) != null
    }

    private fun downloadedOverUserLimit(app: Context, file: File): Boolean {
        val max = ClipSyncPrefs.loadFilterRules(app).maxFileSizeBytes ?: return false
        return file.length() > max
    }

    private suspend fun resolveCurrentAttachment(
        app: Context,
        client: SyncClipboardClient,
        item: ClipSyncWire.SyncClipboardItem,
    ): Pair<ClipSyncItem?, Boolean> {
        val base = item.toSyncItem()
        if (!item.hasData || item.dataName.isBlank()) return base to false
        if (item.size > ClipSyncWire.MAX_TRANSFER_BYTES) return null to false
        if (attachmentRejectedByRules(app, base, item.dataName, item.size)) {
            return null to false
        }
        val dir = ClipAttachmentTransfer.attachmentDir(app.cacheDir).apply { mkdirs() }
        val tmp = File.createTempFile("recv-", ".tmp", dir)
        return try {
            client.downloadFile(item.dataName, tmp, item.size)
            if (downloadedOverUserLimit(app, tmp)) {
                tmp.delete()
                return null to false
            }
            val actualHash = DigestUtil.sha256Hex(tmp)
            val hasHash = ClipAttachmentTransfer.isSha256Hex(item.hash)
            if (hasHash && !actualHash.equals(item.hash, ignoreCase = true)) {
                tmp.delete()
                return null to false
            }
            if (!hasHash) {
                Timber.w("clipboard attachment without hash, unverified: ${item.dataName}")
            }
            val final = ClipAttachmentTransfer.receivedFileForName(app.cacheDir, item.dataName, actualHash)
            if (final.exists()) {
                tmp.delete()
            } else if (!tmp.renameTo(final)) {
                tmp.delete()
                return null to false
            }
            ClipAttachmentTransfer.pruneAttachments(dir)
            base.copy(localUri = final.absolutePath) to !hasHash
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            Timber.w(e, "clipboard attachment download failed")
            tmp.delete()
            null to false
        }
    }

    /**
     * B5(a)：OneClip 最新条带本体时经 `GET /api/image/{id}` 下载落盘；下不到则丢弃该条。
     * OneClip 协议本身无哈希字段：至少比对声明 size 与落盘长度，不符丢弃；
     * 无哈希即计入未校验（调用方在同步结果里标“未校验”）。
     * 落盘按内容哈希命名，同名不同内容不再互相覆盖。
     * 返回（条目，未校验？）。
     */
    private suspend fun resolveOneClipCurrent(
        app: Context,
        client: OneClipClient,
        item: ClipSyncWire.SyncClipboardItem,
    ): Pair<ClipSyncItem?, Boolean> {
        val base = item.toSyncItem()
        if (!item.hasData || item.dataName.isBlank()) return base to false
        if (item.size > ClipSyncWire.MAX_TRANSFER_BYTES) return null to false
        if (attachmentRejectedByRules(app, base, item.dataName, item.size)) {
            return null to false
        }
        val dir = ClipAttachmentTransfer.attachmentDir(app.cacheDir).apply { mkdirs() }
        val tmp = File.createTempFile("recv-", ".tmp", dir)
        return try {
            if (!client.downloadImageToFile(item.dataName, tmp)) {
                tmp.delete()
                return null to false
            }
            if (downloadedOverUserLimit(app, tmp)) {
                tmp.delete()
                return null to false
            }
            if (item.size > 0 && tmp.length() != item.size) {
                Timber.w("OneClip image size mismatch: landed ${tmp.length()}, declared ${item.size}")
                tmp.delete()
                return null to false
            }
            Timber.w("OneClip attachment without hash, unverified: ${item.dataName}")
            val actualHash = DigestUtil.sha256Hex(tmp)
            val final = ClipAttachmentTransfer.receivedFileForName(app.cacheDir, item.dataName, actualHash)
            if (final.exists()) {
                tmp.delete()
            } else if (!tmp.renameTo(final)) {
                tmp.delete()
                return null to false
            }
            ClipAttachmentTransfer.pruneAttachments(dir)
            base.copy(
                text = base.text.ifBlank { item.dataName },
                localUri = final.absolutePath,
            ) to true
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            Timber.w(e, "OneClip image download failed")
            tmp.delete()
            null to false
        }
    }

    private suspend fun loadLocalItems(app: Context): List<ClipSyncItem> =
        withContext(Dispatchers.IO) {
            // 本地读失败整轮中止：当空表会把远端全判新增并照常推进游标。
            try {
                ClipboardDatabase.getInstance(app).clipboardDao().getAllActive()
                    .map { it.toSyncItem() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "clipboard local read failed, sync aborted")
                throw IOException("local clipboard read failed", e)
            }
        }

    /**
     * 历史分页拉取接缝：首轮 null＝服务端无历史接口（404/405），
     * 返回 null 由调用方回落 current；空页即拉完；后续页 null 或
     * 任一页抛错（网络/鉴权/解析）原样上抛整轮中止——已拉部分
     * 不得当完整结果、游标不得推进。
     */
    internal suspend fun fetchHistoryPages(
        maxPages: Int,
        maxRecords: Int = MAX_HISTORY_RECORDS,
        fetchPage: suspend (Int) -> List<ClipSyncWire.SyncClipboardHistoryRecord>?,
    ): List<List<ClipSyncWire.SyncClipboardHistoryRecord>>? {
        val pages = ArrayList<List<ClipSyncWire.SyncClipboardHistoryRecord>>()
        var total = 0
        for (page in 1..maxPages) {
            val records = fetchPage(page)
            if (records == null) {
                if (page == 1) return null
                throw IOException("clipboard history page $page unavailable")
            }
            if (records.isEmpty()) break
            // 跨页总条数封顶：截断最后一页后停止，不无界保留。
            val kept = records.take((maxRecords - total).coerceAtLeast(0))
            if (kept.isNotEmpty()) pages += kept
            total += kept.size
            if (total >= maxRecords) break
        }
        return pages
    }

    /**
     * SyncClipboard 推送接缝：先拉 current 再推。拉取抛错原样上抛
     * （不调用 putCurrent、不盲推）；远端已是本机文本不推；
     * 确认为空（item=null）或远端不同才带 revision 推送。
     */
    internal suspend fun pushSyncClipboardText(
        latestText: String,
        fetchCurrent: suspend () -> SyncClipboardClient.FetchResult,
        putCurrent: suspend (String?) -> Unit,
    ): Int {
        val current = fetchCurrent()
        if (current.item?.text == latestText) return 0
        putCurrent(current.revision)
        return 1
    }

    /** OneClip 推送接缝：同 [pushSyncClipboardText]，拉取失败不盲推。 */
    internal suspend fun pushOneClipText(
        latestText: String,
        fetchCurrent: suspend () -> ClipSyncWire.SyncClipboardItem?,
        uploadText: suspend (String) -> Unit,
    ): Int {
        val current = fetchCurrent()
        if (current?.text == latestText) return 0
        uploadText(latestText)
        return 1
    }

    // ── 映射 ──

    /**
     * 本地条目实测大小（G5-P3-4）：FILE/IMAGE 且 localUri 是真实文件路径时取
     * 文件字节数；content URI、缺失文件、文本/链接一律 0（未知大小时体积
     * 判定跳过，与远端“size 缺失即 0”同口径）。只在 loadLocalItems
     *（IO 线程）经 [ClipboardRecord.toSyncItem] 调用，不在热路径。
     */
    private fun ClipboardRecord.localFileSizeBytes(): Long {
        if (kind != ClipKind.FILE.name && kind != ClipKind.IMAGE.name) return 0L
        if (localUri.isEmpty()) return 0L
        val file = File(localUri)
        return if (file.isFile) file.length().coerceAtLeast(0L) else 0L
    }

    fun ClipboardRecord.toSyncItem(): ClipSyncItem = ClipSyncItem(
        id = if (id > 0) "c$id" else "cH" + ClipSyncWire.sha256Hex16(text.toByteArray(Charsets.UTF_8)),
        kind = ClipKind.entries.firstOrNull { it.name == kind } ?: ClipKind.TEXT,
        text = text,
        localUri = localUri,
        sourceDevice = sourceDevice,
        version = (timestamp / 1000).toInt().coerceAtLeast(0),
        isFavorite = isFavorite,
        groupId = groupId,
        sizeBytes = localFileSizeBytes(),
    )

    fun ClipSyncWire.SyncClipboardItem.toSyncItem(): ClipSyncItem = ClipSyncItem(
        id = id.ifEmpty { "h" + ClipSyncWire.sha256Hex16(text.toByteArray(Charsets.UTF_8)) },
        kind = when (type.lowercase()) {
            "image" -> ClipKind.IMAGE
            "file" -> ClipKind.FILE
            "link", "url" -> ClipKind.LINK
            else -> ClipSyncPrefs.kindOf(text)
        },
        text = text,
        localUri = if (hasData) dataName else "",
        sourceDevice = "syncclipboard",
        version = 0,
        sizeBytes = size.coerceAtLeast(0),
    )

    /** 连通性测试（设置页按钮用）：只发一次探测请求，不拉取、不推送、不改库。 */
    suspend fun testConnection(context: Context): Boolean {
        if (!gateEnabled()) return false
        val config = ClipSyncPrefs.loadConfig(context.applicationContext)
        if (!config.isConfigured) return false
        return runCatching {
            when (config.backend) {
                ClipSyncBackend.SYNC_CLIPBOARD -> SyncClipboardClient(config).testConnection()
                ClipSyncBackend.ONE_CLIP -> OneClipClient(config).testConnection()
                ClipSyncBackend.CLIP_CASCADE -> {
                    val client = ClipCascadeClient(config)
                    try {
                        client.login() && client.validateSession()
                    } finally {
                        client.close()
                    }
                }
            }
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            Timber.w(e, "clipboard sync test failed")
            false
        }
    }
}
